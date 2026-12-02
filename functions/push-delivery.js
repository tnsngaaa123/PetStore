const ADMIN_KINDS = new Set(["care_created", "pickup_requested"]);
const USER_KINDS = new Set(["care_accepted", "care_rejected", "care_completed", "pickup_approved",
  "pickup_declined", "order_shipping", "order_delivered", "order_cancelled", "announcement"]);
const INVALID_TOKENS = new Set(["messaging/registration-token-not-registered", "messaging/invalid-registration-token"]);
const MAX_AGE = 24 * 60 * 60 * 1000;

function text(value, max) {
  return typeof value === "string" && value.trim().length > 0 && value.length <= max;
}

function dataFor(uid, eventId, notice, admin, now = Date.now()) {
  if (!notice || notice.read === true || !(admin ? ADMIN_KINDS : USER_KINDS).has(notice.kind)
      || !text(uid, 128) || !text(eventId, 512) || !text(notice.subject, 128)
      || typeof notice.relatedId !== "string" || !/^[A-Za-z0-9_-]{1,128}$/.test(notice.relatedId)) return null;
  const prefix = `${notice.relatedId}:${notice.kind}`;
  if (eventId !== prefix && !eventId.startsWith(prefix + ":")) return null;
  const createdAt = notice.createdAt?.toMillis?.();
  if (!Number.isSafeInteger(createdAt) || createdAt <= 0 || createdAt < now - MAX_AGE
      || createdAt > now + 5 * 60 * 1000) return null;
  const data = { uid, eventId, admin: String(admin), kind: notice.kind, relatedId: notice.relatedId,
    subject: notice.subject, createdAt: String(createdAt) };
  if (notice.kind === "announcement") {
    if (!text(notice.title, 80) || !text(notice.body, 500)) return null;
    data.title = notice.title;
    data.body = notice.body;
  }
  return data;
}

function createPushSender(db, messaging) {
  async function deliver(profile, data) {
    if (!profile.exists || profile.data().notifications_enabled === false
        || (data.admin === "true" ? profile.data().role !== "admin" : profile.data().role === "admin")) return;
    const devices = await profile.ref.collection("PushDevices").orderBy("updatedAt", "desc").limit(20).get();
    const tokens = new Map();
    for (const device of devices.docs) {
      const value = device.data();
      if (value.enabled === true && text(value.token, 4096) && value.token.length >= 20) {
        if (!tokens.has(value.token)) tokens.set(value.token, []);
        tokens.get(value.token).push(device);
      }
    }
    if (!tokens.size) return;
    let result;
    try {
      // Data-only messages let Android check the current account before displaying personal content.
      result = await messaging.sendEachForMulticast({ tokens: [...tokens.keys()], data,
        android: { priority: "high", ttl: MAX_AGE } });
    } catch (error) {
      throw new Error(`FCM request failed (${error.code || "unknown"})`);
    }
    let retry = false;
    for (let index = 0; index < result.responses.length; index++) {
      const response = result.responses[index];
      if (response.success) continue;
      if (INVALID_TOKENS.has(response.error?.code)) {
        for (const device of [...tokens.values()][index]) {
          try {
            await device.ref.delete({ lastUpdateTime: device.updateTime });
          } catch (error) {
            // A concurrent token refresh must not be deleted with the old token.
            if (error.code !== 5 && error.code !== 9) throw error;
          }
        }
      } else retry = true;
    }
    if (retry) throw new Error("FCM temporarily failed; retry delivery");
  }

  return {
    async user(uid, eventId, notice) {
      const data = dataFor(uid, eventId, notice, false);
      if (data) await deliver(await db.collection("Users").doc(uid).get(), data);
    },
    async admins(eventId, notice) {
      const profiles = await db.collection("Users").where("role", "==", "admin").get();
      await Promise.all(profiles.docs.map((profile) => {
        const data = dataFor(profile.id, eventId, notice, true);
        return data ? deliver(profile, data) : Promise.resolve();
      }));
    },
  };
}

module.exports = { createPushSender, dataFor };
