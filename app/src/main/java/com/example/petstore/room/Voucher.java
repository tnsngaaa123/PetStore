package com.example.petstore.room;

import androidx.room.Entity;
import androidx.room.Ignore;
import androidx.room.PrimaryKey;

@Entity(tableName = "vouchers")
public class Voucher {

    @PrimaryKey(autoGenerate = true)
    public int id;

    public String code;
    public double discountValue;
    public String description;
    public int maxUsage;
    public int currentUsage;

    // Đánh dấu người dùng này đã "săn" được chưa (hiện trong danh sách)
    public boolean isHunted;

    @Ignore
    public boolean // Biến tạm dùng cho UI để đánh dấu đang chọn, không lưu vào DB
            isSelected = false;

    @Ignore public boolean available;

    @Ignore public long minSubtotal;
}
