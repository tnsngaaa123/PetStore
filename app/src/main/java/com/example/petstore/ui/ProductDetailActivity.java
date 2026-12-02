package com.example.petstore.ui;

import android.os.Bundle;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.bumptech.glide.Glide;
import com.example.petstore.HomeActivity;
import com.example.petstore.R;
import com.example.petstore.commerce.Commerce;
import com.example.petstore.commerce.StarterCatalog;
import com.example.petstore.room.Product;
import com.example.petstore.utils.StatusBadge;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.firestore.DocumentReference;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FirebaseFirestoreException;
import com.google.firebase.firestore.ListenerRegistration;
import com.google.firebase.firestore.MetadataChanges;

import java.util.Collections;

public class ProductDetailActivity extends AppCompatActivity
        implements CartDialogFragment.CheckoutHost {

    private TextView name, price, stock, description;
    private ImageView image;
    private EditText quantity;
    private Button minus, plus, add, buy;
    private String productId;
    private Product product;
    private Product sample;
    private ListenerRegistration listener;
    private boolean saving;
    private boolean published;
    private boolean catalogRequested;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_product_detail);
        productId = getIntent().getStringExtra("product_firestore_id");
        name = findViewById(R.id.tvDetailName);
        price = findViewById(R.id.tvDetailPrice);
        stock = findViewById(R.id.tvDetailStock);
        description = findViewById(R.id.tvDetailDescription);
        image = findViewById(R.id.imgDetailProduct);
        quantity = findViewById(R.id.edtQuantity);
        minus = findViewById(R.id.btnMinus);
        plus = findViewById(R.id.btnPlus);
        add = findViewById(R.id.btnAddToCart);
        buy = findViewById(R.id.btnBuyNow);
        findViewById(R.id.btnBackProduct).setOnClickListener(v -> finish());
        findViewById(R.id.btnHeaderCart)
                .setOnClickListener(
                        v -> {
                            FirebaseUser user = FirebaseAuth.getInstance().getCurrentUser();
                            if (user != null) {
                                CartDialogFragment.showForAccount(
                                        getSupportFragmentManager(), user.getUid());
                            }
                        });
        minus.setOnClickListener(v -> changeQuantity(-1));
        plus.setOnClickListener(v -> changeQuantity(1));
        add.setOnClickListener(v -> addToCart(false));
        buy.setOnClickListener(v -> addToCart(true));
        name.setText("Đang tải sản phẩm…");
        price.setText("");
        stock.setText("");
        stock.setVisibility(android.view.View.GONE);
        description.setText("");
        sample = productId == null ? null : StarterCatalog.preview(getAssets(), productId);
        if (sample != null) {
            renderProduct(sample, false);
        }
        setActionsEnabled();
    }

    @Override
    protected void onStart() {
        super.onStart();
        if (productId == null || productId.isEmpty()) {
            name.setText("Không tìm thấy sản phẩm");
            return;
        }
        listener =
                Commerce.db()
                        .collection("Products")
                        .document(productId)
                        .addSnapshotListener(
                                MetadataChanges.INCLUDE,
                                (doc, failure) -> {
                                    if (failure != null) {
                                        if (product == null) {
                                            Toast.makeText(
                                                            this,
                                                            "Không tải được thông tin sản phẩm.",
                                                            Toast.LENGTH_SHORT)
                                                    .show();
                                        }
                                    } else if (doc != null && Commerce.active(doc)) {
                                        renderProduct(Commerce.product(doc), true);
                                    } else if (doc != null && !doc.exists() && sample != null) {
                                        renderProduct(sample, false);
                                        if (!catalogRequested && !doc.getMetadata().isFromCache()) {
                                            catalogRequested = true;
                                            StarterCatalog.ensurePresent(getAssets());
                                        }
                                    } else {
                                        product = null;
                                        published = false;
                                        name.setText("Sản phẩm hiện không còn bán");
                                        price.setText("");
                                        stock.setText("");
                                        stock.setVisibility(android.view.View.GONE);
                                        description.setText("");
                                        Glide.with(this).clear(image);
                                        image.setImageResource(R.drawable.ic_pet_photo_tile);
                                    }
                                    setActionsEnabled();
                                });
    }

    private void renderProduct(Product item, boolean onServer) {
        product = item;
        published = onServer;
        name.setText(item.name);
        price.setText(Commerce.money(item.price));
        stock.setVisibility(android.view.View.VISIBLE);
        if (!onServer) {
            StatusBadge.set(
                    stock, "Đang chờ đồng bộ", R.color.pet_info, R.color.pet_info_container);
        } else if (item.stock > 0) {
            StatusBadge.set(
                    stock,
                    "Còn " + item.stock + " sản phẩm",
                    R.color.pet_success,
                    R.color.pet_success_container);
        } else {
            StatusBadge.set(stock, "Hết hàng", R.color.pet_accent, R.color.pet_accent_container);
        }
        description.setText(
                item.description.isEmpty() ? "Chưa có mô tả cho sản phẩm này." : item.description);
        Glide.with(this)
                .load(item.imageUrl)
                .placeholder(R.drawable.ic_pet_photo_tile)
                .error(R.drawable.ic_pet_photo_tile)
                .centerCrop()
                .into(image);
    }

    @Override
    protected void onStop() {
        if (listener != null) {
            listener.remove();
        }
        listener = null;
        super.onStop();
    }

    private void setActionsEnabled() {
        boolean enabled =
                !saving && published && product != null && product.stock > 0 && product.price > 0;
        for (Button button : new Button[] {minus, plus, add, buy}) {
            button.setEnabled(enabled);
        }
        quantity.setEnabled(enabled);
    }

    private int enteredQuantity() {
        try {
            return Integer.parseInt(quantity.getText().toString().trim());
        } catch (NumberFormatException ex) {
            return 1;
        }
    }

    private void changeQuantity(int change) {
        if (product == null) {
            return;
        }
        int limit = Math.min(product.stock, Commerce.MAX_QUANTITY);
        int current = Math.min(limit, Math.max(1, enteredQuantity()));
        quantity.setText(String.valueOf(Math.min(limit, Math.max(1, current + change))));
    }

    @Override
    public void openCheckout() {
        startActivity(HomeActivity.checkoutIntent(this, null));
        finish();
    }

    private void addToCart(boolean goToCart) {
        FirebaseUser user = FirebaseAuth.getInstance().getCurrentUser();
        if (saving || !published || product == null || user == null) {
            return;
        }
        int amount = enteredQuantity();
        if (amount < 1 || amount > Math.min(product.stock, Commerce.MAX_QUANTITY)) {
            quantity.setError(
                    "Nhập số lượng từ 1 đến " + Math.min(product.stock, Commerce.MAX_QUANTITY));
            return;
        }
        saving = true;
        setActionsEnabled();
        DocumentReference productRef = Commerce.db().collection("Products").document(productId);
        DocumentReference cartRef = Commerce.cart(user.getUid()).document(productId);
        Commerce.db()
                .runTransaction(
                        tx -> {
                            DocumentSnapshot latest = tx.get(productRef);
                            DocumentSnapshot existing = tx.get(cartRef);
                            long newQuantity = Commerce.number(existing, "quantity") + amount;
                            if (!Commerce.active(latest)
                                    || Commerce.number(latest, "price") <= 0
                                    || newQuantity > Commerce.number(latest, "stock")
                                    || newQuantity > Commerce.MAX_QUANTITY) {
                                throw new FirebaseFirestoreException(
                                        "Số lượng trong giỏ vượt quá số hàng còn lại.",
                                        FirebaseFirestoreException.Code.FAILED_PRECONDITION);
                            }
                            tx.set(cartRef, Collections.singletonMap("quantity", newQuantity));
                            return null;
                        })
                .addOnCompleteListener(
                        task -> {
                            saving = false;
                            if (isFinishing() || isDestroyed()) {
                                return;
                            }
                            setActionsEnabled();
                            if (!task.isSuccessful()) {
                                Toast.makeText(
                                                this,
                                                Commerce.error(
                                                        task.getException(),
                                                        "Không thể thêm vào giỏ."),
                                                Toast.LENGTH_LONG)
                                        .show();
                            } else if (goToCart) {
                                startActivity(HomeActivity.checkoutIntent(this, productId));
                                finish();
                            } else {
                                Toast.makeText(this, "Đã thêm vào giỏ hàng", Toast.LENGTH_SHORT)
                                        .show();
                            }
                        });
    }
}
