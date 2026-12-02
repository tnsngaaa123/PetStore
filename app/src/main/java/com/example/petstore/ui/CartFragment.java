package com.example.petstore.ui;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.example.petstore.R;
import com.example.petstore.adapter.CartAdapter;
import com.example.petstore.commerce.Commerce;
import com.example.petstore.room.CartItem;
import com.example.petstore.room.Product;
import com.example.petstore.service.CartRepository;
import com.example.petstore.utils.UserProfileStore;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.firestore.DocumentReference;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FirebaseFirestoreException;
import com.google.firebase.firestore.ListenerRegistration;

import org.json.JSONArray;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public class CartFragment extends Fragment implements CartAdapter.Actions {

    private static final Set<String> CHECKOUTS = new HashSet<>();
    private final Map<String, Product> catalog = new HashMap<>();
    private final Map<String, CartItem> items = new LinkedHashMap<>();
    private final Map<String, Integer> quantities = new LinkedHashMap<>();
    private final Set<String> selected = new HashSet<>();
    private SharedPreferences prefs;
    private ListenerRegistration cartListener, catalogListener, voucherListener;
    private RecyclerView list;
    private CartAdapter adapter;
    private CheckBox selectAll;
    private Button delete, checkout;
    private View checkoutPanel, empty, voucherRow, userInfo;
    private TextView cartMessage,
            userNamePhone,
            userAddress,
            voucherText,
            subtotalView,
            shippingView,
            discountView,
            totalView;
    private String uid, initialSelection, voucherCode = "";
    private long voucherValue, voucherMinimum;
    private boolean cartLoaded, cartError, mutating, checkoutCompleted;
    private boolean selectAllInitially;

    private final SharedPreferences.OnSharedPreferenceChangeListener profileChanged =
            (p, key) -> {
                if (getView() != null) {
                    renderTotals();
                }
            };

    private final ActivityResultLauncher<Intent> vouchers =
            registerForActivityResult(
                    new ActivityResultContracts.StartActivityForResult(),
                    result -> {
                        if (result.getResultCode() != Activity.RESULT_OK
                                || result.getData() == null) {
                            return;
                        }
                        String code = result.getData().getStringExtra("voucher_code");
                        chooseVoucher(code == null ? "" : code);
                    });

    @Nullable
    @Override
    public View onCreateView(
            @NonNull LayoutInflater inflater,
            @Nullable ViewGroup container,
            @Nullable Bundle state) {
        return inflater.inflate(R.layout.fragment_cart, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle state) {
        super.onViewCreated(view, state);
        FirebaseUser user = FirebaseAuth.getInstance().getCurrentUser();
        uid = user == null ? null : user.getUid();
        if (uid != null) {
            prefs = UserProfileStore.preferences(requireContext(), uid);
        }
        Bundle args = getArguments();
        if (args != null) {
            initialSelection = args.getString("select_cart_product");
        }
        selectAllInitially =
                state == null && args != null && args.getBoolean("select_all_cart", false);
        if (state != null) {
            selectAllInitially = state.getBoolean("select_all_initially", false);
            ArrayList<String> saved = state.getStringArrayList("cart_selection");
            if (saved != null) {
                selected.addAll(saved);
            }
        }
        list = view.findViewById(R.id.rvCartItems);
        selectAll = view.findViewById(R.id.cbSelectAll);
        delete = view.findViewById(R.id.btnDeleteSelected);
        checkout = view.findViewById(R.id.btnCheckout);
        checkoutPanel = view.findViewById(R.id.layoutCheckoutPanel);
        voucherRow = view.findViewById(R.id.layoutUseVoucher);
        userInfo = view.findViewById(R.id.layoutUserInfo);
        empty = view.findViewById(R.id.tvEmptyCart);
        cartMessage = view.findViewById(R.id.tvEmptyCartMessage);
        userNamePhone = view.findViewById(R.id.tvUserNamePhone);
        userAddress = view.findViewById(R.id.tvUserAddress);
        voucherText = view.findViewById(R.id.tvVoucherText);
        subtotalView = view.findViewById(R.id.tvSubTotal);
        shippingView = view.findViewById(R.id.tvShipFee);
        discountView = view.findViewById(R.id.tvDiscount);
        totalView = view.findViewById(R.id.tvFinalTotal);
        adapter = new CartAdapter(this);
        list.setLayoutManager(new LinearLayoutManager(requireContext()));
        list.setAdapter(adapter);
        selectAll.setOnClickListener(
                v -> {
                    selected.clear();
                    if (selectAll.isChecked()) {
                        selected.addAll(items.keySet());
                    }
                    for (CartItem item : items.values()) {
                        item.isSelected = selected.contains(item.productFirestoreId);
                    }
                    showRows();
                });
        delete.setOnClickListener(v -> deleteSelected());
        checkout.setOnClickListener(v -> submit());
        userInfo.setOnClickListener(
                v -> startActivity(new Intent(requireContext(), EditProfileActivity.class)));
        voucherRow.setOnClickListener(
                v ->
                        vouchers.launch(
                                new Intent(requireContext(), VoucherActivity.class)
                                        .putExtra(VoucherActivity.CURRENT_VOUCHER, voucherCode)));
        showRows();
    }

    @Override
    public void onStart() {
        super.onStart();
        if (uid == null) {
            return;
        }
        prefs.registerOnSharedPreferenceChangeListener(profileChanged);
        chooseVoucher(prefs.getString("cart_voucher", ""));
        cartListener =
                Commerce.cart(uid)
                        .addSnapshotListener(
                                (snapshot, failure) -> {
                                    cartLoaded = true;
                                    cartError = failure != null;
                                    if (snapshot != null) {
                                        quantities.clear();
                                        for (DocumentSnapshot doc : snapshot) {
                                            long quantity = Commerce.number(doc, "quantity");
                                            if (quantity > 0 && quantity <= Commerce.MAX_QUANTITY) {
                                                quantities.put(doc.getId(), (int) quantity);
                                            }
                                        }
                                        selected.retainAll(quantities.keySet());
                                        if (selectAllInitially) {
                                            selected.addAll(quantities.keySet());
                                            if (!snapshot.getMetadata().isFromCache()) {
                                                selectAllInitially = false;
                                            }
                                        }
                                        if (initialSelection != null
                                                && quantities.containsKey(initialSelection)) {
                                            selected.add(initialSelection);
                                            initialSelection = null;
                                        }
                                    }
                                    buildRows();
                                });
        catalogListener =
                Commerce.db()
                        .collection("Products")
                        .addSnapshotListener(
                                (snapshot, failure) -> {
                                    if (snapshot == null) {
                                        return;
                                    }
                                    catalog.clear();
                                    for (DocumentSnapshot doc : snapshot) {
                                        Product product = Commerce.product(doc);
                                        if (!Commerce.active(doc)) {
                                            product.stock = 0;
                                        }
                                        catalog.put(doc.getId(), product);
                                    }
                                    buildRows();
                                });
    }

    @Override
    public void onResume() {
        super.onResume();
        if (adapter != null) {
            showRows();
        }
        if (checkoutCompleted) {
            showThankYou();
        }
    }

    @Override
    public void onStop() {
        if (cartListener != null) {
            cartListener.remove();
        }
        if (catalogListener != null) {
            catalogListener.remove();
        }
        if (voucherListener != null) {
            voucherListener.remove();
        }
        cartListener = catalogListener = voucherListener = null;
        if (prefs != null) {
            prefs.unregisterOnSharedPreferenceChangeListener(profileChanged);
        }
        super.onStop();
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle state) {
        state.putStringArrayList("cart_selection", new ArrayList<>(selected));
        state.putBoolean("select_all_initially", selectAllInitially);
        super.onSaveInstanceState(state);
    }

    private void buildRows() {
        if (getView() == null) {
            return;
        }
        items.clear();
        for (Map.Entry<String, Integer> entry : quantities.entrySet()) {
            String id = entry.getKey();
            Product product = catalog.get(id);
            CartItem item = new CartItem();
            item.productFirestoreId = id;
            item.productName = product == null ? "Sản phẩm không còn bán" : product.name;
            item.price = product == null ? 0 : product.price;
            item.imageUrl = product == null ? "" : product.imageUrl;
            item.stock = product == null ? 0 : product.stock;
            item.quantity = entry.getValue();
            item.isSelected = selected.contains(id);
            items.put(id, item);
        }
        showRows();
    }

    private boolean locked() {
        return mutating || CHECKOUTS.contains(uid);
    }

    private void showRows() {
        if (getView() == null) {
            return;
        }
        adapter.show(new ArrayList<>(items.values()), locked());
        empty.setVisibility(items.isEmpty() ? View.VISIBLE : View.GONE);
        list.setVisibility(items.isEmpty() ? View.GONE : View.VISIBLE);
        cartMessage.setText(
                cartError
                        ? "Không tải được giỏ hàng. Vui lòng thử lại."
                        : !cartLoaded ? "Đang tải giỏ hàng…" : "Giỏ hàng của bạn đang trống");
        renderTotals();
    }

    private void chooseVoucher(String code) {
        if (prefs == null) {
            return;
        }
        if (voucherListener != null) {
            voucherListener.remove();
        }
        voucherListener = null;
        voucherCode = code;
        voucherValue = 0;
        voucherMinimum = 0;
        prefs.edit().putString("cart_voucher", code).apply();
        renderTotals();
        if (code.isEmpty()) {
            return;
        }
        voucherListener =
                Commerce.db()
                        .collection("Vouchers")
                        .document(code)
                        .addSnapshotListener(
                                (doc, failure) -> {
                                    if (!code.equals(voucherCode)) {
                                        return;
                                    }
                                    voucherValue =
                                            doc != null && Commerce.voucherAvailable(doc)
                                                    ? Commerce.number(doc, "discountValue")
                                                    : 0;
                                    voucherMinimum =
                                            doc == null ? 0 : Commerce.number(doc, "minSubtotal");
                                    if (getView() != null) {
                                        renderTotals();
                                    }
                                });
    }

    private String profile(String key) {
        return prefs == null ? "" : prefs.getString(key, "").trim();
    }

    private long shipFee() {
        return prefs == null ? 0 : (long) prefs.getFloat("ship_fee", 0);
    }

    private long subtotal() {
        long value = 0;
        for (String id : selected) {
            CartItem item = items.get(id);
            if (item != null) {
                value += (long) item.price * item.quantity;
            }
        }
        return value;
    }

    private long discount(long subtotal) {
        return subtotal < voucherMinimum ? 0 : Math.min(subtotal + shipFee(), voucherValue);
    }

    private void renderTotals() {
        if (getView() == null || checkoutPanel == null) {
            return;
        }
        String name = profile("name");
        String phone = profile("phone");
        String address = profile("address");
        userNamePhone.setText(
                name.isEmpty() || phone.isEmpty()
                        ? "Cập nhật tên và số điện thoại"
                        : name + "  ·  " + phone);
        userAddress.setText(address.isEmpty() ? "Thêm địa chỉ giao hàng" : address);
        selectAll.setChecked(!items.isEmpty() && selected.size() == items.size());
        selectAll.setEnabled(!locked() && !items.isEmpty());
        checkoutPanel.setVisibility(selected.isEmpty() ? View.GONE : View.VISIBLE);
        delete.setVisibility(selected.isEmpty() ? View.GONE : View.VISIBLE);
        delete.setEnabled(!locked());
        checkout.setEnabled(!locked());
        voucherRow.setEnabled(!locked());
        long subtotal = subtotal();
        long discount = discount(subtotal);
        subtotalView.setText(Commerce.money(subtotal));
        shippingView.setText(Commerce.money(shipFee()));
        discountView.setText("−" + Commerce.money(discount));
        totalView.setText(Commerce.money(subtotal + shipFee() - discount));
        voucherText.setText(
                voucherCode.isEmpty()
                        ? "Sử dụng voucher"
                        : discount > 0
                                ? "Đã áp dụng: " + voucherCode
                                : "Voucher chưa áp dụng: " + voucherCode);
    }

    @Override
    public void select(CartItem item, boolean checked) {
        if (locked()) {
            return;
        }
        item.isSelected = checked;
        if (checked) {
            selected.add(item.productFirestoreId);
        } else {
            selected.remove(item.productFirestoreId);
        }
        renderTotals();
    }

    @Override
    public void changeQuantity(CartItem item, int quantity) {
        if (locked() || uid == null || quantity < 1 || quantity > item.stock) {
            return;
        }
        mutating = true;
        showRows();
        String id = item.productFirestoreId;
        CartRepository.changeQuantity(uid, id, item.quantity, quantity)
                .addOnCompleteListener(
                        task -> {
                            mutating = false;
                            if (getView() == null) {
                                return;
                            }
                            if (!task.isSuccessful()) {
                                message(
                                        Commerce.error(
                                                task.getException(),
                                                "Không cập nhật được số lượng."));
                            }
                            showRows();
                        });
    }

    @Override
    public void open(CartItem item) {
        Intent intent = new Intent(requireContext(), ProductDetailActivity.class);
        intent.putExtra("product_firestore_id", item.productFirestoreId);
        startActivity(intent);
    }

    private void deleteSelected() {
        if (locked() || selected.isEmpty() || uid == null) {
            return;
        }
        if (selected.size() > 500) {
            message("Chọn tối đa 500 sản phẩm mỗi lần xoá.");
            return;
        }
        mutating = true;
        showRows();
        List<String> ids = new ArrayList<>(selected);
        String owner = uid;
        Commerce.db()
                .runTransaction(
                        tx -> {
                            for (String id : ids) {
                                tx.delete(Commerce.cart(owner).document(id));
                            }
                            return null;
                        })
                .addOnCompleteListener(
                        task -> {
                            mutating = false;
                            if (getView() == null) {
                                return;
                            }
                            if (!task.isSuccessful()) {
                                message("Không xoá được sản phẩm đã chọn.");
                            }
                            showRows();
                        });
    }

    private static FirebaseFirestoreException cartChanged(String detail) {
        return new FirebaseFirestoreException(
                detail, FirebaseFirestoreException.Code.FAILED_PRECONDITION);
    }

    private void submit() {
        if (locked() || uid == null || selected.isEmpty()) {
            return;
        }
        View focus = requireActivity().getCurrentFocus();
        if (focus instanceof android.widget.EditText) {
            focus.clearFocus();
            if (locked()) {
                return;
            }
        }
        String name = profile("name");
        String phone = profile("phone");
        String address = profile("address");
        long fee = shipFee();
        if (name.isEmpty() || phone.isEmpty() || address.isEmpty() || !Commerce.shipFeeValid(fee)) {
            message("Vui lòng cập nhật đầy đủ thông tin giao hàng.");
            startActivity(new Intent(requireContext(), EditProfileActivity.class));
            return;
        }
        if (selected.size() > Commerce.MAX_ORDER_LINES) {
            message("Mỗi đơn đặt tối đa " + Commerce.MAX_ORDER_LINES + " loại sản phẩm.");
            return;
        }
        long quotedDiscount = discount(subtotal());
        if (!voucherCode.isEmpty() && quotedDiscount == 0) {
            message("Hãy đổi hoặc bỏ voucher chưa đủ điều kiện.");
            return;
        }
        List<String> orderedIds = new ArrayList<>(selected);
        Collections.sort(orderedIds);
        List<CartItem> rows = new ArrayList<>();
        JSONArray identity =
                new JSONArray().put(name).put(phone).put(address).put(fee).put(voucherCode);
        for (String id : orderedIds) {
            CartItem item = items.get(id);
            if (item == null || item.quantity > item.stock || item.price <= 0) {
                message("Có sản phẩm đã hết hoặc không còn đủ hàng. Hãy kiểm tra lại.");
                return;
            }
            rows.add(item);
            identity.put(new JSONArray().put(id).put(item.quantity).put((long) item.price));
        }
        String signature = identity.toString();
        String request = prefs.getString("checkout_request", "");
        if (!signature.equals(prefs.getString("checkout_signature", "")) || request.isEmpty()) {
            request = UUID.randomUUID().toString();
            prefs.edit()
                    .putString("checkout_signature", signature)
                    .putString("checkout_request", request)
                    .commit();
        }
        CHECKOUTS.add(uid);
        showRows();
        String owner = uid;
        Commerce.checkout(
                        request,
                        owner,
                        rows,
                        name,
                        phone,
                        address,
                        fee,
                        voucherCode,
                        quotedDiscount)
                .addOnCompleteListener(
                        task -> {
                            CHECKOUTS.remove(owner);
                            // Chỉ bỏ mã thử lại sau khi máy chủ xác nhận đơn cũ đã hủy.
                            if (task.getException()
                                    instanceof Commerce.CancelledCheckoutException) {
                                prefs.edit()
                                        .remove("checkout_signature")
                                        .remove("checkout_request")
                                        .apply();
                            }
                            if (task.isSuccessful()) {
                                prefs.edit()
                                        .remove("checkout_signature")
                                        .remove("checkout_request")
                                        .remove("cart_voucher")
                                        .apply();
                                checkoutCompleted = true;
                            }
                            if (getView() == null || !isResumed()) {
                                return;
                            }
                            showRows();
                            if (!task.isSuccessful()) {
                                message(
                                        Commerce.error(
                                                task.getException(),
                                                "Không thể đặt hàng. Vui lòng thử lại."));
                                return;
                            }
                            showThankYou();
                        });
    }

    private void showThankYou() {
        checkoutCompleted = false;
        chooseVoucher("");
        startActivity(new Intent(requireContext(), ThankYouActivity.class));
    }

    private void message(String text) {
        if (getContext() != null) {
            Toast.makeText(getContext(), text, Toast.LENGTH_LONG).show();
        }
    }
}
