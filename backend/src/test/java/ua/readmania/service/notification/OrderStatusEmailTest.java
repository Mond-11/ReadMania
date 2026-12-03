package ua.readmania.service.notification;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import ua.readmania.domain.order.Order;
import ua.readmania.domain.order.OrderStatus;
import ua.readmania.domain.order.OrderType;
import ua.readmania.domain.order.PaymentMethod;

class OrderStatusEmailTest {

    private static Order order(OrderStatus status, PaymentMethod paymentMethod, int pointsUsed) {
        Order order = new Order(null, OrderType.REGULAR, paymentMethod, new BigDecimal("500.00"), BigDecimal.ZERO, pointsUsed);
        order.setId(18L);
        order.setStatus(status);
        return order;
    }

    @Test
    @DisplayName("M3: лист показує статус українською, як в інтерфейсі, а не значення enum")
    void usesUiStatusName() {
        Order paid = order(OrderStatus.PAID, PaymentMethod.TRANSFER, 0);

        assertEquals("Замовлення №18: статус «Оплачено»", OrderStatusEmail.subject(paid));
        assertEquals("Шановний клієнте, статус вашого замовлення №18 змінено на «Оплачено».", OrderStatusEmail.body(paid));
    }

    @Test
    @DisplayName("M3 7.2.2.10: лист про скасування замовлення з переказом повідомляє про повернення коштів і балів")
    void cancelledTransferMentionsRefund() {
        String body = OrderStatusEmail.body(order(OrderStatus.CANCELLED, PaymentMethod.TRANSFER, 10));

        assertTrue(body.contains("«Скасовано»"));
        assertTrue(body.contains("бонусні бали повернуто"));
        assertTrue(body.contains("кошти буде повернено"));
    }

    @Test
    @DisplayName("M3 7.2.2.4: за оплати під час отримання й без балів лист не згадує повернення")
    void cancelledOnDeliveryWithoutPointsHasNoRefund() {
        String body = OrderStatusEmail.body(order(OrderStatus.CANCELLED, PaymentMethod.ON_DELIVERY, 0));

        assertFalse(body.contains("повернено"));
        assertFalse(body.contains("повернуто"));
    }
}
