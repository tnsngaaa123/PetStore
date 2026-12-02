package com.example.petstore.ui;

import android.Manifest;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.example.petstore.AdminActivity;
import com.example.petstore.HomeActivity;
import com.example.petstore.R;
import com.example.petstore.admin.AdminPetCareFragment;
import com.example.petstore.room.AppDatabase;
import com.example.petstore.room.PetRecord;
import com.example.petstore.service.NotificationDelivery;
import com.example.petstore.service.PetCareRepository;
import com.example.petstore.service.PetNotifications;
import com.example.petstore.service.PushRegistration;
import com.example.petstore.utils.UserProfileStore;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.ListenerRegistration;
import com.google.firebase.firestore.MetadataChanges;
import com.google.firebase.firestore.Source;

import java.text.DateFormat;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

public class NotificationInboxActivity extends AppCompatActivity {

    private String uid;
    private boolean admin;
    private boolean observing;
    private ListenerRegistration listener;
    private ListenerRegistration unreadListener;
    private RecyclerView list;
    private TextView status;
    private View retry, enablePhone;
    private NoticeRows rows;
    private android.widget.Button readAll;
    private boolean markingAll, hasUnread;
    private final DateFormat dateFormat =
            DateFormat.getDateTimeInstance(
                    DateFormat.SHORT, DateFormat.SHORT, Locale.forLanguageTag("vi-VN"));

    private final ActivityResultLauncher<String> phonePermission =
            registerForActivityResult(
                    new ActivityResultContracts.RequestPermission(),
                    granted -> {
                        renderPhoneAction();
                        if (granted && NotificationDelivery.sameAccount(uid)) {
                            NotificationDelivery.checkNow(this, uid, admin);
                        }
                    });

    public static Intent intent(Context context, String uid, boolean admin) {
        return new Intent(context, NotificationInboxActivity.class)
                .putExtra("inbox_uid", uid)
                .putExtra("inbox_admin", admin)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        uid = getIntent().getStringExtra("inbox_uid");
        admin = getIntent().getBooleanExtra("inbox_admin", false);
        if (!NotificationDelivery.sameAccount(uid)) {
            finish();
            return;
        }
        setContentView(R.layout.activity_notification_inbox);
        findViewById(R.id.btnInboxBack).setOnClickListener(view -> finish());
        status = findViewById(R.id.tvInboxStatus);
        list = findViewById(R.id.rvInbox);
        retry = findViewById(R.id.btnInboxRetry);
        enablePhone = findViewById(R.id.btnInboxEnablePhone);
        readAll = findViewById(R.id.btnReadAllNotifications);
        readAll.setOnClickListener(v -> markAllRead());
        retry.setOnClickListener(view -> connect());
        enablePhone.setOnClickListener(view -> enablePhoneNotifications());
        rows = new NoticeRows();
        list.setLayoutManager(new LinearLayoutManager(this));
        list.setAdapter(rows);
    }

    @Override
    protected void onStart() {
        super.onStart();
        if (status == null || !NotificationDelivery.sameAccount(uid)) {
            finish();
            return;
        }
        observing = true;
        connect();
    }

    @Override
    protected void onResume() {
        super.onResume();
        renderPhoneAction();
        PushRegistration.sync(this, uid);
    }

    @Override
    protected void onStop() {
        observing = false;
        if (listener != null) {
            listener.remove();
        }
        if (unreadListener != null) {
            unreadListener.remove();
        }
        listener = null;
        unreadListener = null;
        super.onStop();
    }

    private void connect() {
        if (listener != null) {
            listener.remove();
        }
        if (unreadListener != null) {
            unreadListener.remove();
        }
        listener = null;
        unreadListener = null;
        hasUnread = false;
        renderReadAll();
        displayStatus("Đang tải thông báo…", false);
        if (!admin) {
            observeInbox();
            return;
        }
        UserProfileStore.document(uid)
                .get(Source.SERVER)
                .addOnCompleteListener(
                        this,
                        task -> {
                            if (!observing || !NotificationDelivery.sameAccount(uid)) {
                                return;
                            }
                            if (task.isSuccessful()
                                    && "admin".equals(task.getResult().getString("role"))) {
                                observeInbox();
                            } else {
                                displayStatus("Cần xác minh quyền quản trị để mở thông báo.", true);
                            }
                        });
    }

