package com.example.petstore.room;

import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.Query;
import androidx.room.Update;

import java.util.List;

@Dao
public interface OrderHistoryDao {

    @Insert
    long insert(OrderHistory order);

    @Insert
    void insertOrderItems(List<OrderItem> items);

    @Query("SELECT * FROM order_history ORDER BY id DESC")
    List<OrderHistory> getAllOrders();

    @Query("SELECT * FROM order_history WHERE id = :orderId LIMIT 1")
    OrderHistory getOrderById(int orderId);

    @Query("SELECT * FROM order_items WHERE orderId = :orderId")
    List<OrderItem> getOrderItemsByOrderId(int orderId);

    @Update
    void updateOrder(OrderHistory order);
}
