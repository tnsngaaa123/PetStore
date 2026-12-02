package com.example.petstore.admin;

import com.google.firebase.firestore.DocumentSnapshot;

import java.util.Map;

public final class CareCustomer {

    public final String uid;
    public final String name;
    public final String phone;
    public final String address;

    public CareCustomer(String uid, String name, String phone, String address) {
        this.uid = uid;
        this.name = name;
        this.phone = phone;
        this.address = address;
    }

    public static CareCustomer fromCloud(DocumentSnapshot document) {
        Map<String, Object> data = document.getData();
        String address = text(data, "address");
        if (address.isEmpty()) {
            StringBuilder parts = new StringBuilder();
            for (String field : new String[] {"street_address", "ward", "district", "province"}) {
                String part = text(data, field);
                if (part.isEmpty()) {
                    continue;
                }
                if (parts.length() > 0) {
                    parts.append(", ");
                }
                parts.append(part);
            }
            address = parts.toString();
        }
        return new CareCustomer(document.getId(), text(data, "name"), text(data, "phone"), address);
    }

    private static String text(Map<String, Object> data, String key) {
        Object value = data == null ? null : data.get(key);
        return value instanceof String ? ((String) value).trim() : "";
    }
}
