package com.example.petstore.service;

import android.content.Context;
import android.content.SharedPreferences;

import com.example.petstore.BuildConfig;
import com.example.petstore.utils.UserProfileStore;
import com.google.android.gms.tasks.Task;
import com.google.android.gms.tasks.Tasks;
import com.google.firebase.firestore.DocumentReference;
import com.google.firebase.firestore.FieldValue;
import com.google.firebase.messaging.FirebaseMessaging;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

public final class PushRegistration {

    private PushRegistration() {}

    private static SharedPreferences preferences(Context context) {
        return context.getSharedPreferences("push_registration", Context.MODE_PRIVATE);
    }

    private static synchronized String deviceId(Context context) {
        SharedPreferences prefs = preferences(context);
        String id = prefs.getString("device_id", "");
        if (id.isEmpty()) {
            id = UUID.randomUUID().toString();
            prefs.edit().putString("device_id", id).apply();
        }
        return id;
    }

    private static DocumentReference device(Context context, String uid) {
        return UserProfileStore.document(uid).collection("PushDevices").document(deviceId(context));
    }

    public static boolean emulator() {
        return BuildConfig.DEBUG && BuildConfig.USE_FIREBASE_EMULATORS;
    }

    public static Task<Void> sync(Context context, String uid) {
        Context app = context.getApplicationContext();
        if (emulator() || !NotificationDelivery.sameAccount(uid)) {
            return Tasks.forResult(null);
        }
        SharedPreferences prefs = preferences(app);
        boolean allowed =
                NotificationDelivery.enabled(app, uid) && NotificationDelivery.phoneAllows(app);
        FirebaseMessaging messaging = FirebaseMessaging.getInstance();
        messaging.setAutoInitEnabled(allowed);
        String cachedToken = prefs.getString("token", "");
        if (!allowed && cachedToken.isEmpty()) {
            return Tasks.forResult(null);
        }
        Task<String> token = allowed ? messaging.getToken() : Tasks.forResult(cachedToken);
        return token.onSuccessTask(
                value -> {
                    if (!NotificationDelivery.sameAccount(uid)) {
                        return Tasks.forResult(null);
                    }
                    boolean enabled =
                            NotificationDelivery.enabled(app, uid)
                                    && NotificationDelivery.phoneAllows(app);
                    if (value == null || value.isEmpty()) {
                        return Tasks.forResult(null);
                    }
                    if (uid.equals(prefs.getString("uid", ""))
                            && value.equals(prefs.getString("token", ""))
                            && enabled == prefs.getBoolean("enabled", false)
                            && System.currentTimeMillis() - prefs.getLong("synced_at", 0)
                                    < 7 * 24 * 60 * 60 * 1000L) {
                        return Tasks.forResult(null);
                    }
                    Map<String, Object> fields = new HashMap<>();
                    fields.put("token", value);
                    fields.put("enabled", enabled);
                    fields.put("updatedAt", FieldValue.serverTimestamp());
                    return device(app, uid)
                            .set(fields)
                            .addOnSuccessListener(
                                    unused -> {
                                        if (NotificationDelivery.sameAccount(uid)) {
                                            prefs.edit()
                                                    .putString("uid", uid)
                                                    .putString("token", value)
                                                    .putBoolean("enabled", enabled)
                                                    .putLong(
                                                            "synced_at", System.currentTimeMillis())
                                                    .apply();
                                        }
                                    });
                });
    }

    public static void forget(Context context, String uid) {
        if (emulator() || !NotificationDelivery.sameAccount(uid)) {
            return;
        }
        preferences(context).edit().remove("uid").remove("synced_at").apply();
        FirebaseMessaging.getInstance().setAutoInitEnabled(false);
        device(context, uid).delete();
    }
}
