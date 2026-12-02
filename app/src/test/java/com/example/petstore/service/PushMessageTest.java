package com.example.petstore.service;

import static org.junit.Assert.*;

import org.junit.Test;

import java.util.HashMap;
import java.util.Map;

public class PushMessageTest {

    private static final long NOW = 1800000000000L;

    private Map<String, String> data(String kind, boolean admin) {
        Map<String, String> data = new HashMap<>();
        data.put("uid", "user-a");
        data.put("admin", String.valueOf(admin));
        data.put("kind", kind);
        data.put("relatedId", "order-a");
        data.put("eventId", "order-a:" + kind);
        data.put("subject", "Miu");
        data.put("createdAt", String.valueOf(NOW));
        return data;
    }

    @Test
    public void acceptsUserOrderNotice() {
        PushMessage message = PushMessage.parse(data("order_shipping", false), NOW);
        assertNotNull(message);
        assertFalse(message.admin);
        assertEquals("user-a", message.uid);
    }

    @Test
    public void acceptsAdminPickupRequestWithRequestId() {
        Map<String, String> payload = data("pickup_requested", true);
        payload.put("eventId", "order-a:pickup_requested:request-a");
        assertNotNull(PushMessage.parse(payload, NOW));
    }

    @Test
    public void rejectsWrongAudienceAndUnknownKinds() {
        assertNull(PushMessage.parse(data("care_created", false), NOW));
        assertNull(PushMessage.parse(data("order_cancelled", true), NOW));
        assertNull(PushMessage.parse(data("unknown", false), NOW));
    }

    @Test
    public void rejectsMissingOrMalformedFields() {
        assertNull(PushMessage.parse(null, NOW));
        Map<String, String> payload = data("order_cancelled", false);
        payload.remove("createdAt");
        assertNull(PushMessage.parse(payload, NOW));
        payload.put("createdAt", "invalid");
        assertNull(PushMessage.parse(payload, NOW));
        payload = data("order_cancelled", false);
        payload.put("eventId", "another-order:order_cancelled");
        assertNull(PushMessage.parse(payload, NOW));
    }

    @Test
    public void rejectsExpiredOrFutureEvents() {
        Map<String, String> payload = data("care_completed", false);
        payload.put("createdAt", String.valueOf(NOW - 86400001L));
        assertNull(PushMessage.parse(payload, NOW));
        payload.put("createdAt", String.valueOf(NOW + 300001L));
        assertNull(PushMessage.parse(payload, NOW));
    }

    @Test
    public void acceptsPromotionsWithBoundedTitleAndBody() {
        Map<String, String> payload = data("announcement", false);
        assertNull(PushMessage.parse(payload, NOW));
        payload.put("title", "Khuyến mãi cuối tuần");
        payload.put("body", "Ưu đãi thức ăn cho thú cưng.");
        PushMessage message = PushMessage.parse(payload, NOW);
        assertNotNull(message);
        assertEquals(payload.get("body"), message.body);
        payload.put("body", new String(new char[501]).replace('\0', 'x'));
        assertNull(PushMessage.parse(payload, NOW));
    }
}
