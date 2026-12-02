package com.example.petstore.room;

import androidx.room.ColumnInfo;
import androidx.room.Entity;
import androidx.room.PrimaryKey;

import com.google.firebase.firestore.DocumentSnapshot;

import java.util.HashMap;
import java.util.Map;

@Entity(tableName = "pet_records")
public class PetRecord {

    public static final String COLLECTION = "pet_records";
    public static final String PENDING = "đang chờ tiếp nhận";
    public static final String CARING = "đang chăm sóc";
    public static final String REJECTED = "bị từ chối";
    public static final String COMPLETED = "đã hoàn tất";
    public static final String PICKUP_REQUESTED = "requested";
    public static final String PICKUP_APPROVED = "approved";
    public static final String PICKUP_DECLINED = "declined";
    public static final int SYNCED = 0;
    public static final int CREATE = 1;
    public static final int EDIT = 2;
    public static final int CANCEL = 3;
    public static final int PICK_UP_EARLY = 4;

    @PrimaryKey(autoGenerate = true)
    public int id;

    public String firestoreId;
    public String ownerUid;

    @ColumnInfo(defaultValue = "0")
    public long localRevision;

    public String petImageUri;
    public String imageUrl;
    public String petName;
    public String petBreed;
    public int petAge;
    public String medicalHistory;
    public String branchName;
    public String sendMethod;
    public String startDate;
    public String endDate;
    public String foodType;
    public double foodPrice;
    public String postCareMethod;
    public double totalCost;
    public String status;
    public String earlyPickupState;
    public String earlyPickupRequestId;
    public int syncStatus;
    public double distance;

    public boolean canEdit() {
        return PENDING.equals(status) && syncStatus != CANCEL;
    }

    public boolean canPickUpEarly() {
        return CARING.equals(status)
                && syncStatus == SYNCED
                && !hasPendingPickup()
                && !PICKUP_APPROVED.equals(earlyPickupState);
    }

    public boolean hasPendingPickup() {
        return PICKUP_REQUESTED.equals(earlyPickupState);
    }

    public String pickupStatusLabel() {
        if (syncStatus == PICK_UP_EARLY) {
            return "Yêu cầu đón sớm đang chờ đồng bộ";
        }
        if (hasPendingPickup()) {
            return "Đón sớm · Chờ admin duyệt";
        }
        if (PICKUP_DECLINED.equals(earlyPickupState)) {
            return "Yêu cầu đón sớm đã bị từ chối";
        }
        if (PICKUP_APPROVED.equals(earlyPickupState)) {
            return "Đã duyệt đón sớm";
        }
        return "";
    }

    public String imageModel() {
        return imageUrl == null || imageUrl.isEmpty() ? petImageUri : imageUrl;
    }

    public Map<String, Object> toCloud() {
        Map<String, Object> data = new HashMap<>();
        data.put("ownerUid", ownerUid);
        data.put("petName", petName);
        data.put("petBreed", petBreed);
        data.put("petAge", petAge);
        data.put("medicalHistory", medicalHistory);
        data.put("branchName", branchName);
        data.put("sendMethod", sendMethod);
        data.put("postCareMethod", postCareMethod);
        data.put("foodType", foodType);
        data.put("foodPrice", foodPrice);
        data.put("startDate", startDate);
        data.put("endDate", endDate);
        data.put("imageUrl", imageUrl);
        data.put("distance", distance);
        data.put("totalCost", totalCost);
        data.put("status", status);
        return data;
    }

    public static PetRecord fromCloud(DocumentSnapshot document) {
        PetRecord record = new PetRecord();
        record.firestoreId = document.getId();
        record.ownerUid = document.getString("ownerUid");
        record.petName = document.getString("petName");
        record.petBreed = document.getString("petBreed");
        Long age = document.getLong("petAge");
        record.petAge = age == null ? 0 : age.intValue();
        record.medicalHistory = document.getString("medicalHistory");
        record.branchName = document.getString("branchName");
        record.sendMethod = document.getString("sendMethod");
        record.postCareMethod = document.getString("postCareMethod");
        record.foodType = document.getString("foodType");
        record.foodPrice = readDouble(document, "foodPrice", 0);
        record.startDate = document.getString("startDate");
        record.endDate = document.getString("endDate");
        record.imageUrl = document.getString("imageUrl");
        record.distance = readDouble(document, "distance", -1);
        record.totalCost = readDouble(document, "totalCost", 0);
        record.status = document.getString("status");
        record.earlyPickupState = document.getString("earlyPickupState");
        record.earlyPickupRequestId = document.getString("earlyPickupRequestId");
        return record;
    }

    private static double readDouble(DocumentSnapshot document, String key, double fallback) {
        Double value = document.getDouble(key);
        return value == null ? fallback : value;
    }
}
