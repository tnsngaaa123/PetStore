package com.example.petstore.ui;

import android.app.Dialog;
import android.content.Intent;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.fragment.app.DialogFragment;
import androidx.fragment.app.FragmentManager;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.example.petstore.R;
import com.example.petstore.adapter.CartAdapter;
import com.example.petstore.commerce.Commerce;
import com.example.petstore.room.CartItem;
import com.example.petstore.room.Product;
import com.example.petstore.service.CartRepository;
import com.example.petstore.service.NotificationDelivery;
import com.google.android.gms.tasks.Task;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.ListenerRegistration;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

public class CartDialogFragment extends DialogFragment implements CartAdapter.Actions {

    public static final String TAG = "cart_summary";
    private final Map<String, Product> products = new HashMap<>();
    private final Map<String, Integer> quantities = new LinkedHashMap<>();
    private final ArrayList<CartItem> items = new ArrayList<>();
    private ListenerRegistration cartListener, productsListener;
    private View content, checkout;
    private TextView status, total;
    private CartAdapter adapter;
    private String uid;
    private boolean observing, loaded, failed, busy, productsLoaded, productsFailed;

    public interface CheckoutHost {

        void openCheckout();
    }

    public static void showForAccount(FragmentManager manager, String uid) {
        if (!NotificationDelivery.sameAccount(uid)
                || manager.isStateSaved()
                || manager.findFragmentByTag(TAG) != null) {
            return;
        }
        CartDialogFragment dialog = new CartDialogFragment();
        Bundle args = new Bundle();
        args.putString("cart_uid", uid);
        dialog.setArguments(args);
        dialog.showNow(manager, TAG);
    }

    @NonNull
    @Override
    public Dialog onCreateDialog(Bundle state) {
        uid = requireArguments().getString("cart_uid");
        content = LayoutInflater.from(requireContext()).inflate(R.layout.dialog_cart_summary, null);
        status = content.findViewById(R.id.tvQuickCartStatus);
        total = content.findViewById(R.id.tvQuickCartTotal);
        checkout = content.findViewById(R.id.btnQuickCartCheckout);
        RecyclerView list = content.findViewById(R.id.rvQuickCart);
        adapter = new CartAdapter(this, true);
        list.setLayoutManager(new LinearLayoutManager(requireContext()));
        list.setAdapter(adapter);
        content.findViewById(R.id.btnCloseQuickCart).setOnClickListener(v -> dismiss());
        checkout.setOnClickListener(
                v -> {
                    if (busy || items.isEmpty() || !NotificationDelivery.sameAccount(uid)) {
                        return;
                    }
                    ((CheckoutHost) requireActivity()).openCheckout();
                    dismiss();
                });
        int inset = Math.round(16 * getResources().getDisplayMetrics().density);
        return new MaterialAlertDialogBuilder(requireContext())
                .setView(content)
                .setBackgroundInsetStart(inset)
                .setBackgroundInsetEnd(inset)
                .create();
    }

    @Override
    public void onStart() {
        super.onStart();
        if (!NotificationDelivery.sameAccount(uid)) {
            dismiss();
            return;
        }
        observing = true;
        Window window = requireDialog().getWindow();
        if (window != null) {
            window.setLayout(
                    Math.min(
                            getResources().getDisplayMetrics().widthPixels,
                            Math.round(600 * getResources().getDisplayMetrics().density)),
                    WindowManager.LayoutParams.WRAP_CONTENT);
        }
        content.getLayoutParams().height =
                Math.min(
                        Math.round(560 * getResources().getDisplayMetrics().density),
                        Math.round(getResources().getDisplayMetrics().heightPixels * .72f));
        content.requestLayout();
        render();
        cartListener =
                Commerce.cart(uid)
                        .addSnapshotListener(
                                (snapshot, error) -> {
                                    if (!active()) {
                                        return;
                                    }
                                    loaded = snapshot != null;
                                    failed = error != null;
                                    if (snapshot != null) {
                                        quantities.clear();
                                        for (DocumentSnapshot row : snapshot) {
                                            long count = Commerce.number(row, "quantity");
                                            if (count > 0 && count <= Commerce.MAX_QUANTITY) {
                                                quantities.put(row.getId(), (int) count);
                                            }
                                        }
                                    }
                                    render();
                                });
        productsListener =
                Commerce.db()
                        .collection("Products")
                        .addSnapshotListener(
                                (snapshot, error) -> {
                                    if (!active()) {
                                        return;
                                    }
                                    productsFailed = error != null;
                                    if (snapshot != null) {
                                        productsLoaded = true;
                                        products.clear();
                                        for (DocumentSnapshot row : snapshot) {
                                            Product product = Commerce.product(row);
                                            if (!Commerce.active(row)) {
                                                product.stock = 0;
                                            }
                                            products.put(row.getId(), product);
                                        }
                                    }
                                    render();
                                });
    }

