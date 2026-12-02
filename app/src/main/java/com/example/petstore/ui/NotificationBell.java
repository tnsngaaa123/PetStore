package com.example.petstore.ui;

import android.Manifest;
import android.app.Activity;
import android.os.Build;
import android.view.View;
import android.widget.TextView;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;

import com.example.petstore.service.NotificationDelivery;
import com.example.petstore.service.PetNotifications;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.ListenerRegistration;
import com.google.firebase.firestore.MetadataChanges;

public final class NotificationBell {

    private final Activity screen;
    private final View button;
    private final TextView count;
    private ListenerRegistration listener;
    private final ActivityResultLauncher<String> phonePermission;
    private String activeUid;
    private boolean activeAdmin;

    public NotificationBell(AppCompatActivity screen, View button, TextView count) {
        this.screen = screen;
        this.button = button;
        this.count = count;
        phonePermission =
                screen.registerForActivityResult(
                        new ActivityResultContracts.RequestPermission(),
                        granted -> {
                            if (granted && NotificationDelivery.sameAccount(activeUid)) {
                                NotificationDelivery.checkNow(screen, activeUid, activeAdmin);
                            }
                        });
    }

    public void start(String uid, boolean admin) {
        stop();
        activeUid = uid;
        activeAdmin = admin;
        button.setOnClickListener(
                v -> {
                    if (NotificationDelivery.sameAccount(uid)) {
                        screen.startActivity(NotificationInboxActivity.intent(screen, uid, admin));
                    }
                });
        NotificationDelivery.schedule(screen, uid, admin);
        if (Build.VERSION.SDK_INT >= 33
                && NotificationDelivery.enabled(screen, uid)
                && NotificationDelivery.needsPermission(screen)
                && !NotificationDelivery.askedBefore(screen)) {
            NotificationDelivery.rememberRequest(screen);
            phonePermission.launch(Manifest.permission.POST_NOTIFICATIONS);
        }
        listener =
                PetNotifications.recent(uid, admin)
                        .addSnapshotListener(
                                MetadataChanges.INCLUDE,
                                (snapshot, failure) -> {
                                    if (snapshot == null
                                            || !NotificationDelivery.sameAccount(uid)) {
                                        return;
                                    }
                                    int unread = 0;
                                    for (DocumentSnapshot item : snapshot) {
                                        if (!Boolean.TRUE.equals(item.getBoolean("read"))) {
                                            unread++;
                                        }
                                    }
                                    count.setVisibility(unread == 0 ? View.GONE : View.VISIBLE);
                                    count.setText(unread > 9 ? "9+" : String.valueOf(unread));
                                    button.setContentDescription(
                                            unread == 0
                                                    ? "Thông báo"
                                                    : "Thông báo, " + unread + " chưa đọc");
                                    if (!snapshot.getMetadata().isFromCache()
                                            && !snapshot.getMetadata().hasPendingWrites()) {
                                        NotificationDelivery.show(
                                                screen, uid, admin, snapshot.getDocuments());
                                    }
                                });
    }

    public void stop() {
        if (listener != null) {
            listener.remove();
        }
        listener = null;
    }
}
