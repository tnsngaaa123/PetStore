package com.example.petstore.service;

import android.Manifest;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;

import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;
import androidx.core.content.ContextCompat;
import androidx.work.Constraints;
import androidx.work.Data;
import androidx.work.ExistingPeriodicWorkPolicy;
import androidx.work.ExistingWorkPolicy;
import androidx.work.NetworkType;
import androidx.work.OneTimeWorkRequest;
import androidx.work.PeriodicWorkRequest;
import androidx.work.WorkManager;

import com.example.petstore.R;
import com.example.petstore.ui.NotificationInboxActivity;
import com.example.petstore.utils.UserProfileStore;
import com.google.firebase.Timestamp;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.firestore.DocumentSnapshot;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;

public final class NotificationDelivery {

    public static final String SETTING = "notifications_enabled";
    private static final String CHANNEL = "petstore_updates";
    static final String UID = "notice_uid";
    static final String ADMIN = "notice_admin";
    private static final AppVisibility visibility = new AppVisibility();

    private NotificationDelivery() {}

    public static synchronized void activityStarted(Context context) {
        visibility.started();
        NotificationManagerCompat.from(context).cancelAll();
    }

    public static synchronized void activityStopped(boolean changingConfiguration) {
        visibility.stopped(changingConfiguration);
    }

    public static boolean sameAccount(String uid) {
        FirebaseUser user = FirebaseAuth.getInstance().getCurrentUser();
        return uid != null && user != null && uid.equals(user.getUid());
    }

    public static boolean enabled(Context context, String uid) {
        return UserProfileStore.preferences(context, uid).getBoolean(SETTING, true);
    }

