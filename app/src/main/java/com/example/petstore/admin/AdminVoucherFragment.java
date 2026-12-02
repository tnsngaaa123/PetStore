package com.example.petstore.admin;

import android.os.Bundle;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.example.petstore.R;
import com.example.petstore.commerce.Commerce;
import com.example.petstore.utils.StatusBadge;
import com.example.petstore.utils.UserProfileStore;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.textfield.TextInputLayout;
import com.google.firebase.FirebaseApp;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.firestore.DocumentReference;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FirebaseFirestoreException;
import com.google.firebase.firestore.ListenerRegistration;
import com.google.firebase.firestore.MetadataChanges;
import com.google.firebase.firestore.Source;

import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;

public class AdminVoucherFragment extends Fragment {

    private ListenerRegistration listener;
    private RecyclerView list;
    private AdminListFeedback feedback;
    private VoucherRows rows;
    private AlertDialog activeEditor;

    public AdminVoucherFragment() {
        super(R.layout.fragment_admin_vouchers);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle state) {
        super.onViewCreated(view, state);
        feedback = new AdminListFeedback(view);
        list = view.findViewById(R.id.rvAdminVouchers);
        list.setLayoutManager(new LinearLayoutManager(requireContext()));
        rows = new VoucherRows();
        list.setAdapter(rows);
        view.findViewById(R.id.btnNewVoucher).setOnClickListener(v -> showEditor(null));
    }

    @Override
    public void onStart() {
        super.onStart();
        observeVouchers();
    }

