package com.example.petstore;

import android.app.Activity;
import android.app.Application;
import android.os.Bundle;
import android.view.View;

import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;

import com.example.petstore.service.NotificationDelivery;
import com.google.firebase.FirebaseApp;
import com.google.firebase.FirebaseOptions;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.firestore.FirebaseFirestore;

public class PetStoreApplication extends Application {

    @Override
    public void onCreate() {
        super.onCreate();
        registerActivityLifecycleCallbacks(new InsetCallbacks());
        if (!BuildConfig.DEBUG || !BuildConfig.USE_FIREBASE_EMULATORS) {
            return;
        }
        FirebaseApp.getInstance().delete();
        FirebaseApp.initializeApp(
                this,
                new FirebaseOptions.Builder()
                        .setProjectId("demo-petstore")
                        .setApplicationId("1:1234567890:android:9876543210")
                        .setApiKey("emulator-only-key")
                        .build());
        FirebaseAuth.getInstance()
                .useEmulator(BuildConfig.FIREBASE_EMULATOR_HOST, BuildConfig.FIREBASE_AUTH_PORT);
        FirebaseFirestore.getInstance()
                .useEmulator(
                        BuildConfig.FIREBASE_EMULATOR_HOST, BuildConfig.FIREBASE_FIRESTORE_PORT);
    }

    private static final class InsetCallbacks implements ActivityLifecycleCallbacks {

        @Override
        public void onActivityCreated(Activity activity, Bundle savedInstanceState) {
            activity.getWindow()
                    .getDecorView()
                    .post(
                            () -> {
                                if (activity.isDestroyed()) {
                                    return;
                                }
                                WindowCompat.setDecorFitsSystemWindows(activity.getWindow(), false);
                                View content = activity.findViewById(android.R.id.content);
                                ViewCompat.setOnApplyWindowInsetsListener(
                                        content,
                                        (view, window) -> {
                                            Insets safe =
                                                    window.getInsets(
                                                            WindowInsetsCompat.Type.systemBars()
                                                                    | WindowInsetsCompat.Type
                                                                            .displayCutout()
                                                                    | WindowInsetsCompat.Type
                                                                            .ime());
                                            view.setPadding(
                                                    safe.left, safe.top, safe.right, safe.bottom);
                                            return WindowInsetsCompat.CONSUMED;
                                        });
                                ViewCompat.requestApplyInsets(content);
                            });
        }

        @Override
        public void onActivityStarted(Activity activity) {
            NotificationDelivery.activityStarted(activity);
        }

        @Override
        public void onActivityResumed(Activity activity) {}

        @Override
        public void onActivityPaused(Activity activity) {}

        @Override
        public void onActivityStopped(Activity activity) {
            NotificationDelivery.activityStopped(activity.isChangingConfigurations());
        }

        @Override
        public void onActivitySaveInstanceState(Activity activity, Bundle outState) {}

        @Override
        public void onActivityDestroyed(Activity activity) {}
    }
}
