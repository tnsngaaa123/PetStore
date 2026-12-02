package com.example.petstore.room;

import androidx.room.Entity;
import androidx.room.Ignore;
import androidx.room.PrimaryKey;

@Entity(tableName = "order_history")
public class OrderHistory {

    @PrimaryKey(autoGenerate = true)
    public int id;

    public String itemsSummary;

    // Tổng tiền hàng (chưa bao gồm phí ship và giảm giá voucher)
    public double subTotal;

    // Phí vận chuyển thực tế (tính từ địa chỉ giao đến Chi nhánh Q1)
    public double shipFee;
    public double discountAmount;
    public double totalAmount;
    public String orderDate;
    public String status = "Đang chờ tiếp nhận";

    @Ignore public String firestoreId;

    @Ignore public String recipientName;

    @Ignore public String phone;

    @Ignore public String address;

    @Ignore public long createdAtMillis;

    public OrderHistory() {}
}
