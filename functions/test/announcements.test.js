const { test } = require("node:test");
const assert = require("node:assert/strict");
const { deliverPage, deliverAnnouncement } = require("../announcements");

function fixture(count) {
  const store = new Map();
  const ref = (path) => ({ path, collection: (name) => collection(path + "/" + name) });
  function collection(path) {
    return { doc: (id) => ref(path + "/" + id), where() { return this; }, orderBy() { return this; },
      limit(max) { this.max = max; return this; }, startAfter(cursor) { this.cursor = cursor; return this; }, path };
  }
  function snapshot(path) {
    return { id: path.split("/").at(-1), exists: store.has(path), data: () => store.get(path), ref: ref(path) };
  }
  store.set("Users/admin", { role: "admin" });
  store.set("Announcements/sale", { title: "Khuyến mãi", body: "Ưu đãi mới", status: "queued", createdBy: "admin",
    createdAt: { toMillis: () => Date.now() } });
  for (let index = 0; index < count; index++) store.set("Users/u" + String(index).padStart(4, "0"), { role: "user" });
  const db = { collection, failNextCommit: false, async runTransaction(work) {
    const writes = [];
    const result = await work({
      async get(input) {
        if (input.path !== "Users") return snapshot(input.path);
        const docs = [...store.keys()].filter((key) => /^Users\/[^/]+$/.test(key) && store.get(key).role === "user")
          .sort().filter((key) => !input.cursor || key.split("/")[1] > input.cursor)
          .slice(0, input.max).map(snapshot);
        return { docs, size: docs.length };
      },
      create(reference, data) { writes.push(["create", reference.path, data]); },
      update(reference, data) { writes.push(["update", reference.path, data]); },
    });
    if (db.failNextCommit) { db.failNextCommit = false; throw new Error("commit failed"); }
    for (const [kind, path, data] of writes) {
      if (kind === "create") assert.equal(store.has(path), false, "duplicate inbox creation");
      store.set(path, kind === "create" ? data : { ...store.get(path), ...data });
    }
    return result;
  } };
  return { db, store, notices: () => [...store.keys()].filter((key) => key.includes("/Notifications/")) };
}

test("paginates all customers, excludes admin, and keeps an already-read notice on retry", async () => {
  const { db, store, notices } = fixture(205);
  assert.equal(await deliverPage(db, "sale"), false);
  assert.equal(notices().length, 200);
  store.get(notices()[0]).read = true;
  assert.equal(await deliverPage(db, "sale"), true);
  await deliverAnnouncement(db, "sale");
  assert.equal(notices().length, 205);
  assert.equal(store.get(notices()[0]).read, true);
  assert.equal(store.get("Announcements/sale").recipientCount, 205);
  assert.equal(store.get("Announcements/sale").status, "sent");
});

test("an interrupted commit creates no partial page and can be retried", async () => {
  const { db, store, notices } = fixture(3);
  db.failNextCommit = true;
  await assert.rejects(deliverPage(db, "sale"), /commit failed/);
  assert.equal(notices().length, 0);
  assert.equal(store.get("Announcements/sale").lastUid, undefined);
  await deliverAnnouncement(db, "sale");
  assert.equal(notices().length, 3);
});

test("stops sending if the author's admin role was revoked", async () => {
  const { db, store, notices } = fixture(3);
  store.get("Users/admin").role = "user";
  await deliverAnnouncement(db, "sale");
  assert.equal(notices().length, 0);
  assert.equal(store.get("Announcements/sale").status, "cancelled");
});

test("finishes an announcement when there are no customers", async () => {
  const { db, store, notices } = fixture(0);
  await deliverAnnouncement(db, "sale");
  assert.equal(notices().length, 0);
  assert.equal(store.get("Announcements/sale").status, "sent");
});
