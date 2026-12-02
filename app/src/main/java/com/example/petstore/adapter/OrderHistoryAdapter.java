package com.example.petstore.adapter;

import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.example.petstore.R;
import com.example.petstore.commerce.Commerce;
import com.example.petstore.commerce.OrderStatus;
import com.example.petstore.room.OrderHistory;
import com.example.petstore.utils.StatusBadge;

import java.util.List;

public class OrderHistoryAdapter extends RecyclerView.Adapter<OrderHistoryAdapter.OrderViewHolder> {

    private List<OrderHistory> orderList;
    private final OnOrderClickListener listener;
    private final boolean showRecipient;

    public interface OnOrderClickListener {

        void onOrderClick(OrderHistory order);
    }

    public OrderHistoryAdapter(List<OrderHistory> orderList, OnOrderClickListener listener) {
        this(orderList, listener, false);
    }

    public OrderHistoryAdapter(
            List<OrderHistory> orderList, OnOrderClickListener listener, boolean showRecipient) {
        this.orderList = orderList;
        this.listener = listener;
        this.showRecipient = showRecipient;
    }

    public void updateData(List<OrderHistory> orders) {
        orderList = orders;
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public OrderViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view =
                LayoutInflater.from(parent.getContext())
                        .inflate(R.layout.item_order_history, parent, false);
        return new OrderViewHolder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull OrderViewHolder holder, int position) {
        OrderHistory order = orderList.get(position);
        if (order == null) {
            return;
        }
        String id = order.firestoreId != null ? order.firestoreId : String.valueOf(order.id);
        holder.tvOrderId.setText("Đơn hàng #" + id.substring(0, Math.min(id.length(), 8)));
        holder.tvOrderDate.setText(order.orderDate != null ? order.orderDate : "");
        holder.recipient.setVisibility(
                showRecipient && !TextUtils.isEmpty(order.recipientName)
                        ? View.VISIBLE
                        : View.GONE);
        holder.recipient.setText(order.recipientName);
        holder.tvItemsSummary.setText(order.itemsSummary != null ? order.itemsSummary : "");
        holder.tvTotalAmount.setText(Commerce.money(order.totalAmount));
        if (Commerce.SHIPPING.equals(order.status)) {
            StatusBadge.set(
                    holder.tvOrderStatus,
                    "Đang giao",
                    R.color.pet_info,
                    R.color.pet_info_container);
        } else if (Commerce.DELIVERED.equals(order.status)) {
            StatusBadge.set(
                    holder.tvOrderStatus,
                    "Thành công",
                    R.color.pet_success,
                    R.color.pet_success_container);
        } else if (Commerce.PENDING.equals(order.status)) {
            StatusBadge.set(
                    holder.tvOrderStatus,
                    "Chờ duyệt",
                    R.color.pet_accent,
                    R.color.pet_accent_container);
        } else if (Commerce.CANCELLED.equals(order.status)) {
            StatusBadge.set(
                    holder.tvOrderStatus, "Đã hủy", R.color.pet_error, R.color.pet_error_container);
        } else {
            StatusBadge.set(
                    holder.tvOrderStatus,
                    OrderStatus.label(order.status),
                    R.color.pet_text_secondary,
                    R.color.pet_surface_warm);
        }
        holder.itemView.setOnClickListener(v -> listener.onOrderClick(order));
    }

    @Override
    public int getItemCount() {
        return orderList != null ? orderList.size() : 0;
    }

    static class OrderViewHolder extends RecyclerView.ViewHolder {

        TextView tvOrderId, tvOrderDate, tvItemsSummary, tvTotalAmount, tvOrderStatus, recipient;

        public OrderViewHolder(@NonNull View itemView) {
            super(itemView);
            tvOrderId = itemView.findViewById(R.id.tvOrderId);
            tvOrderDate = itemView.findViewById(R.id.tvOrderDate);
            recipient = itemView.findViewById(R.id.tvOrderRecipient);
            tvItemsSummary = itemView.findViewById(R.id.tvItemsSummary);
            tvTotalAmount = itemView.findViewById(R.id.tvTotalAmount);
            tvOrderStatus = itemView.findViewById(R.id.tvOrderStatus);
        }
    }
}
