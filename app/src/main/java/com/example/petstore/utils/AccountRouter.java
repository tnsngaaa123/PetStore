package com.example.petstore.utils;

import android.app.Activity;
import android.content.Intent;

import com.example.petstore.AdminActivity;
import com.example.petstore.HomeActivity;
import com.example.petstore.MainActivity;
import com.google.android.gms.tasks.Task;
import com.google.android.gms.tasks.Tasks;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.firestore.DocumentReference;
import com.google.firebase.firestore.Source;

import java.util.HashMap;
import java.util.Map;

public final class AccountRouter {

    private AccountRouter() {}

    public static Task<String> fetchRole(Activity activity, FirebaseUser account) {
        String uid = account.getUid();
        DocumentReference profile = UserProfileStore.document(uid);
        return profile.get(Source.SERVER)
                .onSuccessTask(
                        snapshot -> {
                            if (snapshot.exists()) {
                                UserProfileStore.cache(activity, uid, snapshot);
                                return Tasks.forResult(
                                        "admin".equals(snapshot.getString("role"))
                                                ? "admin"
                                                : "user");
                            }
                            Map<String, Object> fields = new HashMap<>();
                            fields.put("role", "user");
                            fields.put(
                                    "name",
                                    account.getDisplayName() != null
                                            ? account.getDisplayName()
                                            : "");
                            fields.put("email", account.getEmail());
                            fields.put("address", "");
                            return profile.set(fields)
                                    .onSuccessTask(unused -> Tasks.forResult("user"));
                        });
    }

    public static void open(Activity activity, String role) {
        FirebaseUser account = FirebaseAuth.getInstance().getCurrentUser();
        if (account == null || activity.isFinishing() || activity.isDestroyed()) {
            return;
        }
        UserProfileStore.preferences(activity, account.getUid())
                .edit()
                .putString("role", role)
                .apply();
        Intent destination =
                new Intent(
                        activity, "admin".equals(role) ? AdminActivity.class : HomeActivity.class);
        destination.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        activity.startActivity(destination);
        activity.finish();
    }

    public static void returnToLogin(Activity activity) {
        Intent login = new Intent(activity, MainActivity.class);
        login.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        activity.startActivity(login);
        activity.finish();
    }
}
