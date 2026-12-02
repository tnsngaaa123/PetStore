const assert = require("node:assert/strict");
const { randomUUID } = require("node:crypto");
const { initializeApp, deleteApp } = require("firebase-admin/app");
const { getFirestore, Timestamp } = require("firebase-admin/firestore");
const { deliverAnnouncement } = require("../announcements");
const { createPushSender } = require("../push-delivery");

async function main() {
  const project = process.env.GCLOUD_PROJECT || "demo-petstore-functions";
  if (!project.startsWith("demo-") || !/^127\.0\.0\.1:\d+$/.test(process.env.FIRESTORE_EMULATOR_HOST || "")) {
    throw new Error("Use a demo-* project and the loopback Firestore emulator only");
  }
  const app = initializeApp({ projectId: project });
  const db = getFirestore(app);
  const prefix = "push-test-" + randomUUID();
  const users = Array.from({ length: 205 }, (_, index) => db.collection("Users").doc(prefix + "-u" + String(index).padStart(4, "0")));
  const author = db.collection("Users").doc(prefix + "-admin");
  const announcement = db.collection("Announcements").doc(prefix);
  const tokenRefs = users.slice(0, 2).map((user) => user.collection("PushDevices").doc(randomUUID()));
  try {
    assert.equal((await db.collection("Users").where("role", "==", "user").get()).empty, true,
      "Run against an empty demo project after other emulator fixtures have cleaned up");
    const seed = db.batch();
    seed.set(author, { role: "admin" });
    for (const [index, user] of users.entries()) seed.set(user, { role: "user", notifications_enabled: index !== 1 });
    for (const token of tokenRefs) seed.set(token, { token: "emulator-device-token-123456789", enabled: true, updatedAt: Timestamp.now() });
    seed.set(announcement, { title: "Khuyến mãi thử nghiệm", body: "Nội dung trong emulator", createdBy: author.id,
      createdAt: Timestamp.now(), status: "queued" });
    await seed.commit();
    await deliverAnnouncement(db, prefix);
    const sent = (await announcement.get()).data();
    assert.equal(sent.status, "sent");
    assert.equal(sent.recipientCount, 205);
    const notices = users.map((user) => user.collection("Notifications").doc(prefix + ":announcement"));
    const snapshots = await db.getAll(...notices);
    assert.equal(snapshots.every((item) => item.exists), true);
    await notices[0].update({ read: true });
    await deliverAnnouncement(db, prefix);
    assert.equal((await notices[0].get()).get("read"), true);
    const messages = [];
    const sender = createPushSender(db, { sendEachForMulticast: async (message) => {
      messages.push(message);
      return { responses: message.tokens.map(() => ({ success: true })) };
    } });
    await notices[0].update({ read: false });
    await sender.user(users[0].id, prefix + ":announcement", (await notices[0].get()).data());
    await sender.user(users[1].id, prefix + ":announcement", (await notices[1].get()).data());
    assert.equal(messages.length, 1);
    assert.equal(messages[0].notification, undefined);
    assert.equal(messages[0].data.kind, "announcement");
    console.log("Emulator fanout passed: 205 inboxes, paging, idempotent retry and opt-out; FCM mocked.");
  } finally {
    const cleanup = db.batch();
    for (const user of users) {
      cleanup.delete(user.collection("Notifications").doc(prefix + ":announcement"));
      cleanup.delete(user);
    }
    for (const token of tokenRefs) cleanup.delete(token);
    cleanup.delete(author);
    cleanup.delete(announcement);
    await cleanup.commit();
    await db.terminate();
    await deleteApp(app);
  }
}

main().catch((error) => { console.error(error); process.exitCode = 1; });
