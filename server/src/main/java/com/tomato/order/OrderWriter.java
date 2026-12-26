package com.tomato.order;

import java.util.UUID;

public interface OrderWriter {
    void insertOrder(OrderRecord order);

    int updateStatus(UUID orderId, OrderStatus expectedFrom, OrderStatus targetTo);

    int markPaid(UUID orderId);

    void insertEvent(UUID orderId, String type, String detailJson);
}
