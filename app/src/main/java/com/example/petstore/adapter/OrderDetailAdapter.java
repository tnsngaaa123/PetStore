package com.example.petstore.adapter;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.example.petstore.R;
import com.example.petstore.commerce.Commerce;
import com.example.petstore.room.OrderItem;

import java.util.List;

public class OrderDetailAdapter extends RecyclerView.Adapter<OrderDetailAdapter.DetailViewHolder> {

    private final List<OrderItem> itemList;

    public OrderDetailAdapter(List<OrderItem> itemList) {
        this.itemList = itemList;
    }

    @NonNull
    @Override
    public DetailViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view =
                LayoutInflater.from(parent.getContext())
                        .inflate(R.layout.item_order_detail_product, parent, false);
        return new DetailViewHolder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull DetailViewHolder holder, int position) {
        OrderItem item = itemList.get(position);
        if (item == null) {
            return;
        }
        holder.tvName.setText(item.productName != null ? item.productName : "");
        holder.tvPriceQty.setText(Commerce.money(item.price) + " × " + item.quantity);
        holder.tvSubTotal.setText(Commerce.money(item.price * item.quantity));
        holder.imgProduct.setVisibility(View.GONE);
    }

    @Override
    public int getItemCount() {
        return itemList != null ? itemList.size() : 0;
    }

    static class DetailViewHolder extends RecyclerView.ViewHolder {

        ImageView imgProduct;

        TextView tvName, tvPriceQty, tvSubTotal;

        public DetailViewHolder(@NonNull View itemView) {
            super(itemView);
            imgProduct = itemView.findViewById(R.id.imgOrderDetailProduct);
            tvName = itemView.findViewById(R.id.tvOrderDetailProductName);
            tvPriceQty = itemView.findViewById(R.id.tvOrderDetailPriceQty);
            tvSubTotal = itemView.findViewById(R.id.tvOrderDetailItemSubTotal);
        }
    }
}
