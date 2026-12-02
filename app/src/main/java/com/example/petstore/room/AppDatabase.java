package com.example.petstore.room;

import android.content.Context;

import androidx.room.Database;
import androidx.room.Room;
import androidx.room.RoomDatabase;
import androidx.room.migration.Migration;
import androidx.sqlite.db.SupportSQLiteDatabase;

@Database(
        entities = {
            PetRecord.class,
            Product.class,
            CartItem.class,
            Voucher.class,
            OrderHistory.class,
            OrderItem.class
        },
        version = 9,
        exportSchema = false)
public abstract class AppDatabase extends RoomDatabase {

    private static volatile AppDatabase INSTANCE;

    private static final Migration MIGRATION_7_8 =
            new Migration(7, 8) {

                @Override
                public void migrate(SupportSQLiteDatabase database) {
                    database.execSQL("ALTER TABLE pet_records ADD COLUMN ownerUid TEXT");
                    database.execSQL(
                            "ALTER TABLE pet_records ADD COLUMN localRevision INTEGER NOT NULL DEFAULT 0");
                }
            };

    private static final Migration MIGRATION_8_9 =
            new Migration(8, 9) {

                @Override
                public void migrate(SupportSQLiteDatabase database) {
                    database.execSQL("ALTER TABLE pet_records ADD COLUMN earlyPickupState TEXT");
                    database.execSQL(
                            "ALTER TABLE pet_records ADD COLUMN earlyPickupRequestId TEXT");
                }
            };

    public abstract PetRecordDao petRecordDao();

    public abstract ProductDao productDao();

    public abstract CartDao cartDao();

    public abstract VoucherDao voucherDao();

    public abstract OrderHistoryDao orderHistoryDao();

    public static AppDatabase getInstance(Context context) {
        if (INSTANCE == null) {
            synchronized (AppDatabase.class) {
                if (INSTANCE == null) {
                    INSTANCE =
                            Room.databaseBuilder(
                                            context.getApplicationContext(),
                                            AppDatabase.class,
                                            "pet_store_database")
                                    .allowMainThreadQueries()
                                    .addMigrations(MIGRATION_7_8, MIGRATION_8_9)
                                    .build();
                }
            }
        }
        return INSTANCE;
    }
}
