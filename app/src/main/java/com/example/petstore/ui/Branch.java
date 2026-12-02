package com.example.petstore.ui;

public class Branch {

    public String name, address, phone, province, district;
    public double lat, lng;
    public double distance = -1;
    public boolean distanceEstimated;

    public Branch(
            String name,
            String address,
            String phone,
            String province,
            String district,
            double lat,
            double lng) {
        this.name = name;
        this.address = address;
        this.phone = phone;
        this.province = province;
        this.district = district;
        this.lat = lat;
        this.lng = lng;
    }
}
