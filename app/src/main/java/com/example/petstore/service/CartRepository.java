package com.example.petstore.service;

import com.example.petstore.commerce.Commerce;
import com.google.android.gms.tasks.Task;
import com.google.android.gms.tasks.Tasks;
import com.google.firebase.firestore.DocumentReference;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FirebaseFirestoreException;

public final class CartRepository {

    private CartRepository() {}

    public static Task<Void> changeQuantity(String uid, String id, int expected, int quantity) {
        if (!NotificationDelivery.sameAccount(uid)
                || quantity < 1
                || quantity > Commerce.MAX_QUANTITY) {
            return Tasks.forException(
                    changed("Không thể cập nhật giỏ hàng của phiên đăng nhập này."));
        }
        DocumentReference row = Commerce.cart(uid).document(id);
        DocumentReference product = Commerce.db().collection("Products").document(id);
        return Commerce.db()
                .runTransaction(
                        tx -> {
                            DocumentSnapshot existing = tx.get(row), latest = tx.get(product);
                            if (!NotificationDelivery.sameAccount(uid)
                                    || !existing.exists()
                                    || Commerce.number(existing, "quantity") != expected) {
                                throw changed("Số lượng đã thay đổi. Vui lòng thử lại.");
                            }
                            if (!Commerce.active(latest)
                                    || quantity > Commerce.number(latest, "stock")) {
                                throw changed("Số lượng vượt quá tồn kho mới nhất.");
                            }
                            tx.update(row, "quantity", quantity);
                            return null;
                        });
    }

    public static Task<Void> remove(String uid, String id) {
        if (!NotificationDelivery.sameAccount(uid)) {
            return Tasks.forException(changed("Phiên đăng nhập đã thay đổi."));
        }
        return Commerce.cart(uid).document(id).delete();
    }

    private static FirebaseFirestoreException changed(String message) {
        return new FirebaseFirestoreException(
                message, FirebaseFirestoreException.Code.FAILED_PRECONDITION);
    }
}