    public static boolean phoneAllows(Context context) {
        if (needsPermission(context)
                || !NotificationManagerCompat.from(context).areNotificationsEnabled()) {
            return false;
        }
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel channel =
                    context.getSystemService(NotificationManager.class)
                            .getNotificationChannel(CHANNEL);
            if (channel != null && channel.getImportance() == NotificationManager.IMPORTANCE_NONE) {
                return false;
            }
        }
        return true;
    }

    public static boolean needsPermission(Context context) {
        return Build.VERSION.SDK_INT >= 33
                && ContextCompat.checkSelfPermission(
                                context, Manifest.permission.POST_NOTIFICATIONS)
                        != PackageManager.PERMISSION_GRANTED;
    }

    public static boolean askedBefore(Context context) {
        return context.getSharedPreferences("notification_permission", Context.MODE_PRIVATE)
                .getBoolean("asked", false);
    }

    public static void rememberRequest(Context context) {
        context.getSharedPreferences("notification_permission", Context.MODE_PRIVATE)
                .edit()
                .putBoolean("asked", true)
                .apply();
    }

    public static Intent settings(Context context) {
        if (Build.VERSION.SDK_INT >= 26) {
            return new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, context.getPackageName());
        }
        return new Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", context.getPackageName(), null));
    }

    private static Constraints connected() {
        return new Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build();
    }

    private static Data input(String uid, boolean admin) {
        return new Data.Builder().putString(UID, uid).putBoolean(ADMIN, admin).build();
    }

    private static String workKey(String uid, boolean admin) {
        return "PetStoreNotifications:" + uid + (admin ? ":admin" : ":user");
    }

    public static synchronized void schedule(Context context, String uid, boolean admin) {
        if (!sameAccount(uid)) {
            return;
        }
        context.getSharedPreferences("notification_delivery", Context.MODE_PRIVATE)
                .edit()
                .putBoolean("signed_out:" + uid, false)
                .apply();
        PushRegistration.sync(context, uid);
        PeriodicWorkRequest work =
                new PeriodicWorkRequest.Builder(NotificationWorker.class, 15, TimeUnit.MINUTES)
                        .setInputData(input(uid, admin))
                        .setConstraints(connected())
                        .build();
        WorkManager.getInstance(context)
                .enqueueUniquePeriodicWork(
                        workKey(uid, admin), ExistingPeriodicWorkPolicy.KEEP, work);
    }

    public static void checkNow(Context context, String uid, boolean admin) {
        OneTimeWorkRequest work =
                new OneTimeWorkRequest.Builder(NotificationWorker.class)
                        .setInputData(input(uid, admin))
                        .setConstraints(connected())
                        .build();
        WorkManager.getInstance(context)
                .enqueueUniqueWork(workKey(uid, admin) + ":now", ExistingWorkPolicy.KEEP, work);
    }

    public static synchronized void cancelVisible(Context context, String uid, boolean admin) {
        NotificationManagerCompat.from(context).cancel(workKey(uid, admin).hashCode());
    }

    public static synchronized void stop(Context context, String uid, boolean admin) {
        context.getSharedPreferences("notification_delivery", Context.MODE_PRIVATE)
                .edit()
                .putBoolean("signed_out:" + uid, true)
                .apply();
        cancelVisible(context, uid, admin);
        PushRegistration.forget(context, uid);
        WorkManager manager = WorkManager.getInstance(context);
        manager.cancelUniqueWork(workKey(uid, admin));
        manager.cancelUniqueWork(workKey(uid, admin) + ":now");
    }

    public static synchronized void show(
            Context context, String uid, boolean admin, List<DocumentSnapshot> documents) {
        if (!sameAccount(uid)) {
            return;
        }
        String key = workKey(uid, admin);
        SharedPreferences preferences =
                context.getSharedPreferences("notification_delivery", Context.MODE_PRIVATE);
        Set<String> shown =
                new LinkedHashSet<>(preferences.getStringSet(key, Collections.emptySet()));
        PetNotifications.Item newest = null;
        int added = 0;
        for (DocumentSnapshot document : documents) {
            PetNotifications.Item item = PetNotifications.item(document);
            if (item.createdAt == null) {
                continue;
            }
            if (item.read) {
                shown.add(item.id);
                continue;
            }
            if (!shown.add(item.id)) {
                continue;
            }
            if (newest == null) {
                newest = item;
            }
            added++;
        }
        if (visibility.isForeground()
                || newest == null
                || post(context, uid, admin, newest, added)) {
            while (shown.size() > 256) {
                shown.remove(shown.iterator().next());
            }
            preferences.edit().putStringSet(key, shown).apply();
        }
    }

    public static synchronized void showPush(Context context, PushMessage message) {
        if (!sameAccount(message.uid)) {
            return;
        }
        String key = workKey(message.uid, message.admin);
        SharedPreferences preferences =
                context.getSharedPreferences("notification_delivery", Context.MODE_PRIVATE);
        Set<String> shown =
                new LinkedHashSet<>(preferences.getStringSet(key, Collections.emptySet()));
        if (shown.contains(message.eventId)) {
            return;
        }
        PetNotifications.Item item =
                new PetNotifications.Item(
                        message.eventId,
                        message.kind,
                        message.relatedId,
                        message.subject,
                        new Timestamp(
                                message.createdAt / 1000,
                                (int) (message.createdAt % 1000) * 1000000),
                        false,
                        message.title,
                        message.body);
        if (visibility.isForeground() || post(context, message.uid, message.admin, item, 1)) {
            shown.add(message.eventId);
            while (shown.size() > 256) {
                shown.remove(shown.iterator().next());
            }
            preferences.edit().putStringSet(key, shown).apply();
        }
    }

    public static synchronized void markSeen(
            Context context, String uid, boolean admin, String eventId) {
        markSeen(context, uid, admin, Collections.singletonList(eventId));
    }

    public static synchronized void markSeen(
            Context context, String uid, boolean admin, java.util.Collection<String> eventIds) {
        String key = workKey(uid, admin);
        SharedPreferences preferences =
                context.getSharedPreferences("notification_delivery", Context.MODE_PRIVATE);
        Set<String> shown =
                new LinkedHashSet<>(preferences.getStringSet(key, Collections.emptySet()));
        shown.addAll(eventIds);
        while (shown.size() > 256) {
            shown.remove(shown.iterator().next());
        }
        preferences.edit().putStringSet(key, shown).apply();
    }

    private static boolean post(
            Context context, String uid, boolean admin, PetNotifications.Item newest, int added) {
        if (visibility.isForeground()) {
            return false;
        }
        if (!sameAccount(uid) || !enabled(context, uid) || !phoneAllows(context)) {
            return false;
        }
        if (context.getSharedPreferences("notification_delivery", Context.MODE_PRIVATE)
                .getBoolean("signed_out:" + uid, false)) {
            return false;
        }
        String key = workKey(uid, admin);
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationManager manager = context.getSystemService(NotificationManager.class);
            manager.createNotificationChannel(
                    new NotificationChannel(
                            CHANNEL, "Cập nhật PetStore", NotificationManager.IMPORTANCE_HIGH));
            NotificationChannel channel = manager.getNotificationChannel(CHANNEL);
            if (channel != null && channel.getImportance() == NotificationManager.IMPORTANCE_NONE) {
                return false;
            }
        }
        PendingIntent inbox =
                PendingIntent.getActivity(
                        context,
                        key.hashCode(),
                        NotificationInboxActivity.intent(context, uid, admin),
                        PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        NotificationCompat.Builder builder =
                new NotificationCompat.Builder(context, CHANNEL)
                        .setSmallIcon(R.drawable.ic_stat_pet_notice)
                        .setLargeIcon(
                                BitmapFactory.decodeResource(
                                        context.getResources(),
                                        R.drawable.petstore_cat_foreground,
                                        catIconOptions()))
                        .setColor(ContextCompat.getColor(context, R.color.pet_primary))
                        .setPriority(NotificationCompat.PRIORITY_HIGH)
                        .setDefaults(NotificationCompat.DEFAULT_ALL)
                        .setContentTitle(newest.title())
                        .setContentText(newest.detail())
                        .setStyle(new NotificationCompat.BigTextStyle().bigText(newest.detail()))
                        .setNumber(added)
                        .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                        .setAutoCancel(true)
                        .setContentIntent(inbox);
        try {
            NotificationManagerCompat.from(context).notify(key.hashCode(), builder.build());
            return true;
        } catch (SecurityException permissionChanged) {
            // Android có thể thu hồi quyền thông báo trong lúc yêu cầu đang xử lý.
            return false;
        }
    }

    private static BitmapFactory.Options catIconOptions() {
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inSampleSize = 2;
        return options;
    }
}
