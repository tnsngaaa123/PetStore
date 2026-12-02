package com.example.petstore.admin;

import android.os.Bundle;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.example.petstore.R;
import com.example.petstore.commerce.Commerce;
import com.example.petstore.service.NotificationDelivery;
import com.example.petstore.utils.AccountRouter;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.textfield.TextInputLayout;
import com.google.firebase.Timestamp;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.firestore.DocumentReference;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FieldValue;
import com.google.firebase.firestore.ListenerRegistration;
import com.google.firebase.firestore.MetadataChanges;
import com.google.firebase.firestore.Query;

import java.text.DateFormat;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

public class AdminAnnouncementsActivity extends AppCompatActivity {

    private EditText title, body;
    private TextInputLayout titleField, bodyField;
    private TextView status, empty;
    private MaterialButton submit;
    private LinearLayout history;
    private String uid, pendingId;
    private boolean verified;
    private ListenerRegistration historyListener, pendingListener;
    private final DateFormat dates =
            DateFormat.getDateTimeInstance(
                    DateFormat.SHORT, DateFormat.SHORT, Locale.forLanguageTag("vi-VN"));

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_admin_announcements);
        FirebaseUser account = FirebaseAuth.getInstance().getCurrentUser();
        uid = state == null ? (account == null ? null : account.getUid()) : state.getString("uid");
        pendingId = state == null ? null : state.getString("pending_id");
        title = findViewById(R.id.edtAnnouncementTitle);
        body = findViewById(R.id.edtAnnouncementBody);
        titleField = findViewById(R.id.tilAnnouncementTitle);
        bodyField = findViewById(R.id.tilAnnouncementBody);
        status = findViewById(R.id.tvAnnouncementStatus);
        empty = findViewById(R.id.tvAnnouncementsEmpty);
        history = findViewById(R.id.announcementHistory);
        submit = findViewById(R.id.btnPreviewAnnouncement);
        findViewById(R.id.btnBackAnnouncements).setOnClickListener(v -> finish());
        submit.setOnClickListener(v -> preview());
        renderControls();
    }

    @Override
    protected void onStart() {
        super.onStart();
        FirebaseUser account = FirebaseAuth.getInstance().getCurrentUser();
        if (!NotificationDelivery.sameAccount(uid) || account == null) {
            AccountRouter.returnToLogin(this);
            return;
        }
        AccountRouter.fetchRole(this, account)
                .addOnSuccessListener(
                        this,
                        role -> {
                            if (!NotificationDelivery.sameAccount(uid) || isFinishing()) {
                                return;
                            }
                            if (!"admin".equals(role)) {
                                Toast.makeText(
                                                this,
                                                "Tài khoản không có quyền gửi thông báo.",
                                                Toast.LENGTH_LONG)
                                        .show();
                                finish();
                                return;
                            }
                            verified = true;
                            status.setVisibility(pendingId == null ? View.GONE : View.VISIBLE);
                            renderControls();
                            observeHistory();
                            observePending();
                        })
                .addOnFailureListener(
                        this,
                        error -> {
                            Toast.makeText(
                                            this,
                                            "Cần kết nối để xác minh quyền quản trị.",
                                            Toast.LENGTH_LONG)
                                    .show();
                            finish();
                        });
    }

    @Override
    protected void onStop() {
        verified = false;
        if (historyListener != null) {
            historyListener.remove();
        }
        if (pendingListener != null) {
            pendingListener.remove();
        }
        historyListener = null;
        pendingListener = null;
        super.onStop();
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        out.putString("uid", uid);
        out.putString("pending_id", pendingId);
        super.onSaveInstanceState(out);
    }

    private void renderControls() {
        boolean ready = verified && pendingId == null;
        submit.setEnabled(ready);
        title.setEnabled(ready);
        body.setEnabled(ready);
        findViewById(R.id.announcementProgress)
                .setVisibility(pendingId == null ? View.GONE : View.VISIBLE);
        if (pendingId != null) {
            status.setText("Đang tạo thông báo…");
            status.setVisibility(View.VISIBLE);
        }
    }

    private void preview() {
        if (!verified || pendingId != null || !NotificationDelivery.sameAccount(uid)) {
            return;
        }
        String heading = title.getText().toString().trim();
        String message = body.getText().toString().trim();
        titleField.setError(heading.isEmpty() ? "Nhập tiêu đề thông báo" : null);
        bodyField.setError(message.isEmpty() ? "Nhập nội dung thông báo" : null);
        if (heading.isEmpty() || message.isEmpty()) {
            return;
        }
        new MaterialAlertDialogBuilder(this)
                .setTitle("Gửi tới toàn bộ khách hàng?")
                .setMessage(heading + "\n\n" + message)
                .setNegativeButton("Quay lại", null)
                .setPositiveButton("Gửi thông báo", (dialog, which) -> publish(heading, message))
                .show();
    }

    private void publish(String heading, String message) {
        if (!verified || pendingId != null || !NotificationDelivery.sameAccount(uid)) {
            return;
        }
        DocumentReference reference = Commerce.db().collection("Announcements").document();
        pendingId = reference.getId();
        renderControls();
        Map<String, Object> data = new HashMap<>();
        data.put("title", heading);
        data.put("body", message);
        data.put("createdBy", uid);
        data.put("createdAt", FieldValue.serverTimestamp());
        data.put("status", "queued");
        reference
                .set(data)
                .addOnFailureListener(
                        this,
                        error -> {
                            if (verified
                                    && NotificationDelivery.sameAccount(uid)
                                    && reference.getId().equals(pendingId)) {
                                endPending(false);
                            }
                        });
        observePending();
    }

    private void observePending() {
        if (pendingId == null || !verified) {
            return;
        }
        if (pendingListener != null) {
            pendingListener.remove();
        }
        String expected = pendingId;
        pendingListener =
                Commerce.db()
                        .collection("Announcements")
                        .document(expected)
                        .addSnapshotListener(
                                MetadataChanges.INCLUDE,
                                (snapshot, error) -> {
                                    if (!verified
                                            || !expected.equals(pendingId)
                                            || !NotificationDelivery.sameAccount(uid)) {
                                        return;
                                    }
                                    if (error != null) {
                                        endPending(false);
                                    } else if (snapshot != null
                                            && !snapshot.getMetadata().isFromCache()
                                            && !snapshot.getMetadata().hasPendingWrites()) {
                                        endPending(snapshot.exists());
                                    }
                                });
    }

    private void endPending(boolean success) {
        if (pendingListener != null) {
            pendingListener.remove();
        }
        pendingListener = null;
        pendingId = null;
        if (success) {
            title.setText("");
            body.setText("");
        }
        status.setText(
                success
                        ? "Đã tạo thông báo. Bạn có thể theo dõi tiến trình bên dưới."
                        : "Chưa tạo được thông báo. Kiểm tra kết nối và thử lại.");
        status.setVisibility(View.VISIBLE);
        renderControls();
    }

    private void observeHistory() {
        historyListener =
                Commerce.db()
                        .collection("Announcements")
                        .orderBy("createdAt", Query.Direction.DESCENDING)
                        .limit(25)
                        .addSnapshotListener(
                                (snapshot, error) -> {
                                    if (!verified || !NotificationDelivery.sameAccount(uid)) {
                                        return;
                                    }
                                    if (error != null) {
                                        empty.setText("Chưa tải được danh sách thông báo.");
                                        empty.setVisibility(View.VISIBLE);
                                        return;
                                    }
                                    if (snapshot == null) {
                                        return;
                                    }
                                    history.removeAllViews();
                                    empty.setText("Chưa có thông báo nào.");
                                    empty.setVisibility(
                                            snapshot.isEmpty() ? View.VISIBLE : View.GONE);
                                    for (DocumentSnapshot document : snapshot) {
                                        addHistory(document);
                                    }
                                });
    }

    private void addHistory(DocumentSnapshot document) {
        View row = getLayoutInflater().inflate(R.layout.item_admin_announcement, history, false);
        String heading = Commerce.field(document, "title"),
                message = Commerce.field(document, "body");
        ((TextView) row.findViewById(R.id.tvAnnouncementItemTitle)).setText(heading);
        ((TextView) row.findViewById(R.id.tvAnnouncementItemBody)).setText(message);
        Timestamp timestamp = document.getTimestamp("createdAt");
        ((TextView) row.findViewById(R.id.tvAnnouncementItemTime))
                .setText(timestamp == null ? "" : dates.format(timestamp.toDate()));
        Long recipients = document.getLong("recipientCount");
        long count = recipients == null ? 0 : recipients;
        String state = Commerce.field(document, "status");
        String label =
                "sent".equals(state)
                        ? "Đã đưa vào hộp thư " + count + " khách hàng"
                        : "sending".equals(state)
                                ? "Đang gửi · " + count + " khách hàng"
                                : "cancelled".equals(state) ? "Đã dừng gửi" : "Đang chờ gửi";
        ((TextView) row.findViewById(R.id.tvAnnouncementItemStatus)).setText(label);
        row.setOnClickListener(
                v ->
                        new MaterialAlertDialogBuilder(this)
                                .setTitle(heading)
                                .setMessage(message)
                                .setPositiveButton("Đóng", null)
                                .show());
        history.addView(row);
    }
}
