package com.example.petstore.admin;

import android.os.Bundle;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.example.petstore.R;
import com.example.petstore.adapter.OrderHistoryAdapter;
import com.example.petstore.commerce.Commerce;
import com.example.petstore.room.OrderHistory;
import com.example.petstore.ui.OrderDetailActivity;
import com.google.android.material.chip.ChipGroup;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.ListenerRegistration;
import com.google.firebase.firestore.MetadataChanges;
import com.google.firebase.firestore.Query;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class AdminOrderFragment extends Fragment {

    private RecyclerView list;
    private AdminListFeedback feedback;
    private OrderHistoryAdapter adapter;
    private ListenerRegistration listener;
    private List<OrderHistory> orders;
    private boolean cached;
    private boolean loadFailed;
    private int filter = R.id.admin_orders_all;

    public AdminOrderFragment() {
        super(R.layout.fragment_admin_orders);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle state) {
        super.onViewCreated(view, state);
        feedback = new AdminListFeedback(view);
        list = view.findViewById(R.id.rvAdminOrders);
        list.setLayoutManager(new LinearLayoutManager(requireContext()));
        adapter =
                new OrderHistoryAdapter(
                        Collections.emptyList(),
                        order ->
                                OrderDetailActivity.open(requireContext(), order.firestoreId, true),
                        true);
        list.setAdapter(adapter);
        if (state != null) {
            filter = state.getInt("order_filter", R.id.admin_orders_all);
        }
        ChipGroup filters = view.findViewById(R.id.adminOrderFilters);
        filters.check(filter);
        filters.setOnCheckedStateChangeListener(
                (group, checked) -> {
                    if (!checked.isEmpty()) {
                        filter = checked.get(0);
                    }
                    render();
                });
    }

    @Override
    public void onStart() {
        super.onStart();
        observeOrders();
    }

    private void observeOrders() {
        if (listener != null) {
            listener.remove();
        }
        loadFailed = false;
        render();
        listener =
                Commerce.db()
                        .collection("Orders")
                        .orderBy("createdAt", Query.Direction.DESCENDING)
                        .addSnapshotListener(
                                MetadataChanges.INCLUDE,
                                (snapshot, failure) -> {
                                    if (getView() == null) {
                                        return;
                                    }
                                    if (failure != null) {
                                        loadFailed = true;
                                    } else if (snapshot != null) {
                                        cached = snapshot.getMetadata().isFromCache();
                                        orders = new ArrayList<>();
                                        for (DocumentSnapshot doc : snapshot) {
                                            orders.add(Commerce.order(doc));
                                        }
                                    }
                                    render();
                                });
    }

    private void render() {
        if (getView() == null) {
            return;
        }
        if (loadFailed) {
            list.setVisibility(View.GONE);
            feedback.show(
                    R.drawable.ic_pet_order,
                    "Chưa tải được đơn hàng",
                    "Kiểm tra kết nối hoặc quyền quản trị.",
                    this::observeOrders);
            return;
        }
        if (orders == null) {
            list.setVisibility(View.GONE);
            feedback.loading("Đang tải đơn hàng…");
            return;
        }
        String status = selectedStatus();
        List<OrderHistory> matching = new ArrayList<>();
        for (OrderHistory order : orders) {
            if (status == null || status.equals(order.status)) {
                matching.add(order);
            }
        }
        adapter.updateData(matching);
        list.setVisibility(matching.isEmpty() ? View.GONE : View.VISIBLE);
        if (!matching.isEmpty()) {
            feedback.hide();
        } else if (cached && orders.isEmpty()) {
            feedback.show(
                    R.drawable.ic_pet_order,
                    "Đang chờ dữ liệu đơn hàng",
                    "Kết nối mạng để kiểm tra đơn mới nhất.",
                    this::observeOrders);
        } else {
            feedback.show(
                    R.drawable.ic_pet_order,
                    status == null ? "Chưa có đơn hàng" : "Chưa có đơn ở trạng thái này",
                    status == null
                            ? "Đơn khách đặt sẽ xuất hiện tại đây."
                            : "Chọn bộ lọc khác để xem các đơn còn lại.",
                    null);
        }
    }

    @Nullable
    private String selectedStatus() {
        if (filter == R.id.admin_orders_pending) {
            return Commerce.PENDING;
        }
        if (filter == R.id.admin_orders_shipping) {
            return Commerce.SHIPPING;
        }
        if (filter == R.id.admin_orders_delivered) {
            return Commerce.DELIVERED;
        }
        if (filter == R.id.admin_orders_cancelled) {
            return Commerce.CANCELLED;
        }
        return null;
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle state) {
        super.onSaveInstanceState(state);
        state.putInt("order_filter", filter);
    }

    @Override
    public void onStop() {
        if (listener != null) {
            listener.remove();
        }
        listener = null;
        super.onStop();
    }
}