    private void observeVouchers() {
        if (listener != null) {
            listener.remove();
        }
        list.setVisibility(View.GONE);
        feedback.loading("Đang tải voucher…");
        listener =
                Commerce.db()
                        .collection("Vouchers")
                        .addSnapshotListener(
                                MetadataChanges.INCLUDE,
                                (snapshot, failure) -> {
                                    if (getView() == null) {
                                        return;
                                    }
                                    if (failure != null) {
                                        list.setVisibility(View.GONE);
                                        explainVoucherError(
                                                failure,
                                                "Chưa tải được dữ liệu voucher.",
                                                message -> {
                                                    if (getView() != null) {
                                                        feedback.show(
                                                                R.drawable.ic_pet_ticket,
                                                                "Chưa tải được voucher",
                                                                message,
                                                                this::observeVouchers);
                                                    }
                                                });
                                        return;
                                    }
                                    if (snapshot == null) {
                                        return;
                                    }
                                    rows.updateData(snapshot.getDocuments());
                                    list.setVisibility(
                                            snapshot.isEmpty() ? View.GONE : View.VISIBLE);
                                    if (!snapshot.isEmpty()) {
                                        feedback.hide();
                                    } else if (snapshot.getMetadata().isFromCache()) {
                                        feedback.show(
                                                R.drawable.ic_pet_ticket,
                                                "Đang chờ dữ liệu voucher",
                                                "Kết nối mạng để tải các mã đã tạo.",
                                                this::observeVouchers);
                                    } else {
                                        feedback.show(
                                                R.drawable.ic_pet_ticket,
                                                "Chưa có voucher",
                                                "Tạo mã giảm giá để gửi cho khách hàng.",
                                                null);
                                    }
                                });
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
            activeEditor.dismiss();
        }
        activeEditor = null;
        super.onDestroyView();
    }

    private void showEditor(@Nullable DocumentSnapshot original) {
        View form = getLayoutInflater().inflate(R.layout.dialog_admin_voucher, null);
        EditText codeInput = form.findViewById(R.id.edtGiftCode);
        EditText valueInput = form.findViewById(R.id.edtGiftValue);
        EditText minimumInput = form.findViewById(R.id.edtGiftMinimum);
        EditText maxInput = form.findViewById(R.id.edtGiftMaxUsage);
        EditText descriptionInput = form.findViewById(R.id.edtGiftDescription);
        CompoundButton activeInput = form.findViewById(R.id.switchGiftActive);
        TextInputLayout codeField = form.findViewById(R.id.giftCodeField);
        TextInputLayout valueField = form.findViewById(R.id.giftValueField);
        TextInputLayout minimumField = form.findViewById(R.id.giftMinimumField);
        TextInputLayout usageField = form.findViewById(R.id.giftUsageField);
        TextInputLayout descriptionField = form.findViewById(R.id.giftDescriptionField);
        TextView saveError = form.findViewById(R.id.tvVoucherSaveError);
        if (original != null) {
            codeInput.setText(original.getId());
            codeInput.setEnabled(false);
            valueInput.setText(String.valueOf(Commerce.number(original, "discountValue")));
            minimumInput.setText(String.valueOf(Commerce.number(original, "minSubtotal")));
            maxInput.setText(String.valueOf(Commerce.number(original, "maxUsage")));
            descriptionInput.setText(Commerce.field(original, "description"));
            activeInput.setChecked(Commerce.active(original));
        } else {
            minimumInput.setText("0");
            maxInput.setText("1");
            activeInput.setChecked(true);
        }
        String submitLabel = original == null ? "Tạo voucher" : "Lưu thay đổi";
        AlertDialog dialog =
                new MaterialAlertDialogBuilder(requireContext())
                        .setTitle(original == null ? "Tạo voucher" : "Chỉnh sửa voucher")
                        .setView(form)
                        .setNegativeButton("Huỷ", null)
                        .setPositiveButton(submitLabel, null)
                        .create();
        activeEditor = dialog;
        dialog.setOnDismissListener(ignored -> activeEditor = null);
        dialog.show();
        if (dialog.getWindow() != null) {
            dialog.getWindow()
                    .setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        }
        Button save = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
        Button cancel = dialog.getButton(AlertDialog.BUTTON_NEGATIVE);
        save.setOnClickListener(
                v -> {
                    for (TextInputLayout field :
                            new TextInputLayout[] {
                                codeField, valueField, minimumField, usageField, descriptionField
                            }) {
                        field.setError(null);
                    }
                    saveError.setVisibility(View.GONE);
                    String code = codeInput.getText().toString().trim().toUpperCase(Locale.ROOT);
                    if (!code.matches("[A-Z0-9_-]{3,24}")) {
                        showFieldError(
                                codeField,
                                codeInput,
                                "Dùng chữ không dấu, số, dấu gạch ngang hoặc gạch dưới.");
                        return;
                    }
                    long value = number(valueInput);
                    long minimum = minimumInput.length() == 0 ? 0 : number(minimumInput);
                    long max = maxInput.length() == 0 ? 1 : number(maxInput);
                    if (value < 1 || value > Commerce.MAX_PRICE) {
                        showFieldError(
                                valueField,
                                valueInput,
                                "Nhập từ 1 ₫ đến " + Commerce.money(Commerce.MAX_PRICE) + ".");
                        return;
                    }
                    if (minimum < 0 || minimum > Commerce.MAX_PRICE) {
                        showFieldError(
                                minimumField,
                                minimumInput,
                                "Nhập từ 0 ₫ đến " + Commerce.money(Commerce.MAX_PRICE) + ".");
                        return;
                    }
                    if (max < 1 || max > 1_000_000) {
                        showFieldError(usageField, maxInput, "Nhập số lượt từ 1 đến 1.000.000.");
                        return;
                    }
                    String description = descriptionInput.getText().toString().trim();
                    if (description.length() > 240) {
                        showFieldError(
                                descriptionField, descriptionInput, "Mô tả tối đa 240 ký tự.");
                        return;
                    }
                    Map<String, Object> values = new HashMap<>();
                    values.put("code", code);
                    values.put("description", description);
                    values.put("discountValue", value);
                    values.put("minSubtotal", minimum);
                    values.put("maxUsage", max);
                    values.put("active", activeInput.isChecked());
                    save.setEnabled(false);
                    save.setText("Đang lưu…");
                    cancel.setEnabled(false);
                    dialog.setCancelable(false);
                    for (View input :
                            new View[] {
                                codeInput,
                                valueInput,
                                minimumInput,
                                maxInput,
                                descriptionInput,
                                activeInput
                            }) {
                        input.setEnabled(false);
                    }
                    DocumentReference voucher = Commerce.db().collection("Vouchers").document(code);
                    Commerce.db()
                            .runTransaction(
                                    tx -> {
                                        DocumentSnapshot latest = tx.get(voucher);
                                        if (original == null && latest.exists()) {
                                            throw invalid("Mã quà tặng đã tồn tại.");
                                        }
                                        if (original != null && !latest.exists()) {
                                            throw invalid("Mã quà tặng đã bị xoá.");
                                        }
                                        if (latest.exists()
                                                && Commerce.number(latest, "currentUsage") > max) {
                                            throw invalid(
                                                    "Tổng lượt không thể thấp hơn số lượt đã sử dụng.");
                                        }
                                        if (original == null) {
                                            Map<String, Object> newVoucher = new HashMap<>(values);
                                            newVoucher.put("currentUsage", 0);
                                            tx.set(voucher, newVoucher);
                                        } else {
                                            tx.update(voucher, values);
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
                                            showMessage(
                                                    (original == null
                                                                    ? "Đã tạo voucher "
                                                                    : "Đã cập nhật voucher ")
                                                            + code
                                                            + ".");
                                        } else {
                                            save.setEnabled(true);
                                            save.setText(submitLabel);
                                            cancel.setEnabled(true);
                                            dialog.setCancelable(true);
                                            for (View input :
                                                    new View[] {
                                                        valueInput,
                                                        minimumInput,
                                                        maxInput,
                                                        descriptionInput,
                                                        activeInput
                                                    }) {
                                                input.setEnabled(true);
                                            }
                                            codeInput.setEnabled(original == null);
                                            saveError.setVisibility(View.VISIBLE);
                                            explainVoucherError(
                                                    task.getException(),
                                                    "Chưa lưu được voucher. Vui lòng thử lại.",
                                                    message -> {
                                                        if (!dialog.isShowing()) {
                                                            return;
                                                        }
                                                        saveError.setText(message);
                                                        saveError.post(
                                                                () ->
                                                                        saveError
                                                                                .requestRectangleOnScreen(
                                                                                        new android
                                                                                                .graphics
                                                                                                .Rect(
                                                                                                0,
                                                                                                0,
                                                                                                saveError
                                                                                                        .getWidth(),
                                                                                                saveError
                                                                                                        .getHeight()),
                                                                                        false));
                                                    });
                                        }
                                    });
                });
    }

    private static void explainVoucherError(
            Exception failure, String fallback, Consumer<String> display) {
        if (!(failure instanceof FirebaseFirestoreException)
                || ((FirebaseFirestoreException) failure).getCode()
                        != FirebaseFirestoreException.Code.PERMISSION_DENIED) {
            display.accept(Commerce.error(failure, fallback));
            return;
        }
        FirebaseUser account = FirebaseAuth.getInstance().getCurrentUser();
        if (account == null) {
            display.accept("Phiên đăng nhập đã hết. Vui lòng đăng nhập lại.");
            return;
        }
        display.accept("Đang xác minh quyền lưu voucher trên Firebase…");
        String project = FirebaseApp.getInstance().getOptions().getProjectId();
        UserProfileStore.document(account.getUid())
                .get(Source.SERVER)
                .addOnCompleteListener(
                        task -> {
                            if (!task.isSuccessful()) {
                                display.accept(
                                        "Chưa xác minh được quyền tài khoản trên Firebase "
                                                + project
                                                + ".");
                            } else if (!"admin".equals(task.getResult().getString("role"))) {
                                display.accept(
                                        "Tài khoản hiện cần vai trò admin trong Firebase "
                                                + project
                                                + ".");
                            } else {
                                display.accept(
                                        "Tài khoản đã có quyền admin. Firebase "
                                                + project
                                                + " đang từ chối thao tác voucher. Hãy triển khai firestore.rules của bản này.");
                            }
                        });
    }

    private static void showFieldError(TextInputLayout field, EditText input, String message) {
        field.setError(message);
        input.requestFocus();
        field.post(
                () ->
                        field.requestRectangleOnScreen(
                                new android.graphics.Rect(
                                        0, 0, field.getWidth(), field.getHeight()),
                                false));
    }

    private static long number(EditText input) {
        try {
            return Long.parseLong(input.getText().toString().trim());
        } catch (NumberFormatException failure) {
            return -1;
        }
    }

    private static FirebaseFirestoreException invalid(String message) {
        return new FirebaseFirestoreException(
                message, FirebaseFirestoreException.Code.FAILED_PRECONDITION);
    }

    private void showMessage(String message) {
        if (isAdded()) {
            Toast.makeText(requireContext(), message, Toast.LENGTH_LONG).show();
        }
    }

    private final class VoucherRows extends RecyclerView.Adapter<VoucherRow> {

        private List<DocumentSnapshot> vouchers = Collections.emptyList();

        void updateData(List<DocumentSnapshot> items) {
            vouchers = items;
            notifyDataSetChanged();
        }

        @NonNull
        @Override
        public VoucherRow onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            return new VoucherRow(
                    LayoutInflater.from(parent.getContext())
                            .inflate(R.layout.item_admin_voucher, parent, false));
        }

        @Override
        public void onBindViewHolder(@NonNull VoucherRow row, int position) {
            DocumentSnapshot voucher = vouchers.get(position);
            long minimum = Commerce.number(voucher, "minSubtotal");
            long used = Commerce.number(voucher, "currentUsage");
            long limit = Commerce.number(voucher, "maxUsage");
            row.code.setText(voucher.getId());
            row.value.setText("Giảm " + Commerce.money(Commerce.number(voucher, "discountValue")));
            row.usage.setText(
                    (minimum == 0 ? "Mọi giá trị đơn" : "Đơn từ " + Commerce.money(minimum))
                            + " · Đã dùng "
                            + used
                            + "/"
                            + limit
                            + " lượt");
            String description = Commerce.field(voucher, "description");
            row.description.setText(description);
            row.description.setVisibility(
                    TextUtils.isEmpty(description) ? View.GONE : View.VISIBLE);
            if (!Commerce.active(voucher)) {
                StatusBadge.set(
                        row.status, "Đã tắt", R.color.pet_text_secondary, R.color.pet_surface_warm);
            } else if (used >= limit) {
                StatusBadge.set(
                        row.status, "Hết lượt", R.color.pet_accent, R.color.pet_accent_container);
            } else {
                StatusBadge.set(
                        row.status, "Đang bật", R.color.pet_success, R.color.pet_success_container);
            }
            row.edit.setContentDescription("Chỉnh sửa voucher " + voucher.getId());
            row.edit.setOnClickListener(v -> showEditor(voucher));
        }

        @Override
        public int getItemCount() {
            return vouchers.size();
        }
    }

    private static final class VoucherRow extends RecyclerView.ViewHolder {

        final TextView code, value, usage, description, status;
        final View edit;

        VoucherRow(View view) {
            super(view);
            code = view.findViewById(R.id.tvAdminVoucherCode);
            value = view.findViewById(R.id.tvAdminVoucherValue);
            usage = view.findViewById(R.id.tvAdminVoucherUsage);
            description = view.findViewById(R.id.tvAdminVoucherDescription);
            status = view.findViewById(R.id.tvAdminVoucherStatus);
            edit = view.findViewById(R.id.btnEditAdminVoucher);
        }
    }
}
