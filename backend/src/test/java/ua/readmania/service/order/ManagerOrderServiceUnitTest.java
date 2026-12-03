package ua.readmania.service.order;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import ua.readmania.common.BusinessRuleException;
import ua.readmania.common.NotFoundException;
import ua.readmania.common.OrderStatusConflictException;
import ua.readmania.domain.catalog.Book;
import ua.readmania.domain.catalog.BookRepository;
import ua.readmania.domain.challenge.Challenge;
import ua.readmania.domain.challenge.ChallengeCompletion;
import ua.readmania.domain.challenge.ChallengeCompletionRepository;
import ua.readmania.domain.challenge.ChallengeRepository;
import ua.readmania.domain.challenge.ChallengeStatus;
import ua.readmania.domain.gift.GiftLog;
import ua.readmania.domain.gift.GiftLogRepository;
import ua.readmania.domain.institution.Institution;
import ua.readmania.domain.loyalty.BonusTransaction;
import ua.readmania.domain.loyalty.BonusTransactionRepository;
import ua.readmania.domain.loyalty.BonusTransactionType;
import ua.readmania.domain.loyalty.RatingRepository;
import ua.readmania.domain.order.Order;
import ua.readmania.domain.order.OrderItem;
import ua.readmania.domain.order.OrderItemRepository;
import ua.readmania.domain.order.OrderRepository;
import ua.readmania.domain.order.OrderStatus;
import ua.readmania.domain.order.OrderStatusHistory;
import ua.readmania.domain.order.OrderStatusHistoryRepository;
import ua.readmania.domain.order.OrderType;
import ua.readmania.domain.order.PaymentMethod;
import ua.readmania.domain.user.User;
import ua.readmania.domain.user.UserRepository;
import ua.readmania.dto.order.OrderDetailsResponse;
import ua.readmania.dto.order.OrderSummaryResponse;
import ua.readmania.dto.order.UpdateOrderStatusRequest;
import ua.readmania.service.notification.NotificationService;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("ManagerOrderServiceUnitTest - Модульні тести критичного ВВ M3")
class ManagerOrderServiceUnitTest {

    @Mock private OrderRepository orderRepository;
    @Mock private OrderItemRepository orderItemRepository;
    @Mock private OrderStatusHistoryRepository orderStatusHistoryRepository;
    @Mock private BookRepository bookRepository;
    @Mock private UserRepository userRepository;
    @Mock private BonusTransactionRepository bonusTransactionRepository;
    @Mock private ChallengeRepository challengeRepository;
    @Mock private ChallengeCompletionRepository challengeCompletionRepository;
    @Mock private GiftLogRepository giftLogRepository;
    @Mock private RatingRepository ratingRepository;
    @Mock private NotificationService notificationService;

    @InjectMocks
    private ManagerOrderService managerOrderService;

    // --- getOrders ---

    @Test
    @DisplayName("getOrders: unpaidOverdue=true викликає вибірку прострочених >7 днів")
    void getOrders_unpaidOverdue_usesOverdueQuery() {
        Pageable pageable = PageRequest.of(0, 10);
        Order order = createOrder(1L, OrderType.REGULAR, OrderStatus.AWAITING_PAYMENT, PaymentMethod.TRANSFER, new BigDecimal("200.00"), 0);
        when(orderRepository.findUnpaidOrdersOlderThanPaged(any(Instant.class), eq(pageable)))
            .thenReturn(new PageImpl<>(List.of(order)));

        Page<OrderSummaryResponse> result = managerOrderService.getOrders(null, true, false, pageable);

        assertThat(result.getTotalElements()).isEqualTo(1);
        verify(orderRepository).findUnpaidOrdersOlderThanPaged(any(Instant.class), eq(pageable));
    }

    @Test
    @DisplayName("getOrders: archived=true викликає вибірку архівних >3 років")
    void getOrders_archived_usesArchivedQuery() {
        Pageable pageable = PageRequest.of(0, 10);
        when(orderRepository.findArchivedOrdersOlderThanPaged(any(Instant.class), eq(pageable)))
            .thenReturn(Page.empty());

        Page<OrderSummaryResponse> result = managerOrderService.getOrders(null, false, true, pageable);

        assertThat(result).isEmpty();
        verify(orderRepository).findArchivedOrdersOlderThanPaged(any(Instant.class), eq(pageable));
    }

