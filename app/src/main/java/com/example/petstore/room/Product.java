package com.example.petstore.room;

import androidx.room.Entity;
import androidx.room.PrimaryKey;

@Entity(tableName = "products")
public class Product {

    @PrimaryKey(autoGenerate = true)
    public int id;

    public String firestoreId;
    public String name;
    public String category;
    public double price;
    public int stock;
    public String imageUrl;
    public String description;
}
