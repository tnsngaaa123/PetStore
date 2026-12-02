package com.example.petstore.service;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

public final class PushMessage {

    private static final long MAX_AGE = 24 * 60 * 60 * 1000L;
    private static final Set<String> ADMIN_KINDS =
            new HashSet<>(Arrays.asList("care_created", "pickup_requested"));
    private static final Set<String> USER_KINDS =
            new HashSet<>(
                    Arrays.asList(
                            "care_accepted",
                            "care_rejected",
                            "care_completed",
                            "pickup_approved",
                            "pickup_declined",
                            "order_shipping",
                            "order_delivered",
                            "order_cancelled",
                            "announcement"));
    public final String uid, eventId, kind, relatedId, subject;
    public final boolean admin;
    public final long createdAt;
    public final String title, body;

    private PushMessage(Map<String, String> data, boolean admin, long createdAt) {
        this.uid = data.get("uid");
        this.eventId = data.get("eventId");
        this.kind = data.get("kind");
        this.relatedId = data.get("relatedId");
        this.subject = data.get("subject");
        this.admin = admin;
        this.createdAt = createdAt;
        this.title = data.getOrDefault("title", "");
        this.body = data.getOrDefault("body", "");
    }

    public static PushMessage parse(Map<String, String> data, long now) {
        if (data == null
                || !bounded(data.get("uid"), 128)
                || !bounded(data.get("subject"), 128)
                || !bounded(data.get("eventId"), 512)) {
            return null;
        }
        String role = data.get("admin"), kind = data.get("kind"), relatedId = data.get("relatedId");
        if (!"true".equals(role) && !"false".equals(role)) {
            return null;
        }
        boolean admin = "true".equals(role);
        if (!(admin ? ADMIN_KINDS : USER_KINDS).contains(kind)
                || relatedId == null
                || !relatedId.matches("[A-Za-z0-9_-]{1,128}")) {
            return null;
        }
        String prefix = relatedId + ":" + kind;
        String eventId = data.get("eventId");
        if (!eventId.equals(prefix) && !eventId.startsWith(prefix + ":")) {
            return null;
        }
        if ("announcement".equals(kind)
                && (!bounded(data.get("title"), 80) || !bounded(data.get("body"), 500))) {
            return null;
        }
        long createdAt;
        try {
            createdAt = Long.parseLong(data.get("createdAt"));
        } catch (NumberFormatException error) {
            return null;
        }
        if (createdAt <= 0 || createdAt > now + 5 * 60 * 1000L || createdAt < now - MAX_AGE) {
            return null;
        }
        return new PushMessage(data, admin, createdAt);
    }

    private static boolean bounded(String value, int limit) {
        return value != null && !value.trim().isEmpty() && value.length() <= limit;
    }
}