    private void observeInbox() {
        unreadListener =
                PetNotifications.inbox(uid, admin)
                        .whereEqualTo("read", false)
                        .limit(1)
                        .addSnapshotListener(
                                (snapshot, error) -> {
                                    if (!observing || !NotificationDelivery.sameAccount(uid)) {
                                        return;
                                    }
                                    hasUnread = snapshot != null && !snapshot.isEmpty();
                                    renderReadAll();
                                });
        listener =
                PetNotifications.recent(uid, admin)
                        .addSnapshotListener(
                                MetadataChanges.INCLUDE,
                                (snapshot, error) -> {
                                    if (!observing || !NotificationDelivery.sameAccount(uid)) {
                                        return;
                                    }
                                    if (error != null) {
                                        displayStatus(
                                                "Chưa tải được thông báo. Vui lòng kiểm tra kết nối.",
                                                true);
                                        return;
                                    }
                                    if (snapshot == null) {
                                        return;
                                    }
                                    rows.documents = snapshot.getDocuments();
                                    rows.notifyDataSetChanged();
                                    if (snapshot.isEmpty()) {
                                        displayStatus(
                                                snapshot.getMetadata().isFromCache()
                                                        ? "Đang chờ cập nhật thông báo"
                                                        : "Chưa có thông báo mới",
                                                false);
                                    } else {
                                        status.setVisibility(View.GONE);
                                        retry.setVisibility(View.GONE);
                                        list.setVisibility(View.VISIBLE);
                                    }
                                });
    }

    private void displayStatus(String message, boolean canRetry) {
        list.setVisibility(View.GONE);
        status.setText(message);
        status.setVisibility(View.VISIBLE);
        retry.setVisibility(canRetry ? View.VISIBLE : View.GONE);
    }

    private void renderReadAll() {
        readAll.setText(markingAll ? "Đang đọc…" : "✓ đọc tất cả");
        readAll.setEnabled(!markingAll && hasUnread);
    }

    private void markAllRead() {
        if (markingAll || !NotificationDelivery.sameAccount(uid)) {
            return;
        }
        markingAll = true;
        renderReadAll();
        PetNotifications.markAllRead(this, uid, admin)
                .addOnCompleteListener(
                        task -> {
                            markingAll = false;
                            if (isFinishing()
                                    || isDestroyed()
                                    || !NotificationDelivery.sameAccount(uid)) {
                                return;
                            }
                            renderReadAll();
                            Toast.makeText(
                                            this,
                                            task.isSuccessful()
                                                    ? "Đã đọc tất cả thông báo."
                                                    : "Chưa đọc hết thông báo. Vui lòng thử lại.",
                                            Toast.LENGTH_SHORT)
                                    .show();
                        });
    }

    private void renderPhoneAction() {
        if (enablePhone == null || !NotificationDelivery.sameAccount(uid)) {
            return;
        }
        boolean enabled =
                NotificationDelivery.enabled(this, uid) && NotificationDelivery.phoneAllows(this);
        enablePhone.setVisibility(enabled ? View.GONE : View.VISIBLE);
    }

    private void enablePhoneNotifications() {
        if (!NotificationDelivery.sameAccount(uid)) {
            return;
        }
        if (!NotificationDelivery.enabled(this, uid)) {
            UserProfileStore.save(
                    this, uid, Collections.singletonMap(NotificationDelivery.SETTING, true));
        }
        if (NotificationDelivery.phoneAllows(this)) {
            NotificationDelivery.checkNow(this, uid, admin);
            renderPhoneAction();
        } else if (Build.VERSION.SDK_INT >= 33
                && NotificationDelivery.needsPermission(this)
                && (!NotificationDelivery.askedBefore(this)
                        || shouldShowRequestPermissionRationale(
                                Manifest.permission.POST_NOTIFICATIONS))) {
            NotificationDelivery.rememberRequest(this);
            phonePermission.launch(Manifest.permission.POST_NOTIFICATIONS);
        } else {
            startActivity(NotificationDelivery.settings(this));
        }
    }

