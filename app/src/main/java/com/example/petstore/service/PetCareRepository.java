package com.example.petstore.service;

import android.content.Context;

import androidx.work.Constraints;
import androidx.work.Data;
import androidx.work.ExistingWorkPolicy;
import androidx.work.NetworkType;
import androidx.work.OneTimeWorkRequest;
import androidx.work.WorkManager;

import com.example.petstore.room.AppDatabase;
import com.example.petstore.room.PetRecord;
import com.example.petstore.room.PetRecordDao;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.QuerySnapshot;
import com.google.firebase.firestore.Source;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class PetCareRepository {

    private static final ExecutorService LOCAL_IO = Executors.newSingleThreadExecutor();
    private final Context context;
    private final AppDatabase db;
    private final String uid;

    public PetCareRepository(Context context, String uid) {
        this.context = context.getApplicationContext();
        this.db = AppDatabase.getInstance(context);
        this.uid = uid;
    }

    public static String currentUid() {
        FirebaseUser user = FirebaseAuth.getInstance().getCurrentUser();
        return user == null ? null : user.getUid();
    }

    public static void runLocal(Runnable task) {
        LOCAL_IO.execute(task);
    }

    public boolean save(PetRecord draft, int recordId) {
        if (!uid.equals(currentUid())) {
            return false;
        }
        boolean saved =
                db.runInTransaction(
                        () -> {
                            PetRecordDao records = db.petRecordDao();
                            draft.ownerUid = uid;
                            draft.status = PetRecord.PENDING;
                            if (recordId == -1) {
                                if (records.getByCloudId(uid, draft.firestoreId) != null) {
                                    return true;
                                }
                                draft.syncStatus = PetRecord.CREATE;
                                draft.localRevision = 1;
                                records.insert(draft);
                                return true;
                            }
                            PetRecord current = records.getRecordById(uid, recordId);
                            if (current == null || !current.canEdit()) {
                                return false;
                            }
                            draft.id = current.id;
                            draft.firestoreId = current.firestoreId;
                            draft.localRevision = current.localRevision + 1;
                            draft.syncStatus =
                                    current.syncStatus == PetRecord.CREATE
                                            ? PetRecord.CREATE
                                            : PetRecord.EDIT;
                            records.update(draft);
                            return true;
                        });
        if (saved) {
            enqueueSync();
        }
        return saved;
    }

    public boolean queueAction(int recordId, int action) {
        if (!uid.equals(currentUid())) {
            return false;
        }
        boolean queued =
                db.runInTransaction(
                        () -> {
                            PetRecordDao records = db.petRecordDao();
                            PetRecord record = records.getRecordById(uid, recordId);
                            if (record == null) {
                                return false;
                            }
                            boolean allowed =
                                    action == PetRecord.CANCEL && record.canEdit()
                                            || action == PetRecord.PICK_UP_EARLY
                                                    && record.canPickUpEarly();
                            if (!allowed) {
                                return false;
                            }
                            record.syncStatus = action;
                            record.localRevision++;
                            if (action == PetRecord.PICK_UP_EARLY) {
                                record.earlyPickupRequestId =
                                        java.util.UUID.randomUUID().toString();
                            }
                            records.update(record);
                            return true;
                        });
        if (queued) {
            enqueueSync();
        }
        return queued;
    }

    public void enqueueSync() {
        Constraints constraints =
                new Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build();
        Data input = new Data.Builder().putString(SyncWorker.OWNER_UID, uid).build();
        OneTimeWorkRequest request =
                new OneTimeWorkRequest.Builder(SyncWorker.class)
                        .setConstraints(constraints)
                        .setInputData(input)
                        .build();
        WorkManager.getInstance(context)
                .enqueueUniqueWork(
                        "PetRecordSync:" + uid, ExistingWorkPolicy.APPEND_OR_REPLACE, request);
    }

    public void mergeCloud(QuerySnapshot snapshot) {
        if (snapshot.getMetadata().isFromCache() || snapshot.getMetadata().hasPendingWrites()) {
            return;
        }
        runLocal(
                () -> {
                    if (!uid.equals(currentUid())) {
                        return;
                    }
                    List<PetRecord> possiblyRemoved =
                            db.runInTransaction(
                                    () -> {
                                        PetRecordDao records = db.petRecordDao();
                                        Set<String> cloudIds = new HashSet<>();
                                        for (DocumentSnapshot document : snapshot) {
                                            cloudIds.add(document.getId());
                                            PetRecord existing =
                                                    records.getByCloudId(uid, document.getId());
                                            if (existing != null
                                                    && existing.syncStatus != PetRecord.SYNCED) {
                                                continue;
                                            }
                                            PetRecord received = PetRecord.fromCloud(document);
                                            if (!uid.equals(received.ownerUid)) {
                                                continue;
                                            }
                                            if (existing == null) {
                                                records.insert(received);
                                            } else if (canAcceptStatus(
                                                    existing.status, received.status)) {
                                                received.id = existing.id;
                                                received.localRevision = existing.localRevision;
                                                records.update(received);
                                            }
                                        }
                                        List<PetRecord> missing = new ArrayList<>();
                                        for (PetRecord existing : records.getSyncedRecords(uid)) {
                                            if (!cloudIds.contains(existing.firestoreId)) {
                                                missing.add(existing);
                                            }
                                        }
                                        return missing;
                                    });
                    for (PetRecord record : possiblyRemoved) {
                        confirmRemoteDeletion(record);
                    }
                });
    }

    private boolean canAcceptStatus(String local, String remote) {
        if (PetRecord.COMPLETED.equals(local) || PetRecord.REJECTED.equals(local)) {
            return local.equals(remote);
        }
        return !PetRecord.CARING.equals(local)
                || PetRecord.CARING.equals(remote)
                || PetRecord.COMPLETED.equals(remote);
    }

    private void confirmRemoteDeletion(PetRecord record) {
        // Sự kiện listener có thể đến trước transaction đã đồng bộ bản ghi local này.
        FirebaseFirestore.getInstance()
                .collection(PetRecord.COLLECTION)
                .document(record.firestoreId)
                .get(Source.SERVER)
                .addOnSuccessListener(
                        snapshot -> {
                            if (snapshot.exists()) {
                                return;
                            }
                            runLocal(
                                    () ->
                                            db.runInTransaction(
                                                    () -> {
                                                        PetRecordDao records = db.petRecordDao();
                                                        PetRecord current =
                                                                records.getRecordById(
                                                                        uid, record.id);
                                                        if (current != null
                                                                && current.syncStatus
                                                                        == PetRecord.SYNCED
                                                                && current.localRevision
                                                                        == record.localRevision) {
                                                            records.delete(current);
                                                        }
                                                    }));
                        });
    }
}
