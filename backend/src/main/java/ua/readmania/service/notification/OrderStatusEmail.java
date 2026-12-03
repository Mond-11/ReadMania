package ua.readmania.service.notification;

import java.util.Map;
import ua.readmania.domain.order.Order;
import ua.readmania.domain.order.OrderStatus;
import ua.readmania.domain.order.PaymentMethod;

/**
 * Text of the «order status changed» email (M3, steps 5 and 7, 7.2.2.4, 7.2.2.10).
 * Status names are the same as in the UI (frontend labels.js, ORDER_STATUS), not the API enum values.
 * Shared by the SMTP and the logging implementations so both send the same text.
 */
final class OrderStatusEmail {

    private static final Map<OrderStatus, String> STATUS_LABELS = Map.of(
            OrderStatus.AWAITING_PAYMENT, "Очікує оплати",
            OrderStatus.PAID, "Оплачено",
            OrderStatus.DELIVERED, "Доставлено",
            OrderStatus.CANCELLED, "Скасовано"
    );

    private OrderStatusEmail() {
    }

    static String statusLabel(OrderStatus status) {
        return STATUS_LABELS.getOrDefault(status, String.valueOf(status));
    }

    static String subject(Order order) {
        return "Замовлення №" + order.getId() + ": статус «" + statusLabel(order.getStatus()) + "»";
    }

    static String body(Order order) {
        StringBuilder body = new StringBuilder("Шановний клієнте, статус вашого замовлення №")
                .append(order.getId())
                .append(" змінено на «")
                .append(statusLabel(order.getStatus()))
                .append("».");

        if (order.getStatus() == OrderStatus.CANCELLED) {
            if (order.getPointsUsed() > 0) {
                body.append(" Використані бонусні бали повернуто на ваш рахунок.");
            }
            // SRS, section 6: money for a paid order cancelled by the Manager is refunded outside the web app (7.2.2.10).
            if (order.getPaymentMethod() == PaymentMethod.TRANSFER) {
                body.append(" Якщо ви вже оплатили замовлення переказом, кошти буде повернено переказом на вашу картку.");
            }
        }
        return body.toString();
    }
}