    @Test
    @DisplayName("getOrders: фільтр за статусом PAID")
    void getOrders_byStatus_usesStatusQuery() {
        Pageable pageable = PageRequest.of(0, 10);
        when(orderRepository.findByStatusOrderByCreatedAtDesc(OrderStatus.PAID, pageable))
            .thenReturn(Page.empty());

        managerOrderService.getOrders(OrderStatus.PAID, null, null, pageable);

        verify(orderRepository).findByStatusOrderByCreatedAtDesc(OrderStatus.PAID, pageable);
    }

    @Test
    @DisplayName("getOrders: без фільтрів повертає всі замовлення")
    void getOrders_noFilters_usesFindAll() {
        Pageable pageable = PageRequest.of(0, 10);
        when(orderRepository.findAllByOrderByCreatedAtDesc(pageable)).thenReturn(Page.empty());

        managerOrderService.getOrders(null, null, null, pageable);

        verify(orderRepository).findAllByOrderByCreatedAtDesc(pageable);
    }

    // --- getOrderById ---

    @Test
    @DisplayName("getOrderById: неіснуюче замовлення кидає NotFoundException")
    void getOrderById_notFound_throwsNotFound() {
        when(orderRepository.findWithDetailsById(999L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> managerOrderService.getOrderById(999L))
            .isInstanceOf(NotFoundException.class);
    }

    @Test
    @DisplayName("getOrderById: знеособлене замовлення (user=null) повертає деталі без помилки")
    void getOrderById_anonymizedUser_returnsDetails() {
        Order order = createOrder(10L, OrderType.REGULAR, OrderStatus.DELIVERED, PaymentMethod.TRANSFER, new BigDecimal("300.00"), 0);
        order.setUser(null);
        when(orderRepository.findWithDetailsById(10L)).thenReturn(Optional.of(order));
        when(orderStatusHistoryRepository.findByOrderIdOrderByChangedAtAsc(10L)).thenReturn(List.of());

        OrderDetailsResponse response = managerOrderService.getOrderById(10L);

        assertThat(response).isNotNull();
        verify(ratingRepository, never()).findByUserIdAndBookIdIn(any(), any());
    }

    // --- updateOrderStatus: коректні переходи та граничні значення ---

    @Test
    @DisplayName("updateOrderStatus (7.2.1): AWAITING_PAYMENT -> PAID для TRANSFER")
    void updateOrderStatus_awaitingToPaid_transfer_succeeds() {
        Order order = createOrder(1L, OrderType.REGULAR, OrderStatus.AWAITING_PAYMENT, PaymentMethod.TRANSFER, new BigDecimal("350.00"), 0);
        when(orderRepository.findWithDetailsById(1L)).thenReturn(Optional.of(order));
        when(orderRepository.saveAndFlush(order)).thenReturn(order);
        when(orderStatusHistoryRepository.findByOrderIdOrderByChangedAtAsc(1L)).thenReturn(List.of());

        UpdateOrderStatusRequest req = new UpdateOrderStatusRequest(OrderStatus.AWAITING_PAYMENT, OrderStatus.PAID, "Оплату підтверджено");
        managerOrderService.updateOrderStatus(1L, req, null);

        assertThat(order.getStatus()).isEqualTo(OrderStatus.PAID);
        verify(orderStatusHistoryRepository).save(any(OrderStatusHistory.class));
        verify(notificationService).sendOrderStatusChanged(order);
    }

    @Test
    @DisplayName("updateOrderStatus (7.2.2.3 + межа балів): AWAITING_PAYMENT -> DELIVERED для ON_DELIVERY, itemsTotal=99.99 -> 0 балів")
    void updateOrderStatus_awaitingToDelivered_onDelivery_below100_noBonus() {
        User customer = mockUser(10L, 0);
        Order order = createOrder(2L, OrderType.REGULAR, OrderStatus.AWAITING_PAYMENT, PaymentMethod.ON_DELIVERY, new BigDecimal("99.99"), 0);
        order.setUser(customer);

        when(orderRepository.findWithDetailsById(2L)).thenReturn(Optional.of(order));
        when(challengeRepository.findByStatus(ChallengeStatus.ACTIVE)).thenReturn(List.of());
        when(orderRepository.saveAndFlush(order)).thenReturn(order);
        when(orderStatusHistoryRepository.findByOrderIdOrderByChangedAtAsc(2L)).thenReturn(List.of());

        managerOrderService.updateOrderStatus(2L, new UpdateOrderStatusRequest(null, OrderStatus.DELIVERED, null), null);

        assertThat(order.getStatus()).isEqualTo(OrderStatus.DELIVERED);
        assertThat(order.getDeliveredAt()).isNotNull();
        verify(bonusTransactionRepository, never()).save(any(BonusTransaction.class));
    }

    @Test
    @DisplayName("updateOrderStatus (7.2.2.5 + C7 + C8): PAID -> DELIVERED для GIFT нараховує бали, виконує виклик і пише GiftLog")
    void updateOrderStatus_paidToDelivered_gift_awardsBonusCompletesChallengeAndLogsGift() {
        User customer = mockUser(10L, 5);
        Institution institution = mock(Institution.class);
        OrderItem item = mockOrderItem(null, "Кобзар", 2);

        Order order = createOrder(3L, OrderType.GIFT, OrderStatus.PAID, PaymentMethod.TRANSFER, new BigDecimal("100.00"), 0);
        order.setUser(customer);
        order.setInstitution(institution);
        order.setInstitutionName("Дитячий будинок №1");
        order.setItems(List.of(item));

        Challenge challenge = mock(Challenge.class);
        when(challenge.getId()).thenReturn(7L);
        when(challenge.getDeadline()).thenReturn(Instant.now().plus(10, ChronoUnit.DAYS));
        when(challenge.getCreatedAt()).thenReturn(Instant.now().minus(5, ChronoUnit.DAYS));
        when(challenge.getGenre()).thenReturn(null);
        when(challenge.getRequiredBooks()).thenReturn(2);
        when(challenge.getRewardPoints()).thenReturn(50);

        when(orderRepository.findWithDetailsById(3L)).thenReturn(Optional.of(order));
        when(bonusTransactionRepository.findByOrderIdAndType(3L, BonusTransactionType.ORDER_REWARD)).thenReturn(Optional.empty());
        when(challengeRepository.findByStatus(ChallengeStatus.ACTIVE)).thenReturn(List.of(challenge));
        when(challengeCompletionRepository.existsByUserIdAndChallengeId(10L, 7L)).thenReturn(false);
        when(orderItemRepository.countDeliveredBooksForChallenge(eq(10L), any(), any(), eq(null))).thenReturn(2);
        when(orderRepository.saveAndFlush(order)).thenReturn(order);
        when(orderStatusHistoryRepository.findByOrderIdOrderByChangedAtAsc(3L)).thenReturn(List.of());

        managerOrderService.updateOrderStatus(3L, new UpdateOrderStatusRequest(OrderStatus.PAID, OrderStatus.DELIVERED, null), null);

        assertThat(order.getStatus()).isEqualTo(OrderStatus.DELIVERED);
        verify(challengeCompletionRepository).save(any(ChallengeCompletion.class));
        verify(giftLogRepository).save(any(GiftLog.class));
        verify(customer).setBonusBalance(6);  // +1 бал за 100.00 грн
        verify(customer).setBonusBalance(56); // +50 балів за виклик
    }

    @Test
    @DisplayName("updateOrderStatus (7.2.2.4 / 7.2.2.10): CANCELLED повертає залишки книг і бонусні бали")
    void updateOrderStatus_toCancelled_restoresStockAndRefundsPoints() {
        User customer = mockUser(10L, 20);
        Book book = mock(Book.class);
        when(book.getStock()).thenReturn(5);
        OrderItem item = mockOrderItem(book, "1984", 3);

        Order order = createOrder(4L, OrderType.REGULAR, OrderStatus.AWAITING_PAYMENT, PaymentMethod.ON_DELIVERY, new BigDecimal("600.00"), 10);
        order.setUser(customer);
        order.setItems(List.of(item));

        when(orderRepository.findWithDetailsById(4L)).thenReturn(Optional.of(order));
        when(orderRepository.saveAndFlush(order)).thenReturn(order);
        when(orderStatusHistoryRepository.findByOrderIdOrderByChangedAtAsc(4L)).thenReturn(List.of());

        managerOrderService.updateOrderStatus(4L, new UpdateOrderStatusRequest(null, OrderStatus.CANCELLED, "Відмова"), null);

        assertThat(order.getStatus()).isEqualTo(OrderStatus.CANCELLED);
        verify(book).setStock(8);
        verify(bookRepository).save(book);
        verify(customer).setBonusBalance(30);
        verify(bonusTransactionRepository).save(any(BonusTransaction.class));
    }

    // --- updateOrderStatus: некоректні дані та конфлікти ---

    @Test
    @DisplayName("updateOrderStatus (7.2.2.8): невідповідність expectedStatus кидає OrderStatusConflictException")
    void updateOrderStatus_expectedStatusMismatch_throwsConflict() {
        Order order = createOrder(5L, OrderType.REGULAR, OrderStatus.PAID, PaymentMethod.TRANSFER, new BigDecimal("300.00"), 0);
        when(orderRepository.findWithDetailsById(5L)).thenReturn(Optional.of(order));

        UpdateOrderStatusRequest req = new UpdateOrderStatusRequest(OrderStatus.AWAITING_PAYMENT, OrderStatus.PAID, null);

        assertThatThrownBy(() -> managerOrderService.updateOrderStatus(5L, req, null))
            .isInstanceOf(OrderStatusConflictException.class);
    }

    @Test
    @DisplayName("updateOrderStatus: зміна фінального статусу DELIVERED заборонена (409)")
    void updateOrderStatus_fromFinalStatus_throwsConflict() {
        Order order = createOrder(6L, OrderType.REGULAR, OrderStatus.DELIVERED, PaymentMethod.TRANSFER, new BigDecimal("300.00"), 0);
        when(orderRepository.findWithDetailsById(6L)).thenReturn(Optional.of(order));

        assertThatThrownBy(() -> managerOrderService.updateOrderStatus(6L, new UpdateOrderStatusRequest(null, OrderStatus.CANCELLED, null), null))
            .isInstanceOf(OrderStatusConflictException.class);
    }

    @Test
    @DisplayName("updateOrderStatus: заборонений перехід AWAITING_PAYMENT -> DELIVERED для TRANSFER")
    void updateOrderStatus_invalidTransition_transferToDelivered_throwsConflict() {
        Order order = createOrder(7L, OrderType.REGULAR, OrderStatus.AWAITING_PAYMENT, PaymentMethod.TRANSFER, new BigDecimal("300.00"), 0);
        when(orderRepository.findWithDetailsById(7L)).thenReturn(Optional.of(order));

        assertThatThrownBy(() -> managerOrderService.updateOrderStatus(7L, new UpdateOrderStatusRequest(null, OrderStatus.DELIVERED, null), null))
            .isInstanceOf(OrderStatusConflictException.class);
    }

    @Test
    @DisplayName("updateOrderStatus: заборонений перехід AWAITING_PAYMENT -> PAID для ON_DELIVERY")
    void updateOrderStatus_invalidTransition_onDeliveryToPaid_throwsConflict() {
        Order order = createOrder(8L, OrderType.REGULAR, OrderStatus.AWAITING_PAYMENT, PaymentMethod.ON_DELIVERY, new BigDecimal("300.00"), 0);
        when(orderRepository.findWithDetailsById(8L)).thenReturn(Optional.of(order));

        assertThatThrownBy(() -> managerOrderService.updateOrderStatus(8L, new UpdateOrderStatusRequest(null, OrderStatus.PAID, null), null))
            .isInstanceOf(OrderStatusConflictException.class);
    }

    @Test
    @DisplayName("updateOrderStatus (7.2.2.8): оптимістичне блокування при saveAndFlush кидає OrderStatusConflictException")
    void updateOrderStatus_optimisticLock_throwsConflict() {
        Order order = createOrder(9L, OrderType.REGULAR, OrderStatus.AWAITING_PAYMENT, PaymentMethod.TRANSFER, new BigDecimal("300.00"), 0);
        when(orderRepository.findWithDetailsById(9L)).thenReturn(Optional.of(order));
        when(orderRepository.saveAndFlush(order)).thenThrow(new ObjectOptimisticLockingFailureException(Order.class, 9L));
        when(orderRepository.findById(9L)).thenReturn(Optional.of(order));

        assertThatThrownBy(() -> managerOrderService.updateOrderStatus(9L, new UpdateOrderStatusRequest(null, OrderStatus.PAID, null), null))
            .isInstanceOf(OrderStatusConflictException.class);
    }

    // --- cancelUnpaidOverdueOrders (7.2.2.6) ---

    @Test
    @DisplayName("cancelUnpaidOverdueOrders: успішне масове скасування простроченого TRANSFER (>7 днів)")
    void cancelUnpaidOverdueOrders_validOverdue_cancelsAndRestores() {
        Book book = mock(Book.class);
        when(book.getStock()).thenReturn(2);
        OrderItem item = mockOrderItem(book, "Місто", 1);

        Order order = createOrder(20L, OrderType.REGULAR, OrderStatus.AWAITING_PAYMENT, PaymentMethod.TRANSFER, new BigDecimal("340.00"), 0);
        order.setCreatedAt(Instant.now().minus(8, ChronoUnit.DAYS));
        order.setItems(List.of(item));

        when(orderRepository.findWithDetailsById(20L)).thenReturn(Optional.of(order));
        when(orderRepository.save(order)).thenReturn(order);

        int count = managerOrderService.cancelUnpaidOverdueOrders(List.of(20L));

        assertThat(count).isEqualTo(1);
        assertThat(order.getStatus()).isEqualTo(OrderStatus.CANCELLED);
        verify(book).setStock(3);
        verify(notificationService).sendOrderStatusChanged(order);
    }

    @Test
    @DisplayName("cancelUnpaidOverdueOrders: порожній список кидає BusinessRuleException (400)")
    void cancelUnpaidOverdueOrders_emptyList_throwsBadRequest() {
        assertThatThrownBy(() -> managerOrderService.cancelUnpaidOverdueOrders(List.of()))
            .isInstanceOf(BusinessRuleException.class)
            .extracting("status").isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    @DisplayName("cancelUnpaidOverdueOrders: замовлення віком 6 днів (межа <7 днів) відхиляється (409)")
    void cancelUnpaidOverdueOrders_notOverdueYet_throwsConflict() {
        Order order = createOrder(21L, OrderType.REGULAR, OrderStatus.AWAITING_PAYMENT, PaymentMethod.TRANSFER, new BigDecimal("340.00"), 0);
        order.setCreatedAt(Instant.now().minus(6, ChronoUnit.DAYS));
        when(orderRepository.findWithDetailsById(21L)).thenReturn(Optional.of(order));

        assertThatThrownBy(() -> managerOrderService.cancelUnpaidOverdueOrders(List.of(21L)))
            .isInstanceOf(BusinessRuleException.class)
            .extracting("status").isEqualTo(HttpStatus.CONFLICT);
    }

    @Test
    @DisplayName("cancelUnpaidOverdueOrders: замовлення з оплатою ON_DELIVERY відхиляється (409)")
    void cancelUnpaidOverdueOrders_onDelivery_throwsConflict() {
        Order order = createOrder(22L, OrderType.REGULAR, OrderStatus.AWAITING_PAYMENT, PaymentMethod.ON_DELIVERY, new BigDecimal("340.00"), 0);
        order.setCreatedAt(Instant.now().minus(10, ChronoUnit.DAYS));
        when(orderRepository.findWithDetailsById(22L)).thenReturn(Optional.of(order));

        assertThatThrownBy(() -> managerOrderService.cancelUnpaidOverdueOrders(List.of(22L)))
            .isInstanceOf(BusinessRuleException.class)
            .extracting("status").isEqualTo(HttpStatus.CONFLICT);
    }

    // --- cleanupArchivedOrders (7.2.2.7) ---

    @Test
    @DisplayName("cleanupArchivedOrders: видалення архівного CANCELLED замовлення старше 3 років")
    void cleanupArchivedOrders_validArchived_deletesOrderAndHistory() {
        Order order = createOrder(30L, OrderType.REGULAR, OrderStatus.CANCELLED, PaymentMethod.TRANSFER, new BigDecimal("210.00"), 0);
        order.setCreatedAt(Instant.now().minus(3 * 365 + 10, ChronoUnit.DAYS));
        when(orderRepository.findWithDetailsById(30L)).thenReturn(Optional.of(order));
        when(orderStatusHistoryRepository.findByOrderIdOrderByChangedAtAsc(30L)).thenReturn(List.of());

        int deleted = managerOrderService.cleanupArchivedOrders(List.of(30L));

        assertThat(deleted).isEqualTo(1);
        verify(orderRepository).delete(order);
    }

    @Test
    @DisplayName("cleanupArchivedOrders: активне замовлення PAID відхиляється (409)")
    void cleanupArchivedOrders_nonFinalStatus_throwsConflict() {
        Order order = createOrder(31L, OrderType.REGULAR, OrderStatus.PAID, PaymentMethod.TRANSFER, new BigDecimal("210.00"), 0);
        order.setCreatedAt(Instant.now().minus(4 * 365, ChronoUnit.DAYS));
        when(orderRepository.findWithDetailsById(31L)).thenReturn(Optional.of(order));

        assertThatThrownBy(() -> managerOrderService.cleanupArchivedOrders(List.of(31L)))
            .isInstanceOf(BusinessRuleException.class)
            .extracting("status").isEqualTo(HttpStatus.CONFLICT);
    }

    @Test
    @DisplayName("cleanupArchivedOrders: замовлення молодше 3 років відхиляється (409)")
    void cleanupArchivedOrders_tooYoung_throwsConflict() {
        Order order = createOrder(32L, OrderType.REGULAR, OrderStatus.DELIVERED, PaymentMethod.TRANSFER, new BigDecimal("210.00"), 0);
        order.setCreatedAt(Instant.now().minus(2 * 365, ChronoUnit.DAYS));
        when(orderRepository.findWithDetailsById(32L)).thenReturn(Optional.of(order));

        assertThatThrownBy(() -> managerOrderService.cleanupArchivedOrders(List.of(32L)))
            .isInstanceOf(BusinessRuleException.class)
            .extracting("status").isEqualTo(HttpStatus.CONFLICT);
    }

    // --- helpers ---

    private Order createOrder(Long id, OrderType type, OrderStatus status, PaymentMethod paymentMethod, BigDecimal itemsTotal, int pointsUsed) {
        BigDecimal discount = BigDecimal.valueOf(pointsUsed * 10L);
        Order order = new Order(null, type, paymentMethod, itemsTotal, discount, pointsUsed);
        order.setId(id);
        order.setStatus(status);
        return order;
    }

    private User mockUser(Long id, int initialBalance) {
        User user = mock(User.class);
        lenient().when(user.getId()).thenReturn(id);
        final int[] balance = {initialBalance};
        lenient().when(user.getBonusBalance()).thenAnswer(inv -> balance[0]);
        lenient().doAnswer(inv -> {
            balance[0] = inv.getArgument(0);
            return null;
        }).when(user).setBonusBalance(any(Integer.class));
        return user;
    }

    private OrderItem mockOrderItem(Book book, String title, int quantity) {
        OrderItem item = mock(OrderItem.class);
        lenient().when(item.getBook()).thenReturn(book);
        lenient().when(item.getTitleSnapshot()).thenReturn(title);
        lenient().when(item.getBookTitle()).thenReturn(title);
        lenient().when(item.getBookPrice()).thenReturn(BigDecimal.valueOf(100));
        lenient().when(item.getQuantity()).thenReturn(quantity);
        return item;
    }
}
