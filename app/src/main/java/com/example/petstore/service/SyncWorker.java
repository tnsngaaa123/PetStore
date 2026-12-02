package com.example.petstore.service;

import android.content.Context;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.work.Worker;
import androidx.work.WorkerParameters;

import com.example.petstore.room.AppDatabase;
import com.example.petstore.room.PetRecord;
import com.example.petstore.room.PetRecordDao;
import com.google.android.gms.tasks.Tasks;
import com.google.firebase.firestore.DocumentReference;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.FirebaseFirestoreException;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutionException;

public class SyncWorker extends Worker {

    public static final String OWNER_UID = "ownerUid";

    public SyncWorker(@NonNull Context context, @NonNull WorkerParameters workerParams) {
        super(context, workerParams);
    }

    @NonNull
    @Override
    public Result doWork() {
        String uid = getInputData().getString(OWNER_UID);
        if (uid == null || !uid.equals(PetCareRepository.currentUid())) {
            return Result.success();
        }
        AppDatabase db = AppDatabase.getInstance(getApplicationContext());
        FirebaseFirestore firestore = FirebaseFirestore.getInstance();
        PetRecordDao records = db.petRecordDao();
        boolean retry = false;
        for (PetRecord queued : records.getUnsyncedRecords(uid)) {
            if (isStopped() || !uid.equals(PetCareRepository.currentUid())) {
                return Result.success();
            }
            PetRecord pending = records.getRecordById(uid, queued.id);
            if (pending == null || pending.syncStatus == PetRecord.SYNCED) {
                continue;
            }
            try {
                PetRecord confirmed = syncRecord(firestore, pending);
                db.runInTransaction(() -> acknowledge(records, pending, confirmed));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return Result.retry();
            } catch (ExecutionException e) {
                Throwable failure = e.getCause();
                Log.w("PetRecordSync", "Care record sync failed", failure);
                if (failure instanceof FirebaseFirestoreException) {
                    FirebaseFirestoreException.Code code =
                            ((FirebaseFirestoreException) failure).getCode();
                    if (code == FirebaseFirestoreException.Code.PERMISSION_DENIED
                            || code == FirebaseFirestoreException.Code.INVALID_ARGUMENT) {
                        continue;
                    }
                }
                retry = true;
            }
        }
        return retry ? Result.retry() : Result.success();
    }

    private PetRecord syncRecord(FirebaseFirestore firestore, PetRecord pending)
            throws InterruptedException, ExecutionException {
        DocumentReference reference =
                firestore.collection(PetRecord.COLLECTION).document(pending.firestoreId);
        return Tasks.await(
                firestore.runTransaction(
                        transaction -> {
                            DocumentSnapshot existing = transaction.get(reference);
                            if (!existing.exists()) {
                                if (pending.syncStatus != PetRecord.CREATE) {
                                    return null;
                                }
                                transaction.set(reference, pending.toCloud());
                                PetNotifications.writeForAdmins(
                                        transaction,
                                        PetNotifications.CARE_CREATED,
                                        pending.firestoreId,
                                        pending.petName,
                                        null);
                                return pending;
                            }
                            PetRecord remote = PetRecord.fromCloud(existing);
                            if (!pending.ownerUid.equals(remote.ownerUid)) {
                                throw new FirebaseFirestoreException(
                                        "Care record owner changed",
                                        FirebaseFirestoreException.Code.PERMISSION_DENIED);
                            }
                            switch (pending.syncStatus) {
                                case PetRecord.CREATE:
                                case PetRecord.EDIT:
                                    if (PetRecord.PENDING.equals(remote.status)) {
                                        transaction.set(reference, pending.toCloud());
                                        return pending;
                                    }
                                    return remote;
                                case PetRecord.CANCEL:
                                    if (PetRecord.PENDING.equals(remote.status)) {
                                        transaction.delete(reference);
                                        return null;
                                    }
                                    return remote;
                                case PetRecord.PICK_UP_EARLY:
                                    String requestId = pending.earlyPickupRequestId;
                                    if (requestId == null) {
                                        String legacy =
                                                pending.ownerUid
                                                        + "/"
                                                        + pending.firestoreId
                                                        + "/"
                                                        + pending.localRevision;
                                        requestId =
                                                UUID.nameUUIDFromBytes(
                                                                legacy.getBytes(
                                                                        StandardCharsets.UTF_8))
                                                        .toString();
                                    }
                                    if (remote.canPickUpEarly()
                                            && !requestId.equals(remote.earlyPickupRequestId)) {
                                        Map<String, Object> change = new HashMap<>();
                                        change.put("earlyPickupState", PetRecord.PICKUP_REQUESTED);
                                        change.put("earlyPickupRequestId", requestId);
                                        transaction.update(reference, change);
                                        PetNotifications.writeForAdmins(
                                                transaction,
                                                PetNotifications.PICKUP_REQUESTED,
                                                remote.firestoreId,
                                                remote.petName,
                                                requestId);
                                        remote.earlyPickupState = PetRecord.PICKUP_REQUESTED;
                                        remote.earlyPickupRequestId = requestId;
                                    }
                                    return remote;
                                default:
                                    return remote;
                            }
                        }));
    }

    private void acknowledge(PetRecordDao records, PetRecord pending, PetRecord confirmed) {
        PetRecord latest = records.getRecordById(pending.ownerUid, pending.id);
        if (latest == null || latest.localRevision != pending.localRevision) {
            return;
        }
        if (confirmed == null) {
            records.delete(latest);
        } else {
            confirmed.id = latest.id;
            confirmed.localRevision = latest.localRevision;
            confirmed.syncStatus = PetRecord.SYNCED;
            records.update(confirmed);
        }
    }
}
