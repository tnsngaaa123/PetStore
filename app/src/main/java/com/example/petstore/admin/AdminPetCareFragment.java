package com.example.petstore.admin;

import android.content.Context;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.example.petstore.R;
import com.example.petstore.adapter.AdminPetRecordAdapter;
import com.example.petstore.commerce.Commerce;
import com.example.petstore.room.PetRecord;
import com.example.petstore.service.NotificationDelivery;
import com.example.petstore.service.PetCareRepository;
import com.example.petstore.service.PetNotifications;
import com.example.petstore.utils.DialogActions;
import com.example.petstore.utils.UserProfileStore;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;
import com.google.firebase.firestore.DocumentReference;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.ListenerRegistration;
import com.google.firebase.firestore.MetadataChanges;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

public class AdminPetCareFragment extends Fragment {

    public static final String SHOW_PICKUP_REQUESTS = "show_pickup_requests";
    private FirebaseFirestore db;
    private RecyclerView rvPetRecords;
    private AdminListFeedback feedback;
    private AdminPetRecordAdapter adapter;
    private ListenerRegistration listener;
    private final Map<String, ListenerRegistration> customerListeners = new HashMap<>();
    private final Map<String, CareCustomer> customers = new HashMap<>();
    private final Set<String> loadedCustomers = new HashSet<>();
    private final Set<String> customerErrors = new HashSet<>();
    private List<PetRecord> records = new ArrayList<>();
    private ChipGroup chipCareFilters;
    private TextInputEditText edtPhoneSearch;
    private TextView tvSearchInfo, tvResultCount;
    private LinearLayout layoutCustomerSuggestions;
    private View cardCustomerSuggestions;
    private String selectedCustomerUid, sessionUid;
    private boolean observing, recordsReady, recordsFailed, fromCache, showSuggestions;
    private int observationVersion;
    private AlertDialog detailsDialog;
    private View detailsView;
    private String detailsOwner;
    private int filter = R.id.admin_care_pending;

    public AdminPetCareFragment() {
        super(R.layout.fragment_admin_pet_care);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle state) {
        super.onViewCreated(view, state);
        db = FirebaseFirestore.getInstance();
        sessionUid = PetCareRepository.currentUid();
        rvPetRecords = view.findViewById(R.id.rvAdminPetRecords);
        feedback = new AdminListFeedback(view);
        rvPetRecords.setLayoutManager(new LinearLayoutManager(requireContext()));
        adapter = new AdminPetRecordAdapter(this::showRecord);
        rvPetRecords.setAdapter(adapter);
        edtPhoneSearch = view.findViewById(R.id.edtCarePhoneSearch);
        tvSearchInfo = view.findViewById(R.id.tvCareSearchInfo);
        tvResultCount = view.findViewById(R.id.tvCareResultCount);
        layoutCustomerSuggestions = view.findViewById(R.id.layoutCareSuggestions);
        cardCustomerSuggestions = view.findViewById(R.id.cardCareSuggestions);
        chipCareFilters = view.findViewById(R.id.adminCareFilters);
        if (state != null) {
            filter = state.getInt("care_filter", R.id.admin_care_pending);
            edtPhoneSearch.setText(state.getString("care_search", ""));
            selectedCustomerUid = state.getString("care_customer");
        } else if (getArguments() != null && getArguments().getBoolean(SHOW_PICKUP_REQUESTS)) {
            filter = R.id.admin_care_pickup;
        }
        chipCareFilters.check(filter);
        chipCareFilters.setOnCheckedStateChangeListener(
                (group, checked) -> {
                    if (checked.isEmpty() || checked.get(0) == filter) {
                        return;
                    }
                    filter = checked.get(0);
                    render();
                });
        edtPhoneSearch.addTextChangedListener(
                new TextWatcher() {

                    @Override
                    public void beforeTextChanged(
                            CharSequence text, int start, int count, int after) {}

                    @Override
                    public void onTextChanged(CharSequence text, int start, int before, int count) {
                        selectedCustomerUid = null;
                        showSuggestions = true;
                        if (!CareRecordSearch.phoneDigits(text.toString()).isEmpty()) {
                            chipCareFilters.check(R.id.admin_care_all);
                        }
                        render();
                    }

                    @Override
                    public void afterTextChanged(Editable text) {}
                });
        edtPhoneSearch.setOnFocusChangeListener(
                (field, focused) -> {
                    showSuggestions = focused;
                    renderSuggestions();
                });
        edtPhoneSearch.setOnEditorActionListener(
                (field, action, event) -> {
                    boolean enter =
                            event != null
                                    && event.getKeyCode() == KeyEvent.KEYCODE_ENTER
                                    && event.getAction() == KeyEvent.ACTION_UP;
                    if (action != EditorInfo.IME_ACTION_SEARCH && !enter) {
                        return false;
                    }
                    commitSearch(null);
                    return true;
                });
        ((TextInputLayout) view.findViewById(R.id.layoutCarePhoneSearch))
                .setStartIconOnClickListener(v -> commitSearch(null));
    }

