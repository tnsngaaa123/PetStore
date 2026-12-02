package com.example.petstore.room;

import androidx.room.Entity;
import androidx.room.Ignore;
import androidx.room.PrimaryKey;

@Entity(tableName = "cart_items")
public class CartItem {

    @PrimaryKey(autoGenerate = true)
    public int cartId;

    public int productId;
    public String productName;
    public double price;
    public int quantity;
    public String imageUrl;

    // Giới hạn số lượng mua theo tồn kho của sản phẩm.
    public int stock;

    @Ignore public String productFirestoreId;

    // Biến này chỉ dùng cho UI (Checkbox), không lưu xuống Database
    @Ignore public boolean isSelected = false;
}
