package com.example.petstore.room;

import static org.junit.Assert.*;

import android.app.Application;
import android.content.Context;

import androidx.room.Room;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
public class LocalPetRecordTest {
    @Test
    public void pendingRecordsPersistAcrossReopenAndStaySeparatedByAccount() {
        Context context = RuntimeEnvironment.getApplication();
        String databaseName = "petstore-final-offline-test";
        context.deleteDatabase(databaseName);
        AppDatabase first =
                Room.databaseBuilder(context, AppDatabase.class, databaseName)
                        .allowMainThreadQueries()
                        .build();
        PetRecord record = new PetRecord();
        record.ownerUid = "customer-a";
        record.firestoreId = "offline-record";
        record.petName = "Milo";
        record.status = PetRecord.PENDING;
        record.syncStatus = PetRecord.CREATE;
        record.localRevision = 1;
        record.imageUrl = "data:image/jpeg;base64,/9j/2Q==";
        record.id = (int) first.petRecordDao().insert(record);
        record.petName = "Milo đã cập nhật";
        record.localRevision++;
        first.petRecordDao().update(record);
        first.close();

        AppDatabase reopened =
                Room.databaseBuilder(context, AppDatabase.class, databaseName)
                        .allowMainThreadQueries()
                        .build();
        try {
            PetRecord restored =
                    reopened.petRecordDao().getByCloudId("customer-a", "offline-record");
            assertNotNull(restored);
            assertEquals("Milo đã cập nhật", restored.petName);
            assertEquals(2, restored.localRevision);
            assertEquals(record.imageUrl, restored.imageUrl);
            assertEquals(1, reopened.petRecordDao().getUnsyncedRecords("customer-a").size());
            assertNull(reopened.petRecordDao().getRecordById("customer-b", restored.id));
            assertTrue(reopened.petRecordDao().getUnsyncedRecords("customer-b").isEmpty());
            restored.syncStatus = PetRecord.SYNCED;
            reopened.petRecordDao().update(restored);
            assertTrue(reopened.petRecordDao().getUnsyncedRecords("customer-a").isEmpty());
            assertEquals(1, reopened.petRecordDao().getSyncedRecords("customer-a").size());
        } finally {
            reopened.close();
            context.deleteDatabase(databaseName);
        }
    }
}