    @Override
    public void onStart() {
        super.onStart();
        observeRecords();
    }

    private boolean active(int version) {
        return observing
                && observationVersion == version
                && getView() != null
                && NotificationDelivery.sameAccount(sessionUid);
    }

    private void observeRecords() {
        stopObservers();
        if (!NotificationDelivery.sameAccount(sessionUid)) {
            return;
        }
        observing = true;
        int version = observationVersion;
        recordsReady = false;
        recordsFailed = false;
        customers.clear();
        loadedCustomers.clear();
        customerErrors.clear();
        records.clear();
        render();
        listener =
                db.collection(PetRecord.COLLECTION)
                        .addSnapshotListener(
                                MetadataChanges.INCLUDE,
                                (snapshot, error) -> {
                                    if (!active(version)) {
                                        return;
                                    }
                                    recordsFailed = error != null;
                                    if (snapshot != null) {
                                        List<PetRecord> received = new ArrayList<>();
                                        for (DocumentSnapshot document : snapshot) {
                                            if (document.get("ownerUid") instanceof String) {
                                                received.add(PetRecord.fromCloud(document));
                                            }
                                        }
                                        records = CareRecordSearch.recentFirst(received);
                                        recordsReady = true;
                                        fromCache = snapshot.getMetadata().isFromCache();
                                        observeCustomers(version);
                                    }
                                    render();
                                });
    }

