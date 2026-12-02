package com.example.petstore.utils;

import android.content.Context;
import android.content.SharedPreferences;

import com.google.android.gms.tasks.Task;
import com.google.firebase.firestore.DocumentReference;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FieldValue;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.ListenerRegistration;

import java.util.HashMap;
import java.util.Map;

public final class UserProfileStore {

    private static final String[] TEXT_KEYS = {
        "name",
        "phone",
        "address",
        "age",
        "gender",
        "email",
        "avatarBase64",
        "province",
        "district",
        "ward",
        "street_address",
        "role"
    };

    private UserProfileStore() {}

    public static SharedPreferences preferences(Context context, String uid) {
        return context.getSharedPreferences("profile_" + uid, Context.MODE_PRIVATE);
    }

    public static DocumentReference document(String uid) {
        return FirebaseFirestore.getInstance().collection("Users").document(uid);
    }

    public static ListenerRegistration observe(Context context, String uid) {
        SharedPreferences prefs = preferences(context, uid);
        return document(uid)
                .addSnapshotListener(
                        (snapshot, error) -> {
                            if (error == null && snapshot != null && snapshot.exists()) {
                                cache(prefs, snapshot.getData(), true);
                            }
                        });
    }

    public static void cache(Context context, String uid, DocumentSnapshot snapshot) {
        if (snapshot.exists()) {
            cache(preferences(context, uid), snapshot.getData(), true);
        }
    }

    public static Task<Void> save(Context context, String uid, Map<String, Object> fields) {
        SharedPreferences prefs = preferences(context, uid);
        Map<String, Object> values = new HashMap<>(fields);
        values.put("updatedAt", FieldValue.serverTimestamp());
        cache(prefs, fields, false);
        return document(uid)
                .update(values)
                .addOnFailureListener(
                        error ->
                                document(uid)
                                        .get()
                                        .addOnSuccessListener(
                                                snapshot -> cache(context, uid, snapshot)));
    }

    private static void cache(
            SharedPreferences prefs, Map<String, Object> fields, boolean fullProfile) {
        if (fields == null) {
            return;
        }
        SharedPreferences.Editor editor = prefs.edit();
        for (String key : TEXT_KEYS) {
            Object value = fields.get(key);
            if (value instanceof String) {
                editor.putString(key, (String) value);
            } else if (fullProfile && !"role".equals(key)) {
                editor.remove(key);
            }
        }
        Object fee = fields.get("shipFee");
        if (fee instanceof Number) {
            editor.putFloat("ship_fee", ((Number) fee).floatValue());
        } else if (fullProfile) {
            editor.remove("ship_fee");
        }
        Object notifications = fields.get("notifications_enabled");
        if (notifications instanceof Boolean) {
            editor.putBoolean("notifications_enabled", (Boolean) notifications);
        } else if (fullProfile) {
            editor.remove("notifications_enabled");
        }
        editor.apply();
    }
}
