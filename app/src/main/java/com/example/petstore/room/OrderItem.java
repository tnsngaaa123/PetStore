package com.example.petstore.room;

import androidx.room.Entity;
import androidx.room.PrimaryKey;

@Entity(tableName = "order_items")
public class OrderItem {

    @PrimaryKey(autoGenerate = true)
    public int id;

    // Khóa ngoại liên kết với id của OrderHistory
    public int orderId;
    public String productName;
    public String imageUrl;

    // Đơn giá tại thời điểm mua
    public double price;
    public int quantity;

    public OrderItem() {}
}
