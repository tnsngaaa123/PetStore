package com.example.petstore.room;

import androidx.lifecycle.LiveData;
import androidx.room.Dao;
import androidx.room.Delete;
import androidx.room.Insert;
import androidx.room.Query;
import androidx.room.Update;

import java.util.List;

@Dao
public interface PetRecordDao {

    @Insert
    long insert(PetRecord record);

    @Update
    void update(PetRecord record);

    @Delete
    void delete(PetRecord record);

    @Query("SELECT * FROM pet_records WHERE ownerUid = :uid AND syncStatus != 3 ORDER BY id DESC")
    LiveData<List<PetRecord>> observeVisibleRecords(String uid);

    @Query("SELECT * FROM pet_records WHERE ownerUid = :uid AND syncStatus != 0 ORDER BY id")
    List<PetRecord> getUnsyncedRecords(String uid);

    @Query("SELECT * FROM pet_records WHERE ownerUid = :uid AND syncStatus = 0")
    List<PetRecord> getSyncedRecords(String uid);

    @Query("SELECT * FROM pet_records WHERE id = :recordId AND ownerUid = :uid LIMIT 1")
    LiveData<PetRecord> observeRecord(String uid, int recordId);

    @Query("SELECT * FROM pet_records WHERE id = :recordId AND ownerUid = :uid LIMIT 1")
    PetRecord getRecordById(String uid, int recordId);

    @Query("SELECT * FROM pet_records WHERE firestoreId = :cloudId AND ownerUid = :uid LIMIT 1")
    PetRecord getByCloudId(String uid, String cloudId);
}
