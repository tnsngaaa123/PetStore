package com.example.petstore.commerce;

import android.text.TextUtils;

import com.example.petstore.room.CartItem;
import com.example.petstore.room.OrderHistory;
import com.example.petstore.room.OrderItem;
import com.example.petstore.room.Product;
import com.google.android.gms.tasks.Task;
import com.google.firebase.Timestamp;
import com.google.firebase.firestore.CollectionReference;
import com.google.firebase.firestore.DocumentReference;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FieldValue;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.FirebaseFirestoreException;

import java.text.DateFormat;
import java.text.Normalizer;
import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public final class Commerce {

    public static final String[] CATEGORIES = {
        "Thức ăn", "Thức uống", "Vòng cổ", "Dây dẫn", "Balo", "Khác"
    };
    public static final String PENDING = OrderStatus.PENDING;
    public static final String SHIPPING = OrderStatus.SHIPPING;
    public static final String DELIVERED = OrderStatus.DELIVERED;
    public static final String CANCELLED = OrderStatus.CANCELLED;
    public static final int MAX_ORDER_LINES = 5;
    public static final int MAX_QUANTITY = 9999;
    public static final long MAX_PRICE = 100_000_000L;
    private static final Locale VIETNAM = Locale.forLanguageTag("vi-VN");

    private Commerce() {}

    public static FirebaseFirestore db() {
        return FirebaseFirestore.getInstance();
    }

    public static CollectionReference cart(String uid) {
        return db().collection("Users").document(uid).collection("Cart");
    }

    public static CollectionReference ownedVouchers(String uid) {
        return db().collection("Users").document(uid).collection("OwnedVouchers");
    }

    public static String money(double amount) {
        return NumberFormat.getIntegerInstance(VIETNAM).format(amount) + " ₫";
    }

    public static String searchKey(String value) {
        return Normalizer.normalize(value.toLowerCase(Locale.ROOT), Normalizer.Form.NFD)
                .replaceAll("\\p{M}+", "")
                .replace('đ', 'd');
    }

    public static String field(DocumentSnapshot doc, String key) {
        String value = doc.getString(key);
        return value == null ? "" : value;
    }

    public static long number(DocumentSnapshot doc, String key) {
        Long value = doc.getLong(key);
        return value == null ? 0L : value;
    }

    public static boolean active(DocumentSnapshot doc) {
        return doc.exists() && !Boolean.FALSE.equals(doc.getBoolean("active"));
    }

    public static Product product(DocumentSnapshot doc) {
        Product product = new Product();
        product.firestoreId = doc.getId();
        product.name = field(doc, "name");
        product.category = field(doc, "category");
        product.description = field(doc, "description");
        product.imageUrl = field(doc, "imageUrl");
        product.price = number(doc, "price");
        product.stock = (int) Math.max(0, Math.min(Integer.MAX_VALUE, number(doc, "stock")));
        return product;
    }

    public static boolean shipFeeValid(long fee) {
        return fee == 26000 || fee == 30000 || fee == 36000 || fee == 40000;
    }

    public static boolean voucherAvailable(DocumentSnapshot voucher) {
        return active(voucher)
                && number(voucher, "discountValue") > 0
                && number(voucher, "currentUsage") < number(voucher, "maxUsage");
    }

    public static String nextOrderStatus(String current) {
        return OrderStatus.next(current);
    }

    public static Task<String> checkout(
            String orderId,
            String uid,
            List<CartItem> selection,
            String name,
            String phone,
            String address,
            long shipFee,
            String voucherCode,
            long quotedDiscount) {
        FirebaseFirestore db = db();
        DocumentReference orderRef = db.collection("Orders").document(orderId);
        return db.runTransaction(
                tx -> {
                    DocumentSnapshot existing = tx.get(orderRef);
                    if (existing.exists()) {
                        if (!uid.equals(field(existing, "ownerUid"))) {
                            throw invalid("Không tìm thấy đơn hàng.");
                        }
                        if (CANCELLED.equals(OrderStatus.normalize(field(existing, "status")))) {
                            throw new CancelledCheckoutException();
                        }
                        return orderId;
                    }
                    if (selection.isEmpty() || selection.size() > MAX_ORDER_LINES) {
                        throw invalid(
                                "Vui lòng chọn từ 1 đến " + MAX_ORDER_LINES + " sản phẩm mỗi đơn.");
                    }
                    DocumentSnapshot profile = tx.get(db.collection("Users").document(uid));
                    if (!name.equals(field(profile, "name"))
                            || !phone.equals(field(profile, "phone"))
                            || !address.equals(field(profile, "address"))
                            || !shipFeeValid(shipFee)
                            || shipFee != number(profile, "shipFee")) {
                        throw invalid(
                                "Thông tin giao hàng đã thay đổi. Hãy mở hồ sơ để cập nhật lại.");
                    }
                    Map<String, Object> items = new LinkedHashMap<>();
                    Map<DocumentReference, Long> stockUpdates = new LinkedHashMap<>();
                    long subtotal = 0;
                    for (CartItem row : selection) {
                        String id = row.productFirestoreId;
                        if (id == null || id.isEmpty() || items.containsKey(id)) {
                            throw invalid("Có sản phẩm không còn hợp lệ trong giỏ hàng.");
                        }
                        DocumentReference ref = db.collection("Products").document(id);
                        DocumentSnapshot product = tx.get(ref);
                        DocumentSnapshot cartRow = tx.get(cart(uid).document(id));
                        if (!cartRow.exists() || row.quantity != number(cartRow, "quantity")) {
                            throw invalid("Giỏ hàng đã thay đổi. Hãy kiểm tra lại trước khi đặt.");
                        }
                        long stock = number(product, "stock");
                        long price = number(product, "price");
                        String productName = field(product, "name");
                        if (!active(product)
                                || row.quantity < 1
                                || row.quantity > MAX_QUANTITY
                                || row.quantity > stock) {
                            throw invalid("Sản phẩm “" + row.productName + "” không còn đủ hàng.");
                        }
                        if (price != row.price || !productName.equals(row.productName)) {
                            throw invalid("Thông tin sản phẩm đã đổi. Hãy kiểm tra lại giỏ hàng.");
                        }
                        if (price <= 0 || price > MAX_PRICE) {
                            throw invalid("Giá sản phẩm không hợp lệ.");
                        }
                        subtotal += price * row.quantity;
                        Map<String, Object> item = new HashMap<>();
                        item.put("productName", productName);
                        item.put("price", price);
                        item.put("quantity", row.quantity);
                        items.put(id, item);
                        stockUpdates.put(ref, stock - row.quantity);
                    }
                    DocumentSnapshot voucher = null;
                    long discount = 0;
                    if (!voucherCode.isEmpty()) {
                        DocumentSnapshot owned = tx.get(ownedVouchers(uid).document(voucherCode));
                        voucher = tx.get(db.collection("Vouchers").document(voucherCode));
                        if (!owned.exists() || !voucherAvailable(voucher)) {
                            throw invalid("Voucher đã hết lượt hoặc không còn hiệu lực.");
                        }
                        if (subtotal < number(voucher, "minSubtotal")) {
                            throw invalid("Tiền sản phẩm chưa đạt mức tối thiểu để dùng voucher.");
                        }
                        discount = Math.min(subtotal + shipFee, number(voucher, "discountValue"));
                    }
                    if (discount != quotedDiscount) {
                        throw invalid("Mức giảm giá đã thay đổi. Hãy kiểm tra lại voucher.");
                    }
                    Map<String, Object> order = new HashMap<>();
                    order.put("ownerUid", uid);
                    order.put("recipientName", name);
                    order.put("phone", phone);
                    order.put("address", address);
                    order.put("status", PENDING);
                    order.put("createdAt", FieldValue.serverTimestamp());
                    order.put("subTotal", subtotal);
                    order.put("shipFee", shipFee);
                    order.put("discountAmount", discount);
                    order.put("totalAmount", subtotal + shipFee - discount);
                    order.put("voucherCode", voucherCode);
                    order.put("productIds", new ArrayList<>(items.keySet()));
                    order.put("items", items);
                    tx.set(orderRef, order);
                    for (Map.Entry<DocumentReference, Long> update : stockUpdates.entrySet()) {
                        tx.update(
                                update.getKey(),
                                "stock",
                                update.getValue(),
                                "lastOrderId",
                                orderId);
                        tx.delete(cart(uid).document(update.getKey().getId()));
                    }
                    if (voucher != null) {
                        tx.update(
                                voucher.getReference(),
                                "currentUsage",
                                number(voucher, "currentUsage") + 1,
                                "lastOrderId",
                                orderId);
                    }
                    return orderId;
                });
    }

    public static Task<Void> cancelOrder(String orderId) {
        String sessionUid = com.example.petstore.service.PetCareRepository.currentUid();
        DocumentReference orderRef = db().collection("Orders").document(orderId);
        return db().runTransaction(
                        tx -> {
                            if (sessionUid == null
                                    || !sessionUid.equals(
                                            com.example.petstore.service.PetCareRepository
                                                    .currentUid())) {
                                throw invalid(
                                        "Phiên đăng nhập đã thay đổi. Vui lòng mở lại đơn hàng.");
                            }
                            DocumentSnapshot order = tx.get(orderRef);
                            if (!order.exists()
                                    || !PENDING.equals(
                                            OrderStatus.normalize(field(order, "status")))) {
                                throw invalid("Chỉ có thể hủy đơn đang chờ duyệt.");
                            }
                            Object rawIds = order.get("productIds");
                            Object rawItems = order.get("items");
                            if (!(rawIds instanceof List)
                                    || !(rawItems instanceof Map)
                                    || ((List<?>) rawIds).isEmpty()
                                    || ((List<?>) rawIds).size() > MAX_ORDER_LINES) {
                                throw invalid(
                                        "Chi tiết đơn hàng không hợp lệ. Chưa thực hiện hủy.");
                            }
                            Map<DocumentReference, Long> restored = new LinkedHashMap<>();
                            // Transaction Firestore phải đọc xong dữ liệu trước khi bắt đầu ghi.
                            for (Object rawId : (List<?>) rawIds) {
                                if (!(rawId instanceof String)
                                        || !((String) rawId).matches("[A-Za-z0-9_-]{1,128}")) {
                                    throw invalid("Mã sản phẩm trong đơn không hợp lệ.");
                                }
                                String id = (String) rawId;
                                Object rawLine = ((Map<?, ?>) rawItems).get(id);
                                if (!(rawLine instanceof Map)
                                        || !(((Map<?, ?>) rawLine).get("quantity")
                                                instanceof Number)) {
                                    throw invalid("Số lượng trong đơn không hợp lệ.");
                                }
                                Number storedQuantity =
                                        (Number) ((Map<?, ?>) rawLine).get("quantity");
                                long quantity = storedQuantity.longValue();
                                DocumentReference productRef =
                                        db().collection("Products").document(id);
                                if (quantity < 1
                                        || quantity > MAX_QUANTITY
                                        || quantity != storedQuantity.doubleValue()
                                        || restored.containsKey(productRef)) {
                                    throw invalid("Số lượng trong đơn không hợp lệ.");
                                }
                                DocumentSnapshot product = tx.get(productRef);
                                long stock = number(product, "stock");
                                if (!product.exists()
                                        || stock < 0
                                        || stock > 1_000_000L - quantity) {
                                    throw invalid(
                                            "Không thể hoàn tồn kho. Hãy kiểm tra sản phẩm trước khi hủy đơn.");
                                }
                                restored.put(productRef, stock + quantity);
                            }
                            String code = field(order, "voucherCode");
                            DocumentSnapshot voucher =
                                    code.isEmpty()
                                            ? null
                                            : tx.get(db().collection("Vouchers").document(code));
                            if (voucher != null
                                    && (!voucher.exists() || number(voucher, "currentUsage") < 1)) {
                                throw invalid(
                                        "Không thể hoàn lượt voucher. Hãy kiểm tra voucher trước khi hủy đơn.");
                            }
                            tx.update(orderRef, "status", CANCELLED);
                            for (Map.Entry<DocumentReference, Long> entry : restored.entrySet()) {
                                tx.update(
                                        entry.getKey(),
                                        "stock",
                                        entry.getValue(),
                                        "lastOrderId",
                                        orderId);
                            }
                            if (voucher != null) {
                                tx.update(
                                        voucher.getReference(),
                                        "currentUsage",
                                        number(voucher, "currentUsage") - 1,
                                        "lastOrderId",
                                        orderId);
                            }
                            com.example.petstore.service.PetNotifications.writeForUser(
                                    tx,
                                    field(order, "ownerUid"),
                                    com.example.petstore.service.PetNotifications.ORDER_CANCELLED,
                                    orderId,
                                    orderId,
                                    null);
                            return null;
                        });
    }

    public static final class CancelledCheckoutException extends FirebaseFirestoreException {

        CancelledCheckoutException() {
            super(
                    "Đơn đặt trước đó đã hủy. Hãy bấm Đặt hàng lại để tạo đơn mới.",
                    Code.FAILED_PRECONDITION);
        }
    }

    private static FirebaseFirestoreException invalid(String message) {
        return new FirebaseFirestoreException(
                message, FirebaseFirestoreException.Code.FAILED_PRECONDITION);
    }

    public static String error(Exception failure, String fallback) {
        if (failure instanceof FirebaseFirestoreException) {
            FirebaseFirestoreException.Code code = ((FirebaseFirestoreException) failure).getCode();
            if (code == FirebaseFirestoreException.Code.FAILED_PRECONDITION
                    && failure.getMessage() != null
                    && !failure.getMessage().startsWith("FAILED_PRECONDITION:")) {
                return failure.getMessage();
            }
            if (code == FirebaseFirestoreException.Code.UNAVAILABLE
                    || code == FirebaseFirestoreException.Code.DEADLINE_EXCEEDED) {
                return "Không kết nối được máy chủ. Vui lòng kiểm tra mạng và thử lại.";
            }
            if (code == FirebaseFirestoreException.Code.PERMISSION_DENIED) {
                return "Firebase từ chối thao tác. Hãy kiểm tra quyền tài khoản và quy tắc Firestore.";
            }
        }
        return fallback;
    }

    public static OrderHistory order(DocumentSnapshot doc) {
        OrderHistory order = new OrderHistory();
        order.firestoreId = doc.getId();
        order.status = OrderStatus.normalize(field(doc, "status"));
        order.recipientName = field(doc, "recipientName");
        order.phone = field(doc, "phone");
        order.address = field(doc, "address");
        Timestamp stamp = doc.getTimestamp("createdAt");
        order.createdAtMillis = stamp == null ? 0 : stamp.toDate().getTime();
        order.orderDate =
                stamp == null
                        ? "Đang cập nhật"
                        : DateFormat.getDateTimeInstance(
                                        DateFormat.SHORT, DateFormat.SHORT, VIETNAM)
                                .format(stamp.toDate());
        order.subTotal = number(doc, "subTotal");
        order.shipFee = number(doc, "shipFee");
        order.discountAmount = number(doc, "discountAmount");
        order.totalAmount = number(doc, "totalAmount");
        List<String> summary = new ArrayList<>();
        for (OrderItem item : orderItems(doc)) {
            summary.add(item.productName + " × " + item.quantity);
        }
        order.itemsSummary = TextUtils.join(", ", summary);
        return order;
    }

    public static List<OrderItem> orderItems(DocumentSnapshot doc) {
        List<OrderItem> items = new ArrayList<>();
        Object productIds = doc.get("productIds");
        Object data = doc.get("items");
        if (!(productIds instanceof List) || !(data instanceof Map)) {
            return items;
        }
        for (Object id : (List<?>) productIds) {
            Object value = ((Map<?, ?>) data).get(id);
            if (!(value instanceof Map)) {
                continue;
            }
            Map<?, ?> row = (Map<?, ?>) value;
            Object name = row.get("productName");
            Object price = row.get("price");
            Object qty = row.get("quantity");
            if (!(name instanceof String)
                    || !(price instanceof Number)
                    || !(qty instanceof Number)) {
                continue;
            }
            OrderItem item = new OrderItem();
            item.productName = (String) name;
            item.price = ((Number) price).longValue();
            item.quantity = ((Number) qty).intValue();
            items.add(item);
        }
        return items;
    }
}
