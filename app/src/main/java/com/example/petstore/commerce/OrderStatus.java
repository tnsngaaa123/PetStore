package com.example.petstore.commerce;

public final class OrderStatus {

    // Các giá trị này phải tương thích với đơn cũ và quy tắc Firestore đang dùng.
    public static final String PENDING = "Đang chờ tiếp nhận";
    public static final String SHIPPING = "Đang vận chuyển";
    public static final String DELIVERED = "Đã giao";
    public static final String CANCELLED = "Đã hủy";

    private OrderStatus() {}

    public static String normalize(String value) {
        if (value == null) {
            return "";
        }
        switch (value.trim()) {
            case "Chờ duyệt":
            case "Chờ tiếp nhận":
                return PENDING;
            case "Đang giao":
                return SHIPPING;
            case "Thành công":
                return DELIVERED;
            case "Đã huỷ":
                return CANCELLED;
            default:
                return value.trim();
        }
    }

    public static String label(String value) {
        String status = normalize(value);
        switch (status) {
            case PENDING:
                return "Chờ duyệt";
            case SHIPPING:
                return "Đang giao";
            case DELIVERED:
                return "Thành công";
            case CANCELLED:
                return "Đã hủy";
            default:
                return status.isEmpty() ? "Chưa rõ trạng thái" : status;
        }
    }

    public static String next(String value) {
        switch (normalize(value)) {
            case PENDING:
                return SHIPPING;
            case SHIPPING:
                return DELIVERED;
            default:
                return null;
        }
    }
}