    private boolean active() {
        return observing && isAdded() && content != null && NotificationDelivery.sameAccount(uid);
    }

    private void render() {
        if (content == null) {
            return;
        }
        items.clear();
        double subtotal = 0;
        for (Map.Entry<String, Integer> row : quantities.entrySet()) {
            Product product = products.get(row.getKey());
            CartItem item = new CartItem();
            item.productFirestoreId = row.getKey();
            item.productName =
                    product == null
                            ? productsLoaded ? "Sản phẩm không còn bán" : "Đang tải sản phẩm…"
                            : product.name;
            item.imageUrl = product == null ? "" : product.imageUrl;
            item.price = product == null ? 0 : product.price;
            item.stock = product == null ? 0 : product.stock;
            item.quantity = row.getValue();
            items.add(item);
            subtotal += item.price * item.quantity;
        }
        adapter.show(new ArrayList<>(items), busy);
        status.setText(
                failed || productsFailed
                        ? "Chưa tải được giỏ hàng. Vui lòng mở lại để thử."
                        : !loaded
                                ? "Đang tải giỏ hàng…"
                                : items.isEmpty() ? "Giỏ hàng đang trống" : "");
        status.setVisibility(
                failed || productsFailed || !loaded || items.isEmpty() ? View.VISIBLE : View.GONE);
        total.setText("Tạm tính · " + Commerce.money(subtotal));
        checkout.setEnabled(
                loaded
                        && productsLoaded
                        && !failed
                        && !productsFailed
                        && !busy
                        && !items.isEmpty());
    }

    private void mutate(Task<Void> request) {
        busy = true;
        render();
        request.addOnCompleteListener(
                result -> {
                    busy = false;
                    if (!active()) {
                        return;
                    }
                    if (!result.isSuccessful()) {
                        Toast.makeText(
                                        requireContext(),
                                        Commerce.error(
                                                result.getException(),
                                                "Chưa cập nhật được giỏ hàng."),
                                        Toast.LENGTH_LONG)
                                .show();
                    }
                    render();
                });
    }

    @Override
    public void select(CartItem item, boolean selected) {}

    @Override
    public void changeQuantity(CartItem item, int quantity) {
        if (active() && !busy) {
            mutate(
                    CartRepository.changeQuantity(
                            uid, item.productFirestoreId, item.quantity, quantity));
        }
    }

    @Override
    public void remove(CartItem item) {
        if (active() && !busy) {
            mutate(CartRepository.remove(uid, item.productFirestoreId));
        }
    }

    @Override
    public void open(CartItem item) {
        if (!active() || busy) {
            return;
        }
        if (!(requireActivity() instanceof ProductDetailActivity)
                || !item.productFirestoreId.equals(
                        requireActivity().getIntent().getStringExtra("product_firestore_id"))) {
            startActivity(
                    new Intent(requireContext(), ProductDetailActivity.class)
                            .putExtra("product_firestore_id", item.productFirestoreId));
        }
        dismiss();
    }

    @Override
    public void onStop() {
        observing = false;
        if (cartListener != null) {
            cartListener.remove();
        }
        if (productsListener != null) {
            productsListener.remove();
        }
        cartListener = productsListener = null;
        super.onStop();
    }

    @Override
    public void onDestroyView() {
        content = null;
        super.onDestroyView();
    }
}
