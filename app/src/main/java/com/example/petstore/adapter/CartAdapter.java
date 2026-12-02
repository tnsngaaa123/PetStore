package com.example.petstore.adapter;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;
import com.example.petstore.R;
import com.example.petstore.commerce.Commerce;
import com.example.petstore.room.CartItem;

import java.util.ArrayList;
import java.util.List;

public class CartAdapter extends RecyclerView.Adapter<CartAdapter.CartViewHolder> {

    public interface Actions {

        void select(CartItem item, boolean selected);

        void changeQuantity(CartItem item, int quantity);

        void open(CartItem item);

        default void remove(CartItem item) {}
    }

    private List<CartItem> items = new ArrayList<>();
    private final Actions actions;
    private boolean locked;
    private final boolean summary;

    public CartAdapter(Actions actions) {
        this(actions, false);
    }

    public CartAdapter(Actions actions, boolean summary) {
        this.actions = actions;
        this.summary = summary;
    }

    public void show(List<CartItem> items, boolean locked) {
        this.items = items;
        this.locked = locked;
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public CartViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        return new CartViewHolder(
                LayoutInflater.from(parent.getContext())
                        .inflate(
                                summary ? R.layout.item_cart_summary : R.layout.item_cart,
                                parent,
                                false));
    }

    @Override
    public void onBindViewHolder(@NonNull CartViewHolder holder, int position) {
        CartItem item = items.get(position);
        holder.checked.setOnCheckedChangeListener(null);
        holder.quantity.setOnFocusChangeListener(null);
        holder.checked.setChecked(item.isSelected);
        holder.checked.setEnabled(!locked);
        holder.checked.setContentDescription("Chọn " + item.productName);
        holder.checked.setOnCheckedChangeListener((v, selected) -> actions.select(item, selected));
        holder.name.setText(item.productName);
        holder.price.setText(item.stock > 0 ? Commerce.money(item.price) : "Không còn hàng");
        holder.quantity.setText(String.valueOf(item.quantity));
        boolean editable = !locked && item.stock > 0;
        holder.quantity.setEnabled(editable);
        if (summary) {
            holder.quantity.setFocusable(false);
            holder.quantity.setShowSoftInputOnFocus(false);
        }
        if (holder.remove != null) {
            holder.remove.setEnabled(!locked);
            holder.remove.setContentDescription("Xóa " + item.productName);
            holder.remove.setOnClickListener(v -> actions.remove(item));
        }
        holder.minus.setEnabled(editable && item.quantity > 1);
        holder.plus.setEnabled(
                editable && item.quantity < Math.min(item.stock, Commerce.MAX_QUANTITY));
        holder.minus.setOnClickListener(v -> actions.changeQuantity(item, item.quantity - 1));
        holder.plus.setOnClickListener(v -> actions.changeQuantity(item, item.quantity + 1));
        holder.quantity.setOnFocusChangeListener(
                (v, focused) -> {
                    if (!focused && editable) {
                        commitQuantity(holder.quantity, item);
                    }
                });
        holder.quantity.setOnEditorActionListener(
                (v, actionId, event) -> {
                    if (actionId != EditorInfo.IME_ACTION_DONE) {
                        return false;
                    }
                    holder.quantity.clearFocus();
                    return false;
                });
        holder.itemView.setOnClickListener(
                v -> {
                    if (!locked) {
                        actions.open(item);
                    }
                });
        Glide.with(holder.image)
                .load(item.imageUrl)
                .placeholder(R.drawable.ic_pet_photo_tile)
                .error(R.drawable.ic_pet_photo_tile)
                .centerCrop()
                .into(holder.image);
    }

    private void commitQuantity(EditText input, CartItem item) {
        int next;
        try {
            next = Integer.parseInt(input.getText().toString().trim());
        } catch (NumberFormatException ex) {
            next = item.quantity;
        }
        next = Math.max(1, Math.min(Math.min(item.stock, Commerce.MAX_QUANTITY), next));
        input.setText(String.valueOf(next));
        if (next != item.quantity) {
            actions.changeQuantity(item, next);
        }
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    static class CartViewHolder extends RecyclerView.ViewHolder {

        final CompoundButton checked;
        final ImageView image;
        final TextView name, price, minus, plus;
        final EditText quantity;
        final View remove;

        CartViewHolder(View view) {
            super(view);
            checked = view.findViewById(R.id.cbItemCart);
            image = view.findViewById(R.id.imgCartProduct);
            name = view.findViewById(R.id.tvCartName);
            price = view.findViewById(R.id.tvCartPrice);
            minus = view.findViewById(R.id.btnDecrease);
            plus = view.findViewById(R.id.btnIncrease);
            quantity = view.findViewById(R.id.edtCartQuantity);
            remove = view.findViewById(R.id.btnRemoveCartItem);
        }
    }
}
