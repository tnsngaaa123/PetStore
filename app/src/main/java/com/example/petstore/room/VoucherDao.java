package com.example.petstore.room;

import androidx.room.Dao;
import androidx.room.Delete;
import androidx.room.Insert;
import androidx.room.Query;
import androidx.room.Update;

import java.util.List;

@Dao
public interface VoucherDao {

    @Insert
    void insert(Voucher voucher);

    @Update
    void update(Voucher voucher);

    @Delete
    void delete(Voucher voucher);

    @Query("SELECT * FROM vouchers")
    List<Voucher> getAllVouchers();

    @Query("SELECT * FROM vouchers WHERE isHunted = :isHunted")
    List<Voucher> getHuntedVouchers(boolean isHunted);

    @Query("SELECT * FROM vouchers WHERE code = :code LIMIT 1")
    Voucher getVoucherByCode(String code);

    @Query("SELECT * FROM vouchers WHERE id = :id LIMIT 1")
    Voucher getVoucherById(int id);
}
