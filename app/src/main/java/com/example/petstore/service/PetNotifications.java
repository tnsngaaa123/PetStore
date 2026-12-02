package com.example.petstore.service;

import com.example.petstore.commerce.Commerce;
import com.example.petstore.utils.UserProfileStore;
import com.google.android.gms.tasks.Task;
import com.google.android.gms.tasks.Tasks;
import com.google.firebase.Timestamp;
import com.google.firebase.firestore.CollectionReference;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FieldValue;
import com.google.firebase.firestore.Query;
import com.google.firebase.firestore.Source;
import com.google.firebase.firestore.Transaction;
import com.google.firebase.firestore.WriteBatch;

import java.util.HashMap;
import java.util.Map;

public final class PetNotifications {

    public static final String CARE_CREATED = "care_created";
    public static final String CARE_ACCEPTED = "care_accepted";
    public static final String CARE_REJECTED = "care_rejected";
    public static final String CARE_COMPLETED = "care_completed";
    public static final String PICKUP_REQUESTED = "pickup_requested";
    public static final String PICKUP_APPROVED = "pickup_approved";
    public static final String PICKUP_DECLINED = "pickup_declined";
    public static final String ORDER_SHIPPING = "order_shipping";
    public static final String ORDER_DELIVERED = "order_delivered";
    public static final String ORDER_CANCELLED = "order_cancelled";
    public static final String ANNOUNCEMENT = "announcement";

    private PetNotifications() {}

    public static CollectionReference inbox(String uid, boolean admin) {
        return admin
                ? Commerce.db().collection("AdminNotifications")
                : UserProfileStore.document(uid).collection("Notifications");
    }

    public static Query recent(String uid, boolean admin) {
        return inbox(uid, admin).orderBy("createdAt", Query.Direction.DESCENDING).limit(100);
    }

    public static Task<Void> markAllRead(
            android.content.Context context, String uid, boolean admin) {
        if (!NotificationDelivery.sameAccount(uid)) {
            return Tasks.forException(new IllegalStateException("Phiên đăng nhập đã thay đổi."));
        }
        android.content.Context app = context.getApplicationContext();
        return inbox(uid, admin)
                .whereEqualTo("read", false)
                .get(Source.SERVER)
                .onSuccessTask(
                        snapshot -> {
                            Task<Void> result = Tasks.forResult(null);
                            java.util.List<DocumentSnapshot> documents = snapshot.getDocuments();
                            for (int start = 0; start < documents.size(); start += 400) {
                                java.util.List<DocumentSnapshot> page =
                                        new java.util.ArrayList<>(
                                                documents.subList(
                                                        start,
                                                        Math.min(start + 400, documents.size())));
                                result =
                                        result.onSuccessTask(
                                                ignored -> {
                                                    if (!NotificationDelivery.sameAccount(uid)) {
                                                        return Tasks.forException(
                                                                new IllegalStateException(
                                                                        "Phiên đăng nhập đã thay đổi."));
                                                    }
                                                    WriteBatch batch = Commerce.db().batch();
                                                    for (DocumentSnapshot item : page) {
                                                        batch.update(
                                                                item.getReference(), "read", true);
                                                    }
                                                    return batch.commit()
                                                            .addOnSuccessListener(
                                                                    done -> {
                                                                        java.util.ArrayList<String>
                                                                                ids =
                                                                                        new java
                                                                                                .util
                                                                                                .ArrayList<>();
                                                                        for (DocumentSnapshot item :
                                                                                page) {
                                                                            ids.add(item.getId());
                                                                        }
                                                                        NotificationDelivery
                                                                                .markSeen(
                                                                                        app, uid,
                                                                                        admin, ids);
                                                                    });
                                                });
                            }
                            return result;
                        });
    }

    public static void writeForUser(
            Transaction transaction,
            String uid,
            String kind,
            String relatedId,
            String subject,
            String requestId) {
        if (uid == null || uid.isEmpty()) {
            return;
        }
        write(transaction, inbox(uid, false), kind, relatedId, subject, requestId);
    }

    public static void writeForAdmins(
            Transaction transaction,
            String kind,
            String relatedId,
            String subject,
            String requestId) {
        write(transaction, inbox(null, true), kind, relatedId, subject, requestId);
    }

    private static void write(
            Transaction transaction,
            CollectionReference inbox,
            String kind,
            String relatedId,
            String subject,
            String requestId) {
        if (subject == null || subject.isEmpty() || subject.length() > 128) {
            return;
        }
        Map<String, Object> data = new HashMap<>();
        data.put("kind", kind);
        data.put("relatedId", relatedId);
        data.put("subject", subject);
        data.put("createdAt", FieldValue.serverTimestamp());
        data.put("read", false);
        String eventId = relatedId + ":" + kind + (requestId == null ? "" : ":" + requestId);
        transaction.set(inbox.document(eventId), data);
    }

    public static Item item(DocumentSnapshot document) {
        return new Item(
                document.getId(),
                Commerce.field(document, "kind"),
                Commerce.field(document, "relatedId"),
                Commerce.field(document, "subject"),
                document.getTimestamp("createdAt"),
                Boolean.TRUE.equals(document.getBoolean("read")),
                Commerce.field(document, "title"),
                Commerce.field(document, "body"));
    }

    public static final class Item {

        public final String id, kind, relatedId, subject;
        public final Timestamp createdAt;
        public final boolean read;
        private final String announcementTitle, announcementBody;

        Item(
                String id,
                String kind,
                String relatedId,
                String subject,
                Timestamp createdAt,
                boolean read) {
            this(id, kind, relatedId, subject, createdAt, read, "", "");
        }

        Item(
                String id,
                String kind,
                String relatedId,
                String subject,
                Timestamp createdAt,
                boolean read,
                String announcementTitle,
                String announcementBody) {
            this.id = id;
            this.kind = kind;
            this.relatedId = relatedId;
            this.subject = subject;
            this.createdAt = createdAt;
            this.read = read;
            this.announcementTitle = announcementTitle;
            this.announcementBody = announcementBody;
        }

        public boolean isOrder() {
            return ORDER_SHIPPING.equals(kind)
                    || ORDER_DELIVERED.equals(kind)
                    || ORDER_CANCELLED.equals(kind);
        }

        public String title() {
            if (ANNOUNCEMENT.equals(kind) && !announcementTitle.isEmpty()) {
                return announcementTitle;
            }
            switch (kind) {
                case CARE_CREATED:
                    return "Hồ sơ chăm sóc mới";
                case CARE_ACCEPTED:
                    return "Đã tiếp nhận thú cưng";
                case CARE_REJECTED:
                    return "Hồ sơ chăm sóc bị từ chối";
                case CARE_COMPLETED:
                    return "Đã hoàn tất chăm sóc";
                case PICKUP_REQUESTED:
                    return "Yêu cầu đón về sớm";
                case PICKUP_APPROVED:
                    return "Admin đã duyệt đón sớm";
                case PICKUP_DECLINED:
                    return "Admin đã từ chối đón sớm";
                case ORDER_SHIPPING:
                    return "Đơn hàng đang vận chuyển";
                case ORDER_DELIVERED:
                    return "Đơn hàng thành công";
                case ORDER_CANCELLED:
                    return "Đơn hàng đã hủy";
                default:
                    return "Cập nhật từ PetStore";
            }
        }

        public String detail() {
            if (ANNOUNCEMENT.equals(kind)) {
                return announcementBody;
            }
            if (isOrder()) {
                return "Đơn #" + subject.substring(0, Math.min(8, subject.length()));
            }
            return subject;
        }
    }
}
