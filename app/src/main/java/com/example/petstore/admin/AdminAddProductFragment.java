package com.example.petstore.admin;

import android.net.Uri;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;
import com.example.petstore.R;
import com.example.petstore.commerce.Commerce;
import com.example.petstore.room.Product;
import com.example.petstore.utils.PetImageCodec;
import com.example.petstore.utils.StatusBadge;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.textfield.MaterialAutoCompleteTextView;
import com.google.firebase.firestore.DocumentReference;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FirebaseFirestoreException;
import com.google.firebase.firestore.ListenerRegistration;
import com.google.firebase.firestore.MetadataChanges;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class AdminAddProductFragment extends Fragment {

    private static final int MAX_STOCK = 1_000_000;
    private ListenerRegistration listener;
    private RecyclerView products;
    private ProductRows rows;
    private AdminListFeedback feedback;
    private EditText search;
    private List<DocumentSnapshot> catalog;
    private boolean cached;
    private boolean loadFailed;
    private int filter = R.id.admin_products_all;
    private Editor activeEditor;
    private final ExecutorService imageExecutor = Executors.newSingleThreadExecutor();

    private final ActivityResultLauncher<String> imagePicker =
            registerForActivityResult(
                    new ActivityResultContracts.GetContent(),
                    uri -> {
                        if (uri != null && activeEditor != null) {
                            activeEditor.preview(uri);
                        }
                    });

    @Nullable
    @Override
    public View onCreateView(
            @NonNull LayoutInflater inflater,
            @Nullable ViewGroup container,
            @Nullable Bundle state) {
        return inflater.inflate(R.layout.fragment_admin_add_product, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle state) {
        super.onViewCreated(view, state);
        products = view.findViewById(R.id.rvAdminProducts);
        products.setLayoutManager(new LinearLayoutManager(requireContext()));
        rows = new ProductRows();
        products.setAdapter(rows);
        feedback = new AdminListFeedback(view);
        search = view.findViewById(R.id.edtAdminProductSearch);
        if (state != null) {
            filter = state.getInt("product_filter", R.id.admin_products_all);
        }
        ChipGroup filters = view.findViewById(R.id.adminProductFilters);
        filters.check(filter);
        filters.setOnCheckedStateChangeListener(
                (group, checked) -> {
                    if (!checked.isEmpty()) {
                        filter = checked.get(0);
                    }
                    render();
                });
        search.addTextChangedListener(
                new TextWatcher() {

                    @Override
                    public void beforeTextChanged(
                            CharSequence s, int start, int count, int after) {}

                    @Override
                    public void onTextChanged(CharSequence s, int start, int before, int count) {
                        render();
                    }

                    @Override
                    public void afterTextChanged(Editable s) {}
                });
        view.findViewById(R.id.btnNewProduct).setOnClickListener(v -> showEditor(null));
    }

    @Override
    public void onStart() {
        super.onStart();
        observeProducts();
    }

    private void observeProducts() {
        if (listener != null) {
            listener.remove();
        }
        loadFailed = false;
        render();
        listener =
                Commerce.db()
                        .collection("Products")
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
                                        catalog = new ArrayList<>(snapshot.getDocuments());
                                        catalog.sort(
                                                Comparator.comparing(
                                                        doc -> Commerce.field(doc, "name")));
                                    }
                                    render();
                                });
    }

    private void render() {
        if (getView() == null) {
            return;
        }
        if (loadFailed) {
            products.setVisibility(View.GONE);
            feedback.show(
                    R.drawable.ic_pet_store,
                    "Chưa tải được danh mục",
                    "Kiểm tra kết nối hoặc quyền quản trị.",
                    this::observeProducts);
            return;
        }
        if (catalog == null) {
            products.setVisibility(View.GONE);
            feedback.loading("Đang tải sản phẩm…");
            return;
        }
        String query = Commerce.searchKey(search.getText().toString().trim());
        List<DocumentSnapshot> matching = new ArrayList<>();
        for (DocumentSnapshot item : catalog) {
            if (matchesFilter(item)
                    && Commerce.searchKey(Commerce.field(item, "name")).contains(query)) {
                matching.add(item);
            }
        }
        if (matching.isEmpty()) {
            products.setVisibility(View.GONE);
            if (catalog.isEmpty() && cached) {
                feedback.show(
                        R.drawable.ic_pet_store,
                        "Đang chờ dữ liệu từ cửa hàng",
                        "Kết nối mạng để tải danh mục mới nhất.",
                        this::observeProducts);
            } else if (catalog.isEmpty()) {
                feedback.show(
                        R.drawable.ic_pet_store,
                        "Chưa có sản phẩm",
                        "Thêm ảnh, giá và tồn kho để đăng sản phẩm đầu tiên.",
                        null);
            } else {
                feedback.show(
                        R.drawable.ic_pet_search,
                        "Không có sản phẩm phù hợp",
                        "Thử từ khóa khác hoặc đổi bộ lọc.",
                        null);
            }
            return;
        }
        rows.updateData(matching);
        products.setVisibility(View.VISIBLE);
        feedback.hide();
    }

    private boolean matchesFilter(DocumentSnapshot item) {
        boolean active = Commerce.active(item);
        long stock = Commerce.number(item, "stock");
        if (filter == R.id.admin_products_live) {
            return active && stock > 0;
        }
        if (filter == R.id.admin_products_sold_out) {
            return active && stock == 0;
        }
        if (filter == R.id.admin_products_hidden) {
            return !active;
        }
        return true;
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle state) {
        super.onSaveInstanceState(state);
        state.putInt("product_filter", filter);
    }

    @Override
    public void onStop() {
        if (listener != null) {
            listener.remove();
        }
        listener = null;
        super.onStop();
    }

    @Override
    public void onDestroyView() {
        if (activeEditor != null) {
            activeEditor.dialog.dismiss();
        }
        activeEditor = null;
        super.onDestroyView();
    }

    @Override
    public void onDestroy() {
        imageExecutor.shutdownNow();
        super.onDestroy();
    }

    private void showEditor(@Nullable DocumentSnapshot document) {
        Editor editor = new Editor(document);
        activeEditor = editor;
        editor.dialog.show();
        editor.dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> editor.save());
    }

    private void toast(String text) {
        if (isAdded()) {
            Toast.makeText(requireContext(), text, Toast.LENGTH_LONG).show();
        }
    }

    private final class Editor {

        final AlertDialog dialog;
        final EditText name, description, price, stock;
        final MaterialAutoCompleteTextView category;
        final ImageView photo;
        final CompoundButton visibleInStore;
        final View choosePhoto;
        final DocumentSnapshot original;
        final String oldImage;

        Uri photoUri;

        Editor(DocumentSnapshot original) {
            this.original = original;
            View form = getLayoutInflater().inflate(R.layout.dialog_admin_product, null);
            name = form.findViewById(R.id.edtProductName);
            description = form.findViewById(R.id.edtProductDescription);
            price = form.findViewById(R.id.edtProductPrice);
            stock = form.findViewById(R.id.edtProductStock);
            category = form.findViewById(R.id.spinCategory);
            visibleInStore = form.findViewById(R.id.switchProductActive);
            visibleInStore.setChecked(original == null || Commerce.active(original));
            photo = form.findViewById(R.id.imgAddProduct);
            choosePhoto = form.findViewById(R.id.btnChooseProductImage);
            category.setAdapter(
                    new ArrayAdapter<>(
                            requireContext(), R.layout.item_pet_dropdown, Commerce.CATEGORIES));
            category.setText(Commerce.CATEGORIES[0], false);
            choosePhoto.setOnClickListener(v -> imagePicker.launch("image/*"));
            if (original == null) {
                oldImage = "";
            } else {
                Product item = Commerce.product(original);
                name.setText(item.name);
                description.setText(item.description);
                Object storedPrice = original.get("price");
                if (storedPrice instanceof Number
                        && ((Number) storedPrice).doubleValue() == item.price) {
                    price.setText(String.valueOf((long) item.price));
                }
                stock.setText(String.valueOf(item.stock));
                int index = Arrays.asList(Commerce.CATEGORIES).indexOf(item.category);
                category.setText(
                        Commerce.CATEGORIES[index < 0 ? Commerce.CATEGORIES.length - 1 : index],
                        false);
                oldImage = item.imageUrl;
                showImage(oldImage);
            }
            dialog =
                    new MaterialAlertDialogBuilder(requireContext())
                            .setTitle(original == null ? "Thêm sản phẩm" : "Chỉnh sửa sản phẩm")
                            .setView(form)
                            .setNegativeButton("Huỷ", null)
                            .setPositiveButton("Lưu", null)
                            .create();
            dialog.setOnDismissListener(
                    d -> {
                        if (activeEditor == this) {
                            activeEditor = null;
                        }
                    });
        }

        void preview(Uri image) {
            photoUri = image;
            showImage(image);
        }

        private void showImage(Object image) {
            if (image == null || "".equals(image)) {
                return;
            }
            photo.setImageTintList(null);
            photo.setScaleType(ImageView.ScaleType.CENTER_CROP);
            Glide.with(photo)
                    .load(image)
                    .placeholder(R.drawable.ic_pet_photo_tile)
                    .error(R.drawable.ic_pet_photo_tile)
                    .centerCrop()
                    .into(photo);
        }

        void save() {
            String title = name.getText().toString().trim();
            String details = description.getText().toString().trim();
            long amount = parse(price);
            long units = parse(stock);
            if (title.isEmpty() || title.length() > 100) {
                name.setError("Nhập tên sản phẩm từ 1 đến 100 ký tự.");
                return;
            }
            if (details.length() > 1200) {
                description.setError("Mô tả tối đa 1.200 ký tự.");
                return;
            }
            if (amount <= 0 || amount > Commerce.MAX_PRICE) {
                price.setError("Nhập giá từ 1 đến " + Commerce.money(Commerce.MAX_PRICE) + ".");
                return;
            }
            if (units < 0 || units > MAX_STOCK) {
                stock.setError("Nhập tồn kho từ 0 đến 1.000.000.");
                return;
            }
            if (original == null && photoUri == null) {
                toast("Vui lòng chọn ảnh sản phẩm.");
                return;
            }
            Map<String, Object> fields = new HashMap<>();
            fields.put("name", title);
            fields.put("description", details);
            fields.put("price", amount);
            fields.put("category", category.getText().toString());
            boolean visible = visibleInStore.isChecked();
            if (original == null || visible != Commerce.active(original)) {
                fields.put("active", visible);
            }
            setBusy(true);
            if (photoUri == null) {
                fields.put("imageUrl", oldImage);
                write(fields, units);
                return;
            }
            android.content.Context context = requireContext().getApplicationContext();
            android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());
            Uri image = photoUri;
            imageExecutor.execute(
                    () -> {
                        try {
                            String encoded = PetImageCodec.encode(context, image);
                            main.post(
                                    () -> {
                                        if (!dialog.isShowing()) {
                                            return;
                                        }
                                        fields.put("imageUrl", encoded);
                                        write(fields, units);
                                    });
                        } catch (IOException | RuntimeException failure) {
                            main.post(
                                    () -> {
                                        if (!dialog.isShowing()) {
                                            return;
                                        }
                                        setBusy(false);
                                        toast("Không đọc được ảnh. Vui lòng chọn ảnh khác.");
                                    });
                        }
                    });
        }

        private void write(Map<String, Object> fields, long units) {
            DocumentReference ref =
                    original == null
                            ? Commerce.db().collection("Products").document()
                            : original.getReference();
            Commerce.db()
                    .runTransaction(
                            tx -> {
                                Map<String, Object> changes = new HashMap<>(fields);
                                if (original == null) {
                                    changes.put("stock", units);
                                    tx.set(ref, changes);
                                } else {
                                    DocumentSnapshot latest = tx.get(ref);
                                    if (!latest.exists()) {
                                        throw new FirebaseFirestoreException(
                                                "Sản phẩm đã bị xoá.",
                                                FirebaseFirestoreException.Code
                                                        .FAILED_PRECONDITION);
                                    }
                                    long oldStock = Commerce.number(original, "stock");
                                    if (units != oldStock) {
                                        if (Commerce.number(latest, "stock") != oldStock) {
                                            throw new FirebaseFirestoreException(
                                                    "Tồn kho đã đổi. Mở lại sản phẩm để cập nhật.",
                                                    FirebaseFirestoreException.Code
                                                            .FAILED_PRECONDITION);
                                        }
                                        changes.put("stock", units);
                                    }
                                    if (photoUri == null) {
                                        changes.remove("imageUrl");
                                    }
                                    changes.entrySet()
                                            .removeIf(
                                                    entry ->
                                                            Objects.equals(
                                                                    original.get(entry.getKey()),
                                                                    entry.getValue()));
                                    for (String key : changes.keySet()) {
                                        if (!Objects.equals(original.get(key), latest.get(key))) {
                                            throw new FirebaseFirestoreException(
                                                    "Thông tin sản phẩm đã đổi. Hãy mở lại để chỉnh sửa.",
                                                    FirebaseFirestoreException.Code
                                                            .FAILED_PRECONDITION);
                                        }
                                    }
                                    if (!changes.isEmpty()) {
                                        tx.update(ref, changes);
                                    }
                                }
                                return null;
                            })
                    .addOnCompleteListener(
                            task -> {
                                if (!dialog.isShowing()) {
                                    return;
                                }
                                if (task.isSuccessful()) {
                                    dialog.dismiss();
                                    toast("Đã lưu sản phẩm.");
                                } else {
                                    setBusy(false);
                                    toast(
                                            Commerce.error(
                                                    task.getException(),
                                                    "Không lưu được sản phẩm."));
                                }
                            });
        }

        private void setBusy(boolean busy) {
            dialog.setCancelable(!busy);
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(!busy);
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setEnabled(!busy);
            for (View view :
                    new View[] {
                        name, description, price, stock, category, visibleInStore, choosePhoto
                    }) {
                view.setEnabled(!busy);
            }
        }

        private long parse(EditText input) {
            try {
                return Long.parseLong(input.getText().toString().trim());
            } catch (NumberFormatException failure) {
                return -1;
            }
        }
    }

    private final class ProductRows extends RecyclerView.Adapter<ProductRow> {

        private List<DocumentSnapshot> rows = Collections.emptyList();

        void updateData(List<DocumentSnapshot> items) {
            if (!rows.equals(items)) {
                rows = items;
                notifyDataSetChanged();
            }
        }

        @NonNull
        @Override
        public ProductRow onCreateViewHolder(@NonNull ViewGroup parent, int type) {
            return new ProductRow(
                    LayoutInflater.from(parent.getContext())
                            .inflate(R.layout.item_admin_product, parent, false));
        }

        @Override
        public void onBindViewHolder(@NonNull ProductRow row, int position) {
            DocumentSnapshot doc = rows.get(position);
            Product product = Commerce.product(doc);
            boolean visible = Commerce.active(doc);
            row.name.setText(product.name);
            row.details.setText(product.category + " · Tồn kho " + product.stock);
            row.price.setText(Commerce.money(product.price));
            if (!visible) {
                StatusBadge.set(
                        row.status, "Đã ẩn", R.color.pet_text_secondary, R.color.pet_surface_warm);
            } else if (product.stock == 0) {
                StatusBadge.set(
                        row.status, "Hết hàng", R.color.pet_accent, R.color.pet_accent_container);
            } else {
                StatusBadge.set(
                        row.status, "Đang bán", R.color.pet_success, R.color.pet_success_container);
            }
            row.edit.setOnClickListener(v -> showEditor(doc));
            row.edit.setContentDescription("Sửa " + product.name);
            Glide.with(row.image)
                    .load(product.imageUrl)
                    .placeholder(R.drawable.ic_pet_photo_tile)
                    .error(R.drawable.ic_pet_photo_tile)
                    .centerCrop()
                    .into(row.image);
        }

        @Override
        public int getItemCount() {
            return rows.size();
        }
    }

    private static final class ProductRow extends RecyclerView.ViewHolder {

        final TextView name, details, price, status;
        final ImageView image;
        final Button edit;

        ProductRow(View row) {
            super(row);
            name = row.findViewById(R.id.tvAdminProductName);
            details = row.findViewById(R.id.tvAdminProductDetails);
            price = row.findViewById(R.id.tvAdminProductPrice);
            status = row.findViewById(R.id.tvAdminProductStatus);
            image = row.findViewById(R.id.imgAdminProduct);
            edit = row.findViewById(R.id.btnEditAdminProduct);
        }
    }
}
