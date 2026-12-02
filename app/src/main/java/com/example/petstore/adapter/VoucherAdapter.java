package com.example.petstore.adapter;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.RecyclerView;

import com.example.petstore.R;
import com.example.petstore.commerce.Commerce;
import com.example.petstore.room.Voucher;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.radiobutton.MaterialRadioButton;

import java.util.Collections;
import java.util.List;

public final class VoucherAdapter extends RecyclerView.Adapter<VoucherAdapter.Row> {

    private final Runnable onSelection;
    private List<Voucher> vouchers = Collections.emptyList();
    private String selectedCode;

    public VoucherAdapter(String selectedCode, Runnable onSelection) {
        this.selectedCode = selectedCode;
        this.onSelection = onSelection;
    }

    public void updateList(List<Voucher> items) {
        vouchers = items;
        if (getSelectedVoucher() == null) {
            selectedCode = "";
        }
        notifyDataSetChanged();
        onSelection.run();
    }

    public String selectedCode() {
        return selectedCode;
    }

    public Voucher getSelectedVoucher() {
        for (Voucher item : vouchers) {
            if (item.available && item.code.equals(selectedCode)) {
                return item;
            }
        }
        return null;
    }

    @NonNull
    @Override
    public Row onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        return new Row(
                LayoutInflater.from(parent.getContext())
                        .inflate(R.layout.item_voucher, parent, false));
    }

    @Override
    public void onBindViewHolder(@NonNull Row row, int position) {
        Voucher item = vouchers.get(position);
        boolean selected = item.available && item.code.equals(selectedCode);
        Context context = row.itemView.getContext();
        row.value.setText("Giảm " + Commerce.money(item.discountValue));
        row.code.setText(item.code);
        String terms =
                item.minSubtotal > 0
                        ? "Đơn từ " + Commerce.money(item.minSubtotal)
                        : "Mọi giá trị đơn";
        row.description.setText(
                item.description.isEmpty() ? terms : terms + "\n" + item.description);
        row.status.setVisibility(item.available ? View.GONE : View.VISIBLE);
        row.status.setText("Đã hết lượt hoặc ngừng áp dụng");
        row.radio.setChecked(selected);
        row.radio.setVisibility(item.available ? View.VISIBLE : View.INVISIBLE);
        row.card.setSelected(selected);
        row.card.setCardBackgroundColor(
                ContextCompat.getColor(
                        context, selected ? R.color.pet_surface_warm : R.color.pet_surface));
        row.card.setStrokeColor(
                ContextCompat.getColor(
                        context, selected ? R.color.pet_primary : R.color.pet_outline));
        row.card.setOnClickListener(item.available ? view -> select(row) : null);
        row.card.setClickable(item.available);
        row.card.setFocusable(item.available);
    }

    private void select(Row row) {
        int position = row.getBindingAdapterPosition();
        if (position == RecyclerView.NO_POSITION) {
            return;
        }
        Voucher item = vouchers.get(position);
        if (!item.available || item.code.equals(selectedCode)) {
            return;
        }
        Voucher previous = getSelectedVoucher();
        selectedCode = item.code;
        if (previous != null) {
            notifyItemChanged(vouchers.indexOf(previous));
        }
        notifyItemChanged(position);
        onSelection.run();
    }

    @Override
    public int getItemCount() {
        return vouchers.size();
    }

    static final class Row extends RecyclerView.ViewHolder {

        final MaterialCardView card;
        final TextView value, code, description, status;
        final MaterialRadioButton radio;

        Row(View view) {
            super(view);
            card = (MaterialCardView) view;
            value = view.findViewById(R.id.tvVoucherValue);
            code = view.findViewById(R.id.tvVoucherCode);
            description = view.findViewById(R.id.tvVoucherDesc);
            status = view.findViewById(R.id.tvVoucherStatus);
            radio = view.findViewById(R.id.voucherSelected);
        }
    }
}
