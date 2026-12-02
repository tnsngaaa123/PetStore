package com.example.petstore.commerce;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

public class OrderStatusTest {

    @Test
    public void keepsLegacyStorageCompatibleWithCurrentLabels() {
        assertEquals("Đang chờ tiếp nhận", OrderStatus.normalize("Chờ duyệt"));
        assertEquals("Đang vận chuyển", OrderStatus.normalize("Đang giao"));
        assertEquals("Đã giao", OrderStatus.normalize("Thành công"));
        assertEquals("Đã hủy", OrderStatus.normalize("Đã huỷ"));
        assertEquals("Chờ duyệt", OrderStatus.label(OrderStatus.PENDING));
        assertEquals("Đang giao", OrderStatus.label(OrderStatus.SHIPPING));
        assertEquals("Thành công", OrderStatus.label(OrderStatus.DELIVERED));
        assertEquals("Đã hủy", OrderStatus.label(OrderStatus.CANCELLED));
    }

    @Test
    public void onlyPendingAndShippingCanAdvance() {
        assertEquals(OrderStatus.SHIPPING, OrderStatus.next("Chờ duyệt"));
        assertEquals(OrderStatus.DELIVERED, OrderStatus.next("Đang giao"));
        assertNull(OrderStatus.next(OrderStatus.DELIVERED));
        assertNull(OrderStatus.next(OrderStatus.CANCELLED));
        assertNull(OrderStatus.next("Trạng thái khác"));
    }

    @Test
    public void neverLabelsUnknownOrMissingStatusAsPending() {
        assertEquals("Chưa rõ trạng thái", OrderStatus.label(null));
        assertEquals("Chưa rõ trạng thái", OrderStatus.label("  "));
        assertEquals("Cần đối soát", OrderStatus.label("Cần đối soát"));
        assertNull(OrderStatus.next(null));
    }
}
