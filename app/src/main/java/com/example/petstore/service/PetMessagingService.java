package com.example.petstore.service;

import androidx.annotation.NonNull;

import com.example.petstore.utils.UserProfileStore;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.messaging.FirebaseMessagingService;
import com.google.firebase.messaging.RemoteMessage;

public class PetMessagingService extends FirebaseMessagingService {

    @Override
    public void onMessageReceived(@NonNull RemoteMessage remote) {
        if (PushRegistration.emulator()) {
            return;
        }
        PushMessage message = PushMessage.parse(remote.getData(), System.currentTimeMillis());
        if (message == null || !NotificationDelivery.sameAccount(message.uid)) {
            return;
        }
        String role = UserProfileStore.preferences(this, message.uid).getString("role", "");
        if (message.admin != "admin".equals(role)) {
            return;
        }
        NotificationDelivery.showPush(this, message);
    }

    @Override
    public void onNewToken(@NonNull String token) {
        FirebaseUser user = FirebaseAuth.getInstance().getCurrentUser();
        if (user != null) {
            PushRegistration.sync(this, user.getUid());
        }
    }

    @Override
    public void onDeletedMessages() {
        FirebaseUser user = FirebaseAuth.getInstance().getCurrentUser();
        if (user != null) {
            boolean admin =
                    "admin"
                            .equals(
                                    UserProfileStore.preferences(this, user.getUid())
                                            .getString("role", ""));
            NotificationDelivery.checkNow(this, user.getUid(), admin);
        }
    }
}
