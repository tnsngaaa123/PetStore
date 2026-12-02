const { FieldPath, FieldValue } = require("firebase-admin/firestore");

function validAnnouncement(data) {
  return data && typeof data.createdBy === "string" && data.createdBy.length > 0
    && typeof data.title === "string" && data.title.trim().length > 0 && data.title.length <= 80
    && typeof data.body === "string" && data.body.trim().length > 0 && data.body.length <= 500
    && typeof data.createdAt?.toMillis === "function";
}

async function deliverPage(db, id) {
  const reference = db.collection("Announcements").doc(id);
  return db.runTransaction(async (transaction) => {
    const announcement = await transaction.get(reference);
    const data = announcement.data();
    if (!announcement.exists || !validAnnouncement(data) || ["sent", "cancelled"].includes(data.status)) return true;
    const author = await transaction.get(db.collection("Users").doc(data.createdBy));
    if (!author.exists || author.data().role !== "admin") {
      transaction.update(reference, { status: "cancelled", updatedAt: FieldValue.serverTimestamp() });
      return true;
    }
    let query = db.collection("Users").where("role", "==", "user").orderBy(FieldPath.documentId()).limit(200);
    if (data.lastUid) query = query.startAfter(data.lastUid);
    const users = await transaction.get(query);
    for (const user of users.docs) {
      transaction.create(user.ref.collection("Notifications").doc(`${id}:announcement`), {
        kind: "announcement", relatedId: id, subject: data.title, title: data.title, body: data.body,
        createdAt: data.createdAt, read: false,
      });
    }
    // The cursor and inbox writes commit together, so retrying cannot reset a user's read flag.
    transaction.update(reference, {
      status: users.size < 200 ? "sent" : "sending",
      recipientCount: (data.recipientCount || 0) + users.size,
      ...(users.size ? { lastUid: users.docs[users.docs.length - 1].id } : {}),
      updatedAt: FieldValue.serverTimestamp(),
    });
    return users.size < 200;
  });
}

async function deliverAnnouncement(db, id) {
  const deadline = Date.now() + 420000;
  do {
    if (await deliverPage(db, id)) return;
  } while (Date.now() < deadline);
  throw new Error("Continue announcement delivery from the committed cursor");
}

module.exports = { deliverAnnouncement, deliverPage, validAnnouncement };
