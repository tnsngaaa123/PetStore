package com.example.petstore.service;

import static org.junit.Assert.*;

import android.app.Application;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Context;
import android.content.Intent;

import com.example.petstore.R;
import com.example.petstore.ui.NotificationInboxActivity;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
public class NotificationLifecycleTest {

    @Test
    public void openingTheAppRemovesThePhoneNotification() {
        Context context = RuntimeEnvironment.getApplication();
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        manager.createNotificationChannel(
                new NotificationChannel(
                        "petstore_updates", "PetStore", NotificationManager.IMPORTANCE_HIGH));
        manager.notify(
                12,
                new Notification.Builder(context, "petstore_updates")
                        .setSmallIcon(R.drawable.ic_stat_pet_notice)
                        .setContentTitle("Đã tiếp nhận thú cưng")
                        .build());
        assertEquals(1, Shadows.shadowOf(manager).size());
        NotificationDelivery.activityStarted(context);
        try {
            assertEquals(0, Shadows.shadowOf(manager).size());
        } finally {
            NotificationDelivery.activityStopped(false);
        }
    }

    @Test
    public void notificationTapTargetsTheAccountsInboxDirectly() {
        for (boolean admin : new boolean[] {false, true}) {
            Intent intent =
                    NotificationInboxActivity.intent(
                            RuntimeEnvironment.getApplication(), "account-a", admin);
            assertEquals(
                    NotificationInboxActivity.class.getName(),
                    intent.getComponent().getClassName());
            assertEquals("account-a", intent.getStringExtra("inbox_uid"));
            assertEquals(admin, intent.getBooleanExtra("inbox_admin", !admin));
        }
    }
}