    private void observeCustomers(int version) {
        Set<String> owners = new HashSet<>();
        for (PetRecord record : records) {
            if (record.ownerUid != null && !record.ownerUid.isEmpty()) {
                owners.add(record.ownerUid);
            }
        }
        Iterator<Map.Entry<String, ListenerRegistration>> iterator =
                customerListeners.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<String, ListenerRegistration> entry = iterator.next();
            if (!owners.contains(entry.getKey())) {
                entry.getValue().remove();
                iterator.remove();
            }
        }
        customers.keySet().retainAll(owners);
        loadedCustomers.retainAll(owners);
        customerErrors.retainAll(owners);
        for (String uid : owners) {
            if (customerListeners.containsKey(uid)) {
                continue;
            }
            ListenerRegistration registration =
                    UserProfileStore.document(uid)
                            .addSnapshotListener(
                                    (snapshot, error) -> {
                                        if (!active(version)
                                                || !customerListeners.containsKey(uid)) {
                                            return;
                                        }
                                        if (error != null) {
                                            customerErrors.add(uid);
                                            loadedCustomers.remove(uid);
                                        } else if (snapshot != null) {
                                            customerErrors.remove(uid);
                                            if (snapshot.exists()) {
                                                loadedCustomers.add(uid);
                                                customers.put(
                                                        uid, CareCustomer.fromCloud(snapshot));
                                            } else if (!snapshot.getMetadata().isFromCache()) {
                                                loadedCustomers.add(uid);
                                                customers.remove(uid);
                                            }
                                        }
                                        if (detailsView != null && uid.equals(detailsOwner)) {
                                            CareRecordDetails.customer(
                                                    detailsView,
                                                    customers.get(uid),
                                                    customerMessage(uid));
                                        }
                                        render();
                                    });
            customerListeners.put(uid, registration);
        }
    }

    private String customerMessage(String uid) {
        if (uid == null || uid.isEmpty()) {
            return getString(R.string.care_customer_missing);
        }
        if (customerErrors.contains(uid)) {
            return getString(R.string.care_customer_failed);
        }
        if (!loadedCustomers.contains(uid)) {
            return getString(R.string.care_customer_loading);
        }
        return customers.containsKey(uid) ? null : getString(R.string.care_customer_missing);
    }

    private void commitSearch(@Nullable CareCustomer customer) {
        if (customer != null) {
            edtPhoneSearch.setText(customer.phone);
            edtPhoneSearch.setSelection(edtPhoneSearch.length());
            selectedCustomerUid = customer.uid;
        }
        chipCareFilters.check(R.id.admin_care_all);
        edtPhoneSearch.clearFocus();
        showSuggestions = false;
        InputMethodManager keyboard =
                (InputMethodManager)
                        requireContext().getSystemService(Context.INPUT_METHOD_SERVICE);
        if (keyboard != null) {
            keyboard.hideSoftInputFromWindow(edtPhoneSearch.getWindowToken(), 0);
        }
        render();
        rvPetRecords.scrollToPosition(0);
    }

    private void renderSuggestions() {
        if (edtPhoneSearch == null) {
            return;
        }
        layoutCustomerSuggestions.removeAllViews();
        String query = edtPhoneSearch.getText() == null ? "" : edtPhoneSearch.getText().toString();
        if (showSuggestions
                && edtPhoneSearch.hasFocus()
                && selectedCustomerUid == null
                && !CareRecordSearch.phoneDigits(query).isEmpty()) {
            List<CareCustomer> matches = CareRecordSearch.suggestions(customers.values(), query);
            for (int i = 0; i < Math.min(3, matches.size()); i++) {
                CareCustomer customer = matches.get(i);
                TextView row =
                        (TextView)
                                LayoutInflater.from(requireContext())
                                        .inflate(
                                                R.layout.item_care_customer_suggestion,
                                                layoutCustomerSuggestions,
                                                false);
                row.setText(
                        getString(
                                R.string.care_customer_suggestion,
                                customer.phone,
                                customer.name.isEmpty()
                                        ? getString(R.string.care_customer_unknown)
                                        : customer.name));
                row.setOnClickListener(v -> commitSearch(customer));
                layoutCustomerSuggestions.addView(row);
            }
        }
        cardCustomerSuggestions.setVisibility(
                layoutCustomerSuggestions.getChildCount() == 0 ? View.GONE : View.VISIBLE);
    }

    private void render() {
        if (getView() == null || edtPhoneSearch == null) {
            return;
        }
        renderSuggestions();
        tvResultCount.setVisibility(View.GONE);
        rvPetRecords.setVisibility(View.GONE);
        tvSearchInfo.setVisibility(View.GONE);
        if (recordsFailed) {
            feedback.show(
                    R.drawable.ic_pet_care,
                    "Chưa tải được hồ sơ",
                    "Kiểm tra kết nối hoặc quyền quản trị.",
                    this::observeRecords);
            return;
        }
        if (!recordsReady) {
            feedback.loading("Đang tải hồ sơ…");
            return;
        }
        String query = edtPhoneSearch.getText() == null ? "" : edtPhoneSearch.getText().toString();
        boolean searching = !CareRecordSearch.phoneDigits(query).isEmpty();
        boolean customersLoading =
                loadedCustomers.size() + customerErrors.size() < customerListeners.size();
        if (!customerErrors.isEmpty() || searching && customersLoading) {
            tvSearchInfo.setText(
                    customerErrors.isEmpty()
                            ? R.string.care_customer_loading
                            : R.string.care_customer_failed);
            tvSearchInfo.setVisibility(View.VISIBLE);
        }
        List<PetRecord> shown = new ArrayList<>();
        for (PetRecord record : records) {
            boolean matchesCustomer =
                    selectedCustomerUid != null
                            ? selectedCustomerUid.equals(record.ownerUid)
                            : !searching
                                    || CareRecordSearch.matches(
                                            customers.get(record.ownerUid), query);
            boolean matchesStatus =
                    filter == R.id.admin_care_all
                            || (filter == R.id.admin_care_pickup
                                    ? record.hasPendingPickup()
                                    : Objects.equals(record.status, statusForFilter(filter)));
            if (matchesCustomer && matchesStatus) {
                shown.add(record);
            }
        }
        adapter.updateData(shown, new HashMap<>(customers));
        tvResultCount.setText(getString(R.string.care_result_count, shown.size()));
        tvResultCount.setVisibility(View.VISIBLE);
        if (!shown.isEmpty()) {
            rvPetRecords.setVisibility(View.VISIBLE);
            feedback.hide();
        } else if (searching && customersLoading) {
            feedback.loading(getString(R.string.care_customer_loading));
        } else if (searching && !customerErrors.isEmpty()) {
            feedback.show(
                    R.drawable.ic_pet_profile,
                    "Chưa tìm được khách hàng",
                    getString(R.string.care_customer_failed),
                    this::observeRecords);
        } else if (fromCache) {
            feedback.show(
                    R.drawable.ic_pet_care,
                    "Đang chờ đồng bộ",
                    "Kết nối mạng để kiểm tra hồ sơ mới nhất.",
                    this::observeRecords);
        } else if (searching) {
            feedback.show(
                    R.drawable.ic_pet_search,
                    getString(R.string.care_search_empty_title),
                    getString(R.string.care_search_empty_message),
                    null);
        } else {
            String title =
                    filter == R.id.admin_care_all
                            ? "Chưa có hồ sơ chăm sóc"
                            : filter == R.id.admin_care_pickup
                                    ? "Chưa có yêu cầu đón sớm"
                                    : emptyTitle(statusForFilter(filter));
            feedback.show(
                    R.drawable.ic_pet_care,
                    title,
                    "Hồ sơ sẽ xuất hiện ở đây khi có cập nhật.",
                    null);
        }
    }

    private static String statusForFilter(int filter) {
        if (filter == R.id.admin_care_caring) {
            return PetRecord.CARING;
        }
        if (filter == R.id.admin_care_completed) {
            return PetRecord.COMPLETED;
        }
        if (filter == R.id.admin_care_rejected) {
            return PetRecord.REJECTED;
        }
        return PetRecord.PENDING;
    }

    private static String emptyTitle(String status) {
        if (PetRecord.CARING.equals(status)) {
            return "Chưa có hồ sơ đang chăm sóc";
        }
        if (PetRecord.COMPLETED.equals(status)) {
            return "Chưa có hồ sơ hoàn tất";
        }
        if (PetRecord.REJECTED.equals(status)) {
            return "Chưa có hồ sơ bị từ chối";
        }
        return "Không có hồ sơ chờ duyệt";
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle state) {
        super.onSaveInstanceState(state);
        state.putInt("care_filter", filter);
        if (edtPhoneSearch != null && edtPhoneSearch.getText() != null) {
            state.putString("care_search", edtPhoneSearch.getText().toString());
        }
        state.putString("care_customer", selectedCustomerUid);
    }

    private void stopObservers() {
        observing = false;
        observationVersion++;
        if (listener != null) {
            listener.remove();
        }
        listener = null;
        for (ListenerRegistration registration : customerListeners.values()) {
            registration.remove();
        }
        customerListeners.clear();
    }

    @Override
    public void onStop() {
        stopObservers();
        super.onStop();
    }

    @Override
    public void onDestroyView() {
        stopObservers();
        if (detailsDialog != null) {
            detailsDialog.dismiss();
        }
        detailsDialog = null;
        detailsView = null;
        detailsOwner = null;
        edtPhoneSearch = null;
        super.onDestroyView();
    }

    private void showRecord(PetRecord record) {
        View content =
                LayoutInflater.from(requireContext()).inflate(R.layout.dialog_care_record, null);
        CareRecordDetails.bind(content, record);
        CareRecordDetails.customer(
                content, customers.get(record.ownerUid), customerMessage(record.ownerUid));
        int inset = Math.round(16 * getResources().getDisplayMetrics().density);
        AlertDialog dialog =
                new MaterialAlertDialogBuilder(requireContext())
                        .setView(content)
                        .setBackgroundInsetStart(inset)
                        .setBackgroundInsetEnd(inset)
                        .create();
        detailsDialog = dialog;
        detailsView = content;
        detailsOwner = record.ownerUid;
        content.findViewById(R.id.btnCloseCareRecord).setOnClickListener(v -> dialog.dismiss());
        content.findViewById(R.id.btnCareDetailsDone).setOnClickListener(v -> dialog.dismiss());
        content.findViewById(R.id.btnCareReject)
                .setOnClickListener(
                        v -> {
                            dialog.dismiss();
                            if (record.hasPendingPickup()) {
                                confirmPickup(record, false);
                            } else {
                                confirmStatus(record, PetRecord.REJECTED);
                            }
                        });
        content.findViewById(R.id.btnCareApprove)
                .setOnClickListener(
                        v -> {
                            dialog.dismiss();
                            if (record.hasPendingPickup()) {
                                confirmPickup(record, true);
                            } else {
                                confirmStatus(
                                        record,
                                        PetRecord.PENDING.equals(record.status)
                                                ? PetRecord.CARING
                                                : PetRecord.COMPLETED);
                            }
                        });
        dialog.setOnDismissListener(
                ignored -> {
                    if (detailsDialog == dialog) {
                        detailsView = null;
                        detailsOwner = null;
                        detailsDialog = null;
                    }
                });
        dialog.show();
        content.getLayoutParams().height =
                Math.min(
                        Math.round(680 * getResources().getDisplayMetrics().density),
                        Math.round(getResources().getDisplayMetrics().heightPixels * .86f));
        content.requestLayout();
        Window window = dialog.getWindow();
        if (window != null) {
            window.setLayout(
                    Math.min(
                            getResources().getDisplayMetrics().widthPixels,
                            Math.round(600 * getResources().getDisplayMetrics().density)),
                    WindowManager.LayoutParams.WRAP_CONTENT);
        }
    }

    private void confirmStatus(PetRecord record, String status) {
        String action;
        String message;
        if (PetRecord.COMPLETED.equals(status)) {
            action = "Hoàn tất";
            message = "Hồ sơ của " + record.petName + " sẽ chuyển sang Đã hoàn tất.";
        } else if (PetRecord.CARING.equals(status)) {
            action = "Duyệt";
            message = record.petName + " sẽ chuyển sang Đang chăm sóc.";
        } else {
            action = "Từ chối";
            message = "Khách hàng sẽ thấy hồ sơ của " + record.petName + " bị từ chối.";
        }
        detailsDialog =
                new MaterialAlertDialogBuilder(requireContext())
                        .setTitle(action + " hồ sơ?")
                        .setMessage(message)
                        .setNegativeButton("Quay lại", (dialog, which) -> showRecord(record))
                        .setPositiveButton(
                                action,
                                (dialog, which) -> updateStatus(record, status, null, action))
                        .show();
        if (PetRecord.REJECTED.equals(status)) {
            DialogActions.danger(detailsDialog, AlertDialog.BUTTON_POSITIVE);
        }
    }

    private void confirmPickup(PetRecord record, boolean approve) {
        String action = approve ? "Duyệt đón sớm" : "Từ chối đón sớm";
        detailsDialog =
                new MaterialAlertDialogBuilder(requireContext())
                        .setTitle(action + "?")
                        .setMessage(
                                approve
                                        ? "Hồ sơ của "
                                                + record.petName
                                                + " sẽ chuyển sang Đã hoàn tất."
                                        : record.petName
                                                + " sẽ tiếp tục được chăm sóc. Khách hàng sẽ nhận thông báo.")
                        .setNegativeButton("Quay lại", (dialog, which) -> showRecord(record))
                        .setPositiveButton(
                                action,
                                (dialog, which) ->
                                        updateStatus(
                                                record,
                                                approve ? PetRecord.COMPLETED : PetRecord.CARING,
                                                approve
                                                        ? PetRecord.PICKUP_APPROVED
                                                        : PetRecord.PICKUP_DECLINED,
                                                action))
                        .show();
        if (!approve) {
            DialogActions.danger(detailsDialog, AlertDialog.BUTTON_POSITIVE);
        }
    }

    private void updateStatus(PetRecord record, String status, String pickupState, String action) {
        if (!adapter.setBusy(record.firestoreId, true)) {
            return;
        }
        DocumentReference reference =
                db.collection(PetRecord.COLLECTION).document(record.firestoreId);
        db.runTransaction(
                        transaction -> {
                            DocumentSnapshot snapshot = transaction.get(reference);
                            if (!snapshot.exists()) {
                                return false;
                            }
                            PetRecord current = PetRecord.fromCloud(snapshot);
                            if (!record.status.equals(current.status)) {
                                return false;
                            }
                            Map<String, Object> changes = new HashMap<>();
                            changes.put("status", status);
                            String kind;
                            String requestId = null;
                            if (pickupState != null) {
                                if (!current.hasPendingPickup()
                                        || current.earlyPickupRequestId == null
                                        || !Objects.equals(
                                                current.earlyPickupRequestId,
                                                record.earlyPickupRequestId)) {
                                    return false;
                                }
                                changes.put("earlyPickupState", pickupState);
                                requestId = current.earlyPickupRequestId;
                                kind =
                                        PetRecord.PICKUP_APPROVED.equals(pickupState)
                                                ? PetNotifications.PICKUP_APPROVED
                                                : PetNotifications.PICKUP_DECLINED;
                            } else {
                                if (current.hasPendingPickup()) {
                                    return false;
                                }
                                kind =
                                        PetRecord.CARING.equals(status)
                                                ? PetNotifications.CARE_ACCEPTED
                                                : PetRecord.REJECTED.equals(status)
                                                        ? PetNotifications.CARE_REJECTED
                                                        : PetNotifications.CARE_COMPLETED;
                            }
                            transaction.update(reference, changes);
                            PetNotifications.writeForUser(
                                    transaction,
                                    current.ownerUid,
                                    kind,
                                    record.firestoreId,
                                    current.petName,
                                    requestId);
                            return true;
                        })
                .addOnCompleteListener(
                        task -> {
                            if (getView() == null) {
                                return;
                            }
                            adapter.setBusy(record.firestoreId, false);
                            String result;
                            if (!task.isSuccessful()) {
                                result =
                                        Commerce.error(
                                                task.getException(),
                                                "Không thể cập nhật hồ sơ. Hãy thử lại.");
                            } else if (!Boolean.TRUE.equals(task.getResult())) {
                                result = "Hồ sơ vừa đổi trạng thái. Mở lại để kiểm tra.";
                            } else {
                                result =
                                        "Đã "
                                                + action.toLowerCase(
                                                        java.util.Locale.forLanguageTag("vi-VN"))
                                                + ".";
                            }
                            Toast.makeText(requireContext(), result, Toast.LENGTH_SHORT).show();
                        });
    }
}
