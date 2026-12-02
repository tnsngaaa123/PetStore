package com.example.petstore.ui;

import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.example.petstore.R;
import com.example.petstore.adapter.VoucherAdapter;
import com.example.petstore.commerce.Commerce;
import com.example.petstore.room.Voucher;
import com.google.android.gms.tasks.Task;
import com.google.android.gms.tasks.Tasks;
import com.google.android.material.textfield.TextInputLayout;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.firestore.DocumentReference;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FirebaseFirestoreException;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

public class VoucherActivity extends AppCompatActivity {

    public static final String CURRENT_VOUCHER = "current_voucher";
    private static final String SELECTION = "selected_voucher";
    private EditText codeInput;
    private TextInputLayout codeField;
    private Button hunt, confirm, remove;
    private View loading, emptyPanel, retry;
    private TextView empty, selection;
    private VoucherAdapter adapter;
    private String uid;
    private int requestGeneration;
    private boolean busy;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_voucher);
        FirebaseUser user = FirebaseAuth.getInstance().getCurrentUser();
        if (user == null) {
            finish();
            return;
        }
        uid = user.getUid();
        codeInput = findViewById(R.id.edtVoucherCode);
        codeField = findViewById(R.id.tilVoucherCode);
        hunt = findViewById(R.id.btnApplyVoucher);
        confirm = findViewById(R.id.btnConfirmVoucher);
        remove = findViewById(R.id.btnRemoveVoucher);
        loading = findViewById(R.id.layoutLoading);
        emptyPanel = findViewById(R.id.voucherEmptyPanel);
        retry = findViewById(R.id.btnRetryVouchers);
        empty = findViewById(R.id.tvNoVouchers);
        selection = findViewById(R.id.tvVoucherSelection);
        RecyclerView list = findViewById(R.id.rcvVouchers);
        String current = getIntent().getStringExtra(CURRENT_VOUCHER);
        remove.setVisibility(current == null || current.isEmpty() ? View.GONE : View.VISIBLE);
        String initial = state == null ? current : state.getString(SELECTION);
        adapter = new VoucherAdapter(initial == null ? "" : initial, this::renderSelection);
        list.setLayoutManager(new LinearLayoutManager(this));
        list.setAdapter(adapter);
        findViewById(R.id.btnBackVoucher).setOnClickListener(v -> finish());
        hunt.setOnClickListener(v -> hunt());
        codeInput.setOnEditorActionListener(
                (view, action, event) -> {
                    if (action != EditorInfo.IME_ACTION_DONE) {
                        return false;
                    }
                    hunt();
                    return true;
                });
        confirm.setOnClickListener(v -> confirm());
        remove.setOnClickListener(v -> returnVoucher(""));
        retry.setOnClickListener(v -> loadOwned());
    }

    @Override
    protected void onStart() {
        super.onStart();
        if (uid != null) {
            loadOwned();
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        if (adapter != null) {
            state.putString(SELECTION, adapter.selectedCode());
        }
    }

    private void loadOwned() {
        int generation = ++requestGeneration;
        if (adapter.getItemCount() == 0) {
            showEmpty("Đang tải voucher…", false);
        }
        Commerce.ownedVouchers(uid)
                .get()
                .addOnCompleteListener(
                        task -> {
                            if (generation != requestGeneration || isFinishing() || isDestroyed()) {
                                return;
                            }
                            if (!task.isSuccessful()) {
                                if (adapter.getItemCount() == 0) {
                                    showEmpty(
                                            "Chưa tải được voucher. Kiểm tra mạng và thử lại.",
                                            true);
                                }
                                return;
                            }
                            List<Task<DocumentSnapshot>> requests = new ArrayList<>();
                            for (DocumentSnapshot owned : task.getResult()) {
                                requests.add(
                                        Commerce.db()
                                                .collection("Vouchers")
                                                .document(owned.getId())
                                                .get());
                            }
                            Tasks.whenAllComplete(requests)
                                    .addOnCompleteListener(
                                            results -> {
                                                if (generation != requestGeneration
                                                        || isFinishing()
                                                        || isDestroyed()) {
                                                    return;
                                                }
                                                List<Voucher> vouchers = new ArrayList<>();
                                                boolean failed = false;
                                                for (Task<DocumentSnapshot> request : requests) {
                                                    if (!request.isSuccessful()) {
                                                        failed = true;
                                                        continue;
                                                    }
                                                    DocumentSnapshot doc = request.getResult();
                                                    if (doc.exists()) {
                                                        vouchers.add(readVoucher(doc));
                                                    }
                                                }
                                                vouchers.sort(
                                                        java.util.Comparator.comparing(
                                                                        (Voucher item) ->
                                                                                !item.available)
                                                                .thenComparing(item -> item.code));
                                                adapter.updateList(vouchers);
                                                if (vouchers.isEmpty()) {
                                                    showEmpty(
                                                            failed
                                                                    ? "Chưa tải được voucher. Kiểm tra mạng và thử lại."
                                                                    : "Bạn chưa có voucher. Nhập mã quà tặng nếu bạn có mã.",
                                                            failed);
                                                } else {
                                                    emptyPanel.setVisibility(View.GONE);
                                                }
                                            });
                        });
    }

    private Voucher readVoucher(DocumentSnapshot doc) {
        Voucher voucher = new Voucher();
        voucher.code = doc.getId();
        voucher.discountValue = Commerce.number(doc, "discountValue");
        voucher.currentUsage = (int) Commerce.number(doc, "currentUsage");
        voucher.maxUsage = (int) Commerce.number(doc, "maxUsage");
        voucher.available = Commerce.voucherAvailable(doc);
        voucher.minSubtotal = Commerce.number(doc, "minSubtotal");
        voucher.description = Commerce.field(doc, "description");
        return voucher;
    }

    private void hunt() {
        if (busy) {
            return;
        }
        codeField.setError(null);
        String code = codeInput.getText().toString().trim().toUpperCase(Locale.ROOT);
        if (!code.matches("[A-Z0-9_-]{3,24}")) {
            codeField.setError("Nhập 3–24 ký tự gồm chữ, số, dấu gạch ngang hoặc gạch dưới.");
            return;
        }
        InputMethodManager keyboard = getSystemService(InputMethodManager.class);
        if (keyboard != null) {
            keyboard.hideSoftInputFromWindow(codeInput.getWindowToken(), 0);
        }
        setLoading(true);
        DocumentReference voucher = Commerce.db().collection("Vouchers").document(code);
        DocumentReference owned = Commerce.ownedVouchers(uid).document(code);
        Commerce.db()
                .runTransaction(
                        tx -> {
                            DocumentSnapshot doc = tx.get(voucher);
                            DocumentSnapshot existing = tx.get(owned);
                            if (!Commerce.voucherAvailable(doc)) {
                                throw new FirebaseFirestoreException(
                                        "Mã không tồn tại hoặc đã hết lượt.",
                                        FirebaseFirestoreException.Code.FAILED_PRECONDITION);
                            }
                            if (existing.exists()) {
                                return false;
                            }
                            tx.set(owned, Collections.singletonMap("code", code));
                            return true;
                        })
                .addOnCompleteListener(
                        task -> {
                            if (isFinishing() || isDestroyed()) {
                                return;
                            }
                            setLoading(false);
                            if (!task.isSuccessful()) {
                                codeField.setError(
                                        Commerce.error(
                                                task.getException(),
                                                "Chưa lưu được voucher. Vui lòng thử lại."));
                                return;
                            }
                            message(
                                    Boolean.TRUE.equals(task.getResult())
                                            ? "Đã thêm " + code
                                            : "Bạn đã có mã này.");
                            codeInput.setText("");
                            loadOwned();
                        });
    }

    private void confirm() {
        Voucher selected = adapter.getSelectedVoucher();
        if (selected == null) {
            message("Vui lòng chọn một voucher.");
            return;
        }
        returnVoucher(selected.code);
    }

    private void returnVoucher(String code) {
        setResult(RESULT_OK, new Intent().putExtra("voucher_code", code));
        finish();
    }

    private void setLoading(boolean busy) {
        this.busy = busy;
        loading.setVisibility(busy ? View.VISIBLE : View.GONE);
        hunt.setEnabled(!busy);
        codeInput.setEnabled(!busy);
        remove.setEnabled(!busy);
        renderSelection();
    }

    private void renderSelection() {
        Voucher item = adapter.getSelectedVoucher();
        selection.setText(
                item == null
                        ? "Chọn voucher để áp dụng"
                        : item.code + " · Giảm " + Commerce.money(item.discountValue));
        confirm.setEnabled(!busy && item != null);
    }

    private void showEmpty(String message, boolean canRetry) {
        empty.setText(message);
        emptyPanel.setVisibility(View.VISIBLE);
        retry.setVisibility(canRetry ? View.VISIBLE : View.GONE);
    }

    private void message(String text) {
        Toast.makeText(this, text, Toast.LENGTH_LONG).show();
    }
}