    private void openNotice(DocumentSnapshot document, PetNotifications.Item item) {
        if (!NotificationDelivery.sameAccount(uid)) {
            return;
        }
        NotificationDelivery.markSeen(this, uid, admin, item.id);
        if (!item.read) {
            document.getReference().update("read", true);
        }
        if (PetNotifications.ANNOUNCEMENT.equals(item.kind)) {
            new MaterialAlertDialogBuilder(this)
                    .setTitle(item.title())
                    .setMessage(item.detail())
                    .setPositiveButton("Đóng", null)
                    .show();
        } else if (admin) {
            Intent care =
                    new Intent(this, AdminActivity.class)
                            .putExtra(AdminActivity.OPEN_CARE_QUEUE, true)
                            .putExtra(
                                    AdminPetCareFragment.SHOW_PICKUP_REQUESTS,
                                    PetNotifications.PICKUP_REQUESTED.equals(item.kind))
                            .addFlags(
                                    Intent.FLAG_ACTIVITY_CLEAR_TOP
                                            | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            startActivity(care);
        } else if (item.isOrder()) {
            OrderDetailActivity.open(this, item.relatedId, false);
        } else {
            openCare(item.relatedId);
        }
    }

    private void openCare(String recordId) {
        Context context = getApplicationContext();
        PetCareRepository.runLocal(
                () -> {
                    PetRecord record =
                            AppDatabase.getInstance(context)
                                    .petRecordDao()
                                    .getByCloudId(uid, recordId);
                    runOnUiThread(
                            () -> {
                                if (isFinishing()
                                        || isDestroyed()
                                        || !NotificationDelivery.sameAccount(uid)) {
                                    return;
                                }
                                if (record != null && record.syncStatus != PetRecord.CANCEL) {
                                    startActivity(
                                            new Intent(this, AddPetRecordActivity.class)
                                                    .putExtra("record_id", record.id));
                                } else {
                                    startActivity(
                                            new Intent(this, HomeActivity.class)
                                                    .putExtra(HomeActivity.OPEN_CARE, true)
                                                    .addFlags(
                                                            Intent.FLAG_ACTIVITY_CLEAR_TOP
                                                                    | Intent
                                                                            .FLAG_ACTIVITY_SINGLE_TOP));
                                }
                            });
                });
    }

    private final class NoticeRows extends RecyclerView.Adapter<NoticeRow> {

        private List<DocumentSnapshot> documents = Collections.emptyList();

        @NonNull
        @Override
        public NoticeRow onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            return new NoticeRow(
                    LayoutInflater.from(parent.getContext())
                            .inflate(R.layout.item_notification, parent, false));
        }

        @Override
        public void onBindViewHolder(@NonNull NoticeRow row, int position) {
            DocumentSnapshot document = documents.get(position);
            PetNotifications.Item item = PetNotifications.item(document);
            row.title.setText(item.title());
            row.detail.setText(item.detail());
            row.time.setText(
                    item.createdAt == null ? "" : dateFormat.format(item.createdAt.toDate()));
            row.newLabel.setVisibility(item.read ? View.GONE : View.VISIBLE);
            row.icon.setImageResource(
                    PetNotifications.ANNOUNCEMENT.equals(item.kind)
                            ? R.drawable.ic_pet_bell
                            : item.isOrder() ? R.drawable.ic_pet_order : R.drawable.ic_pet_care);
            row.card.setCardBackgroundColor(
                    ContextCompat.getColor(
                            NotificationInboxActivity.this,
                            item.read ? R.color.pet_surface : R.color.pet_surface_warm));
            row.card.setOnClickListener(view -> openNotice(document, item));
        }

        @Override
        public int getItemCount() {
            return documents.size();
        }
    }

    private static final class NoticeRow extends RecyclerView.ViewHolder {

        final MaterialCardView card;
        final TextView title, detail, time, newLabel;
        final ImageView icon;

        NoticeRow(View view) {
            super(view);
            card = (MaterialCardView) view;
            title = view.findViewById(R.id.tvNoticeTitle);
            detail = view.findViewById(R.id.tvNoticeDetail);
            time = view.findViewById(R.id.tvNoticeTime);
            newLabel = view.findViewById(R.id.tvNoticeNew);
            icon = view.findViewById(R.id.imgNoticeIcon);
        }
    }
}
