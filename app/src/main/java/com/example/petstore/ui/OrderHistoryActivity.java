package com.example.petstore.ui;

import android.os.Bundle;
import android.view.View;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.example.petstore.R;
import com.example.petstore.adapter.OrderHistoryAdapter;
import com.example.petstore.commerce.Commerce;
import com.example.petstore.room.OrderHistory;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.ListenerRegistration;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

public class OrderHistoryActivity extends AppCompatActivity {

    private TextView message;
    private RecyclerView list;
    private ListenerRegistration listener;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_order_history);
        findViewById(R.id.btnBackOrderHistory).setOnClickListener(v -> finish());
        message = findViewById(R.id.tvEmptyOrders);
        message.setText("Đang tải lịch sử mua hàng…");
        message.setVisibility(View.VISIBLE);
        list = findViewById(R.id.rcvOrderHistory);
        list.setLayoutManager(new LinearLayoutManager(this));
    }

    @Override
    protected void onStart() {
        super.onStart();
        FirebaseUser user = FirebaseAuth.getInstance().getCurrentUser();
        if (user == null) {
            finish();
            return;
        }
        listener =
                Commerce.db()
                        .collection("Orders")
                        .whereEqualTo("ownerUid", user.getUid())
                        .addSnapshotListener(
                                (snapshot, failure) -> {
                                    if (failure != null) {
                                        message.setText("Không tải được lịch sử mua hàng.");
                                        message.setVisibility(View.VISIBLE);
                                        list.setVisibility(View.GONE);
                                        return;
                                    }
                                    if (snapshot == null) {
                                        return;
                                    }
                                    List<OrderHistory> orders = new ArrayList<>();
                                    for (DocumentSnapshot doc : snapshot) {
                                        orders.add(Commerce.order(doc));
                                    }
                                    orders.sort(
                                            Comparator.comparingLong(
                                                            (OrderHistory order) ->
                                                                    order.createdAtMillis)
                                                    .reversed());
                                    list.setAdapter(
                                            new OrderHistoryAdapter(
                                                    orders,
                                                    order ->
                                                            OrderDetailActivity.open(
                                                                    this,
                                                                    order.firestoreId,
                                                                    false)));
                                    list.setVisibility(orders.isEmpty() ? View.GONE : View.VISIBLE);
                                    message.setVisibility(
                                            orders.isEmpty() ? View.VISIBLE : View.GONE);
                                    message.setText("Bạn chưa có đơn hàng nào.");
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
}
