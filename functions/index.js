const { initializeApp } = require("firebase-admin/app");
const { getFirestore } = require("firebase-admin/firestore");
const { getMessaging } = require("firebase-admin/messaging");
const { onDocumentCreated } = require("firebase-functions/v2/firestore");
const { createPushSender } = require("./push-delivery");
const { deliverAnnouncement } = require("./announcements");

initializeApp();
const db = getFirestore();
const sender = createPushSender(db, getMessaging());
const options = { region: "asia-southeast1", retry: true, maxInstances: 5 };

exports.pushUserNotification = onDocumentCreated({
  ...options, document: "Users/{uid}/Notifications/{eventId}",
}, async (event) => {
  const current = await event.data.ref.get();
  if (current.exists) await sender.user(event.params.uid, event.params.eventId, current.data());
});

exports.pushAdminNotification = onDocumentCreated({
  ...options, document: "AdminNotifications/{eventId}",
}, (event) => sender.admins(event.params.eventId, event.data.data()));

exports.deliverAnnouncement = onDocumentCreated({
  ...options, document: "Announcements/{announcementId}", timeoutSeconds: 540,
}, (event) => deliverAnnouncement(db, event.params.announcementId));
