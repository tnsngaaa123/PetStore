package com.example.petstore.service;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.work.Worker;
import androidx.work.WorkerParameters;

import com.google.android.gms.tasks.Tasks;
import com.google.firebase.firestore.FirebaseFirestoreException;
import com.google.firebase.firestore.QuerySnapshot;
import com.google.firebase.firestore.Source;

import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

public class NotificationWorker extends Worker {

    public NotificationWorker(@NonNull Context context, @NonNull WorkerParameters parameters) {
        super(context, parameters);
    }

    @NonNull
    @Override
    public Result doWork() {
        String uid = getInputData().getString(NotificationDelivery.UID);
        boolean admin = getInputData().getBoolean(NotificationDelivery.ADMIN, false);
        Context context = getApplicationContext();
        if (!NotificationDelivery.sameAccount(uid)
                || !NotificationDelivery.enabled(context, uid)
                || !NotificationDelivery.phoneAllows(context)) {
            return Result.success();
        }
        try {
            try {
                Tasks.await(PushRegistration.sync(context, uid), 20, TimeUnit.SECONDS);
            } catch (ExecutionException | TimeoutException registrationUnavailable) {
                // Tiếp tục kiểm tra hộp thư khi tạm thời chưa đăng ký được thông báo đẩy.
            }
            QuerySnapshot snapshot =
                    Tasks.await(
                            PetNotifications.recent(uid, admin).get(Source.SERVER),
                            20,
                            TimeUnit.SECONDS);
            NotificationDelivery.show(context, uid, admin, snapshot.getDocuments());
            return Result.success();
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            return Result.retry();
        } catch (ExecutionException error) {
            if (error.getCause() instanceof FirebaseFirestoreException
                    && ((FirebaseFirestoreException) error.getCause()).getCode()
                            == FirebaseFirestoreException.Code.PERMISSION_DENIED) {
                return Result.success();
            }
            return Result.retry();
        } catch (TimeoutException error) {
            return Result.retry();
        }
    }
}
