package io.github.akbyk.flashsale.orders.application;

import io.github.akbyk.flashsale.orders.application.InventoryClient.HoldCheckout;
import io.github.akbyk.flashsale.orders.domain.CheckoutResult;
import io.github.akbyk.flashsale.orders.domain.CheckoutResult.AlreadyOrdered;
import io.github.akbyk.flashsale.orders.domain.CheckoutResult.HoldExpired;
import io.github.akbyk.flashsale.orders.domain.CheckoutResult.HoldNotOwned;
import io.github.akbyk.flashsale.orders.domain.CheckoutResult.KeyReused;
import io.github.akbyk.flashsale.orders.domain.CheckoutResult.Ordered;
import io.github.akbyk.flashsale.orders.domain.CheckoutResult.ReservationNotFound;
import io.github.akbyk.flashsale.orders.domain.CheckoutResult.SaleNotFound;
import io.github.akbyk.flashsale.orders.domain.CheckoutResult.SoldOut;
import io.github.akbyk.flashsale.orders.domain.Order;
import io.github.akbyk.flashsale.orders.domain.OrderStatus;
import io.github.akbyk.flashsale.platform.web.id.IdGenerator;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/** Turns a reserved unit into an order. */
@Service
public class CheckOutService {

    private static final Logger log = LoggerFactory.getLogger(CheckOutService.class);

    private final InventoryClient inventory;
    private final OrderRepository orders;
    private final AnswerRepository answers;
    private final CapacityRepository capacities;
    private final TransactionTemplate transaction;
    private final IdGenerator ids;

    CheckOutService(
            InventoryClient inventory,
            OrderRepository orders,
            AnswerRepository answers,
            CapacityRepository capacities,
            TransactionTemplate transaction,
            IdGenerator ids) {
        this.inventory = inventory;
        this.orders = orders;
        this.answers = answers;
        this.capacities = capacities;
        this.transaction = transaction;
        this.ids = ids;
    }

    /** The calls to inventory stay outside the transaction, so a slow answer never holds a database connection. */
    public CheckoutResult checkOut(CheckoutCommand command) {
        return earlierResult(command).orElseGet(() -> checkOutHold(command));
    }

    private CheckoutResult checkOutHold(CheckoutCommand command) {
        HoldCheckout hold = inventory.checkOut(command.saleId(), command.reservationId(), command.buyerId());
        return switch (hold) {
            case CHECKING_OUT -> placeOrder(command);
            // Inventory also says this about a sold unit. The same request may have bought it a moment ago.
            case HOLD_EXPIRED -> earlierResult(command).orElseGet(HoldExpired::new);
            case HOLD_NOT_OWNED -> new HoldNotOwned();
            case RESERVATION_NOT_FOUND -> new ReservationNotFound();
        };
    }

    private CheckoutResult placeOrder(CheckoutCommand command) {
        // Confirmed at once, because there is no payment before Phase 2.
        Ordered ordered = new Ordered(ids.next(), OrderStatus.CONFIRMED);
        Outcome outcome = transaction.execute(status -> {
            Outcome written = write(command, ordered);
            if (written != Outcome.WRITTEN) {
                status.setRollbackOnly();
            }
            return written;
        });
        return switch (outcome) {
            case WRITTEN -> {
                markAsSold(command);
                yield ordered;
            }
            case NO_CAPACITY -> new SoldOut();
            case CONFLICT -> earlierResult(command).orElseGet(() -> explainConflict(command));
        };
    }

    /**
     * The counter comes last, because its row stays locked until the commit and every checkout of the sale needs it.
     * An equal request that arrives at the same time waits at the first insert, and then finds a conflict.
     */
    private Outcome write(CheckoutCommand command, Ordered ordered) {
        if (!answers.add(command, ordered) || !orders.add(ordered.orderId(), command, ordered.status())) {
            return Outcome.CONFLICT;
        }
        return capacities.takeUnit(command.saleId()) ? Outcome.WRITTEN : Outcome.NO_CAPACITY;
    }

    private Optional<CheckoutResult> earlierResult(CheckoutCommand command) {
        return answers.find(command)
                .<CheckoutResult>map(stored ->
                        stored.requestHash().equals(command.requestHash()) ? stored.answer() : new KeyReused())
                .or(() -> orders.findByReservation(command.reservationId()).map(order -> describe(order, command)));
    }

    private static CheckoutResult describe(Order order, CheckoutCommand command) {
        if (!order.saleId().equals(command.saleId())) {
            return new ReservationNotFound();
        }
        return order.buyerId().equals(command.buyerId()) ? new Ordered(order.id(), order.status()) : new HoldNotOwned();
    }

    /** Neither the key nor the reservation was used before, so it is the buyer or the sale. */
    private CheckoutResult explainConflict(CheckoutCommand command) {
        return capacities.exists(command.saleId()) ? new AlreadyOrdered() : new SaleNotFound();
    }

    /**
     * The order is already safe in Postgres, so a failure here must not reach the buyer. Redis would then offer the
     * unit again after the checkout time, and Postgres would refuse to sell it twice. Phase 2 uses events instead.
     */
    private void markAsSold(CheckoutCommand command) {
        try {
            inventory.commit(command.saleId(), command.reservationId());
        } catch (InventoryUnavailableException e) {
            log.warn("Reservation {} is ordered but not marked as sold: {}", command.reservationId(), e.getMessage());
        }
    }

    private enum Outcome {
        WRITTEN,
        CONFLICT,
        NO_CAPACITY
    }
}
