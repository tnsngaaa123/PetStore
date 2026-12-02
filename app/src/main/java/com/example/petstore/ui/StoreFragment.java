package com.example.petstore.ui;

import android.content.Intent;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.ConcatAdapter;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.example.petstore.R;
import com.example.petstore.adapter.ProductAdapter;
import com.example.petstore.commerce.Commerce;
import com.example.petstore.commerce.StarterCatalog;
import com.example.petstore.room.Product;
import com.google.android.material.chip.ChipGroup;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.ListenerRegistration;
import com.google.firebase.firestore.MetadataChanges;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class StoreFragment extends Fragment {

    private static final int COLUMNS = 3;
    private final List<Product> products = new ArrayList<>();
    private final List<Product> publishedProducts = new ArrayList<>();
    private final Set<String> knownProducts = new HashSet<>();
    private List<Product> starterProducts;
    private ProductAdapter adapter;
    private StoreHeader header;
    private RecyclerView grid;
    private EditText search;
    private TextView message;
    private View emptyPanel;
    private View catalogNotice, retryCatalog;
    private TextView catalogMessage;
    private ListenerRegistration listener;
    private String category = "";
    private String loadMessage = "Đang tải sản phẩm…";
    private boolean catalogRequested;
    private boolean catalogReachedServer;
    private boolean catalogError;

    @Nullable
    @Override
    public View onCreateView(
            @NonNull LayoutInflater inflater,
            @Nullable ViewGroup container,
            @Nullable Bundle state) {
        return inflater.inflate(R.layout.fragment_store, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle state) {
        super.onViewCreated(view, state);
        if (state != null) {
            category = state.getString("product_category", "");
        }
        search = view.findViewById(R.id.edtSearch);
        message = view.findViewById(R.id.tvStoreMessage);
        emptyPanel = view.findViewById(R.id.storeEmpty);
        catalogNotice = view.findViewById(R.id.storeCatalogNotice);
        catalogMessage = view.findViewById(R.id.tvStoreCatalogNotice);
        retryCatalog = view.findViewById(R.id.btnStoreCatalogRetry);
        starterProducts = StarterCatalog.preview(requireContext().getAssets());
        retryCatalog.setOnClickListener(v -> observeCatalog());
        grid = view.findViewById(R.id.rvProducts);
        header = new StoreHeader();
        GridLayoutManager layout = new GridLayoutManager(requireContext(), COLUMNS);
        layout.setSpanSizeLookup(
                new GridLayoutManager.SpanSizeLookup() {

                    @Override
                    public int getSpanSize(int position) {
                        return position == 0 ? COLUMNS : 1;
                    }
                });
        grid.setLayoutManager(layout);
        adapter =
                new ProductAdapter(
                        new ArrayList<>(),
                        product -> {
                            Intent intent =
                                    new Intent(requireContext(), ProductDetailActivity.class);
                            intent.putExtra("product_firestore_id", product.firestoreId);
                            startActivity(intent);
                        });
        grid.setAdapter(new ConcatAdapter(header, adapter));
        int[] ids = {
            R.id.btnCatFood,
            R.id.btnCatDrink,
            R.id.btnCatCollar,
            R.id.btnCatLeash,
            R.id.btnCatBackpack,
            R.id.btnCatOther
        };
        ChipGroup categories = view.findViewById(R.id.chipGroupCategory);
        for (int i = 0; i < ids.length; i++) {
            String chosen = Commerce.CATEGORIES[i];
            if (chosen.equals(category)) {
                categories.check(ids[i]);
            }
            view.findViewById(ids[i]).setOnClickListener(v -> selectCategory(chosen));
        }
        view.findViewById(R.id.btnCatAll).setOnClickListener(v -> selectCategory(""));
        search.addTextChangedListener(
                new TextWatcher() {

                    @Override
                    public void beforeTextChanged(
                            CharSequence s, int start, int count, int after) {}

                    @Override
                    public void onTextChanged(CharSequence s, int start, int before, int count) {
                        render();
                        grid.scrollToPosition(0);
                    }

                    @Override
                    public void afterTextChanged(Editable s) {}
                });
        mergeProducts();
    }

    @Override
    public void onStart() {
        super.onStart();
        observeCatalog();
    }

    private void observeCatalog() {
        if (listener != null) {
            listener.remove();
        }
        catalogRequested = false;
        catalogError = false;
        catalogReachedServer = false;
        mergeProducts();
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
                                        loadMessage =
                                                "Không tải được sản phẩm. Vui lòng kiểm tra kết nối.";
                                        catalogError = true;
                                    } else if (snapshot != null) {
                                        publishedProducts.clear();
                                        knownProducts.clear();
                                        for (DocumentSnapshot doc : snapshot) {
                                            knownProducts.add(doc.getId());
                                            if (Commerce.active(doc)) {
                                                publishedProducts.add(Commerce.product(doc));
                                            }
                                        }
                                        catalogReachedServer =
                                                !snapshot.getMetadata().isFromCache();
                                        loadMessage =
                                                !catalogReachedServer
                                                        ? "Đang dùng dữ liệu đã lưu. Hãy kết nối mạng để cập nhật."
                                                        : "Cửa hàng chưa có sản phẩm.";
                                        if (catalogReachedServer
                                                && !catalogRequested
                                                && missingStarterCount() > 0) {
                                            catalogRequested = true;
                                            StarterCatalog.ensurePresent(
                                                            requireContext().getAssets())
                                                    .addOnCompleteListener(
                                                            task -> {
                                                                if (getView() == null) {
                                                                    return;
                                                                }
                                                                catalogError = !task.isSuccessful();
                                                                mergeProducts();
                                                            });
                                        }
                                    }
                                    mergeProducts();
                                });
    }

    private int missingStarterCount() {
        int missing = 0;
        for (Product item : starterProducts) {
            if (!knownProducts.contains(item.firestoreId)) {
                missing++;
            }
        }
        return missing;
    }

    private void mergeProducts() {
        products.clear();
        products.addAll(publishedProducts);
        for (Product item : starterProducts) {
            if (!knownProducts.contains(item.firestoreId)) {
                products.add(item);
            }
        }
        products.sort(Comparator.comparing(product -> product.name));
        int missing = missingStarterCount();
        catalogNotice.setVisibility(missing > 0 || catalogError ? View.VISIBLE : View.GONE);
        retryCatalog.setVisibility(catalogError ? View.VISIBLE : View.GONE);
        if (catalogError) {
            catalogMessage.setText(
                    "Chưa đồng bộ được cửa hàng. Sản phẩm mẫu sẽ đặt được sau khi đồng bộ.");
        } else {
            catalogMessage.setText(
                    catalogReachedServer
                            ? "Đang đồng bộ danh mục với cửa hàng…"
                            : "Đang xem danh mục mẫu đã lưu");
        }
        render();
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
    public void onSaveInstanceState(@NonNull Bundle state) {
        state.putString("product_category", category);
        super.onSaveInstanceState(state);
    }

    private void selectCategory(String value) {
        category = value;
        render();
        grid.scrollToPosition(0);
    }

    private void render() {
        if (adapter == null || getView() == null) {
            return;
        }
        String query = Commerce.searchKey(search.getText().toString().trim());
        List<Product> filtered = new ArrayList<>();
        for (Product product : products) {
            if ((category.isEmpty() || category.equals(product.category))
                    && Commerce.searchKey(product.name).contains(query)) {
                filtered.add(product);
            }
        }
        adapter.updateData(filtered);
        header.title = category.isEmpty() ? "Tất cả sản phẩm" : category;
        header.count = products.isEmpty() ? "" : filtered.size() + " sản phẩm";
        header.showBanner = !filtered.isEmpty() && category.isEmpty() && query.isEmpty();
        header.notifyItemChanged(0);
        message.setText(products.isEmpty() ? loadMessage : "Không tìm thấy sản phẩm phù hợp.");
        emptyPanel.setVisibility(filtered.isEmpty() ? View.VISIBLE : View.GONE);
    }

    private static final class StoreHeader extends RecyclerView.Adapter<StoreHeader.Row> {

        private String title = "Tất cả sản phẩm";
        private String count = "";
        private boolean showBanner;

        @NonNull
        @Override
        public Row onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            return new Row(
                    LayoutInflater.from(parent.getContext())
                            .inflate(R.layout.item_store_section, parent, false));
        }

        @Override
        public void onBindViewHolder(@NonNull Row row, int position) {
            row.banner.setVisibility(showBanner ? View.VISIBLE : View.GONE);
            row.title.setText(title);
            row.count.setText(count);
        }

        @Override
        public int getItemCount() {
            return 1;
        }

        private static final class Row extends RecyclerView.ViewHolder {

            final View banner;
            final TextView title, count;

            Row(View view) {
                super(view);
                banner = view.findViewById(R.id.storeBanner);
                title = view.findViewById(R.id.tvStoreSectionTitle);
                count = view.findViewById(R.id.tvStoreCount);
            }
        }
    }
}
