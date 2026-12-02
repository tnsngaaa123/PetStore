const { test } = require("node:test");
const assert = require("node:assert/strict");
const { createPushSender, dataFor } = require("../push-delivery");

function notice(kind = "care_accepted") {
  return { kind, relatedId: "record-a", subject: "Miu", read: false, createdAt: { toMillis: () => Date.now() } };
}

function fixture(accounts, responses) {
  const sent = [], deleted = [];
  const profiles = accounts.map((account) => ({ id: account.uid, exists: true, data: () => account,
    ref: { collection: () => ({ orderBy() { return this; }, limit() { return this; },
      get: async () => ({ docs: (account.devices || []).map((value, index) => ({
        data: () => value, updateTime: "version-a", ref: { delete: async (condition) => {
          deleted.push([account.uid, index, condition]);
          if (value.rotated) throw Object.assign(new Error("changed"), { code: 9 });
        } },
      })) }) }) },
  }));
  const users = { doc: (uid) => ({ get: async () => profiles.find((p) => p.id === uid) || { exists: false } }),
    where: () => ({ get: async () => ({ docs: profiles.filter((p) => p.data().role === "admin") }) }) };
  const sender = createPushSender({ collection: () => users }, { sendEachForMulticast: async (message) => {
    sent.push(message);
    return { responses: responses || message.tokens.map(() => ({ success: true })) };
  } });
  return { sender, sent, deleted };
}

const token = "valid-device-token-123456789";

test("sends a data-only high-priority care acceptance to the owner's device", async () => {
  const { sender, sent } = fixture([{ uid: "buyer", role: "user", devices: [{ token, enabled: true }] }]);
  await sender.user("buyer", "record-a:care_accepted", notice());
  assert.equal(sent.length, 1);
  assert.equal(sent[0].notification, undefined);
  assert.equal(sent[0].android.priority, "high");
  assert.equal(sent[0].data.uid, "buyer");
  assert.equal(sent[0].data.kind, "care_accepted");
});

test("does not push to opted-out accounts, disabled devices, or an admin as a buyer", async () => {
  for (const account of [
    { notifications_enabled: false, devices: [{ token, enabled: true }] },
    { devices: [{ token, enabled: false }] },
    { role: "admin", devices: [{ token, enabled: true }] },
  ]) {
    const { sender, sent } = fixture([{ uid: "buyer", role: "user", ...account }]);
    await sender.user("buyer", "record-a:care_accepted", notice());
    assert.equal(sent.length, 0);
  }
});

test("rejects read, old, malformed and wrong-audience events", () => {
  assert.equal(dataFor("u", "record-a:care_accepted", { ...notice(), read: true }, false), null);
  assert.equal(dataFor("u", "record-a:care_accepted", { ...notice(), createdAt: { toMillis: () => 1 } }, false), null);
  assert.equal(dataFor("u", "other:care_accepted", notice(), false), null);
  assert.equal(dataFor("u", "record-a:care_created", notice("care_created"), false), null);
  assert.equal(dataFor("u", "record-a:care_accepted", notice(), true), null);
});

test("deduplicates tokens and prunes invalid records with an update-time condition", async () => {
  const { sender, sent, deleted } = fixture([{ uid: "buyer", role: "user", devices: [
    { token, enabled: true }, { token, enabled: true, rotated: true },
  ] }], [{ success: false, error: { code: "messaging/registration-token-not-registered" } }]);
  await sender.user("buyer", "record-a:care_accepted", notice());
  assert.equal(sent[0].tokens.length, 1);
  assert.equal(deleted.length, 2);
  assert.deepEqual(deleted[0][2], { lastUpdateTime: "version-a" });
});

test("retries a transient FCM error without deleting the token", async () => {
  const { sender, deleted } = fixture([{ uid: "buyer", role: "user", devices: [{ token, enabled: true }] }],
    [{ success: false, error: { code: "messaging/internal-error" } }]);
  await assert.rejects(sender.user("buyer", "record-a:care_accepted", notice()), /retry/);
  assert.equal(deleted.length, 0);
});

test("sends admin events only to enabled admin profiles", async () => {
  const { sender, sent } = fixture([
    { uid: "admin-a", role: "admin", devices: [{ token, enabled: true }] },
    { uid: "admin-b", role: "admin", notifications_enabled: false, devices: [{ token, enabled: true }] },
    { uid: "buyer", role: "user", devices: [{ token, enabled: true }] },
  ]);
  await sender.admins("record-a:care_created", notice("care_created"));
  assert.equal(sent.length, 1);
  assert.equal(sent[0].data.uid, "admin-a");
  assert.equal(sent[0].data.admin, "true");
});

test("includes promotion content for customer announcements and validates its length", () => {
  const item = { ...notice("announcement"), title: "Ưu đãi cuối tuần", body: "Giảm giá thức ăn cho thú cưng." };
  const data = dataFor("buyer", "record-a:announcement", item, false);
  assert.equal(data.title, item.title);
  assert.equal(data.body, item.body);
  assert.equal(dataFor("buyer", "record-a:announcement", { ...item, body: "x".repeat(501) }, false), null);
});
