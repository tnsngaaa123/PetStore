package com.example.petstore.ui;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.example.petstore.R;
import com.example.petstore.adapter.OrderDetailAdapter;
import com.example.petstore.commerce.Commerce;
import com.example.petstore.commerce.OrderStatus;
import com.example.petstore.room.OrderHistory;
import com.example.petstore.service.PetNotifications;
import com.example.petstore.utils.DialogActions;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.firestore.DocumentReference;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FirebaseFirestoreException;
import com.google.firebase.firestore.ListenerRegistration;

public class OrderDetailActivity extends AppCompatActivity {

    private TextView message, title, status, date, recipient, subtotal, fee, discount, total;
    private View detail;
    private RecyclerView products;
    private Button advance, cancel;
    private String sessionUid;
    private boolean admin, saving;
    private String id, displayedStatus;
    private ListenerRegistration listener;

    public static void open(Context context, String id, boolean admin) {
        context.startActivity(
                new Intent(context, OrderDetailActivity.class)
                        .putExtra("order_firestore_id", id)
                        .putExtra("order_admin", admin));
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_order_detail);
        sessionUid = com.example.petstore.service.PetCareRepository.currentUid();
        id = getIntent().getStringExtra("order_firestore_id");
        admin = getIntent().getBooleanExtra("order_admin", false);
        findViewById(R.id.btnBackOrderDetail).setOnClickListener(v -> finish());
        message = findViewById(R.id.tvOrderDetailMessage);
        detail = findViewById(R.id.orderDetailContent);
        title = findViewById(R.id.tvDetailOrderId);
        status = findViewById(R.id.tvDetailStatus);
        date = findViewById(R.id.tvDetailOrderDate);
        recipient = findViewById(R.id.tvDetailRecipient);
        subtotal = findViewById(R.id.tvDetailSubTotal);
        fee = findViewById(R.id.tvDetailShipFee);
        discount = findViewById(R.id.tvDetailDiscount);
        total = findViewById(R.id.tvDetailTotalAmount);
        products = findViewById(R.id.rcvOrderDetailItems);
        products.setLayoutManager(new LinearLayoutManager(this));
        products.setNestedScrollingEnabled(false);
        advance = findViewById(R.id.btnAdvanceOrder);
        advance.setOnClickListener(v -> confirmStatus());
        cancel = findViewById(R.id.btnCancelOrder);
        cancel.setOnClickListener(v -> confirmCancellation());
    }

    @Override
    protected void onStart() {
        super.onStart();
        if (!sameAccount() || id == null || id.isEmpty() || id.contains("/")) {
            message.setText("Không tìm thấy đơn hàng.");
            return;
        }
        listener =
                Commerce.db()
                        .collection("Orders")
                        .document(id)
                        .addSnapshotListener(
                                (doc, failure) -> {
                                    if (failure != null || doc == null || !doc.exists()) {
                                        message.setText("Không tải được đơn hàng.");
                                        message.setVisibility(View.VISIBLE);
                                        detail.setVisibility(View.GONE);
                                        return;
                                    }
                                    if (sameAccount()) {
                                        showOrder(doc);
                                    }
                                });
    }

    @Override
    protected void onStop() {
        if (listener != null) {
            listener.remove();
        }
        listener = null;
        super.onStop();
    }

    private void showOrder(DocumentSnapshot doc) {
        OrderHistory order = Commerce.order(doc);
        displayedStatus = order.status;
        title.setText("Đơn #" + id.substring(0, Math.min(id.length(), 8)));
        status.setText(OrderStatus.label(order.status));
        date.setText("Ngày đặt: " + order.orderDate);
        recipient.setText(order.recipientName + "  ·  " + order.phone + "\n" + order.address);
        subtotal.setText(Commerce.money(order.subTotal));
        fee.setText(Commerce.money(order.shipFee));
        discount.setText("−" + Commerce.money(order.discountAmount));
        total.setText(Commerce.money(order.totalAmount));
        products.setAdapter(new OrderDetailAdapter(Commerce.orderItems(doc)));
        detail.setVisibility(View.VISIBLE);
        message.setVisibility(View.GONE);
        showStatusAction();
    }

    private void showStatusAction() {
        String next = Commerce.nextOrderStatus(displayedStatus);
        advance.setVisibility(admin && next != null ? View.VISIBLE : View.GONE);
        advance.setText(Commerce.SHIPPING.equals(next) ? "Bắt đầu giao hàng" : "Xác nhận đã giao");
        advance.setEnabled(!saving && sameAccount());
        cancel.setVisibility(
                admin && Commerce.PENDING.equals(displayedStatus) ? View.VISIBLE : View.GONE);
        cancel.setEnabled(!saving && sameAccount());
    }

    private void confirmStatus() {
        String current = displayedStatus;
        String next = Commerce.nextOrderStatus(current);
        if (!admin || saving || next == null) {
            return;
        }
        new MaterialAlertDialogBuilder(this)
                .setTitle("Cập nhật đơn hàng")
                .setMessage("Chuyển trạng thái sang “" + OrderStatus.label(next) + "”?")
                .setNegativeButton("Huỷ", null)
                .setPositiveButton("Xác nhận", (dialog, which) -> advanceStatus(current, next))
                .show();
    }

    private boolean sameAccount() {
        return sessionUid != null
                && sessionUid.equals(com.example.petstore.service.PetCareRepository.currentUid());
    }

    private void confirmCancellation() {
        if (!admin || saving || !sameAccount() || !Commerce.PENDING.equals(displayedStatus)) {
            return;
        }
        DialogActions.showDanger(
                new MaterialAlertDialogBuilder(this)
                        .setTitle("Hủy đơn hàng?")
                        .setMessage(
                                "Đơn sẽ chuyển sang Đã hủy. Tồn kho và lượt voucher sẽ được hoàn lại cùng lúc.")
                        .setNegativeButton("Quay lại", null)
                        .setPositiveButton(
                                "Hủy đơn",
                                (dialog, which) -> {
                                    if (saving || !sameAccount()) {
                                        return;
                                    }
                                    saving = true;
                                    showStatusAction();
                                    Commerce.cancelOrder(id)
                                            .addOnCompleteListener(
                                                    task -> {
                                                        saving = false;
                                                        if (isFinishing()
                                                                || isDestroyed()
                                                                || !sameAccount()) {
                                                            return;
                                                        }
                                                        showStatusAction();
                                                        Toast.makeText(
                                                                        this,
                                                                        task.isSuccessful()
                                                                                ? "Đã hủy đơn và hoàn tồn kho, voucher."
                                                                                : Commerce.error(
                                                                                        task
                                                                                                .getException(),
                                                                                        "Chưa thể hủy đơn hàng."),
                                                                        Toast.LENGTH_LONG)
                                                                .show();
                                                    });
                                }));
    }

    private void advanceStatus(String current, String next) {
        if (!sameAccount() || saving) {
            return;
        }
        saving = true;
        showStatusAction();
        DocumentReference ref = Commerce.db().collection("Orders").document(id);
        Commerce.db()
                .runTransaction(
                        tx -> {
                            DocumentSnapshot latest = tx.get(ref);
                            if (!sameAccount()
                                    || !current.equals(
                                            OrderStatus.normalize(
                                                    Commerce.field(latest, "status")))) {
                                throw new FirebaseFirestoreException(
                                        "Trạng thái đơn đã thay đổi.",
                                        FirebaseFirestoreException.Code.FAILED_PRECONDITION);
                            }
                            tx.update(ref, "status", next);
                            PetNotifications.writeForUser(
                                    tx,
                                    latest.getString("ownerUid"),
                                    Commerce.SHIPPING.equals(next)
                                            ? PetNotifications.ORDER_SHIPPING
                                            : PetNotifications.ORDER_DELIVERED,
                                    id,
                                    id,
                                    null);
                            return null;
                        })
                .addOnCompleteListener(
                        task -> {
                            saving = false;
                            if (isFinishing() || isDestroyed() || !sameAccount()) {
                                return;
                            }
                            showStatusAction();
                            String text =
                                    task.isSuccessful()
                                            ? "Đã cập nhật đơn hàng."
                                            : Commerce.error(
                                                    task.getException(),
                                                    "Không cập nhật được đơn hàng.");
                            Toast.makeText(this, text, Toast.LENGTH_LONG).show();
                        });
    }
}
