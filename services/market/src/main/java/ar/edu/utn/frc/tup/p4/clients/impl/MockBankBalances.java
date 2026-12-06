package ar.edu.utn.frc.tup.p4.clients.impl;

import ar.edu.utn.frc.tup.p4.configs.MessagingProperties;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * In-memory coin balances behind {@link MockBankHoldClient}, so a mock-transport
 * run can show a purchase that is rejected for lack of funds without relying on
 * a reserved student id (US-1013 T01). A balance exists per student and course:
 * the {@code balances} override keyed {@code "studentId:courseId"} wins, else
 * {@code default-balance} applies, else the pair is unlimited (the mock's
 * behavior before balances existed). A granted hold reserves its amount, a
 * release gives it back and a confirm keeps it charged.
 *
 * <p>Every pending hold is registered, also on an unlimited pair, so the mock
 * knows the holds of an account and can release them all when it is
 * deactivated (US-9472 T06). Only a hold taken from a finite balance gives
 * coins back.
 *
 * <p>Methods are {@code synchronized}: this is a dev/test double with a handful
 * of concurrent orders, not a performance path.
 */
@Component
@ConditionalOnProperty(name = "market.messaging.transport", havingValue = "mock", matchIfMissing = true)
@SuppressWarnings({"PMD.GodClass", "PMD.CommentSize"})
public class MockBankBalances {

    /**
     * Configured default balance and per student/course overrides.
     */
    private final MessagingProperties.Bank config;

    /**
     * Remaining balance per {@code "studentId:courseId"} that already reserved coins.
     */
    private final Map<String, BigDecimal> remaining = new HashMap<>();

    /**
     * Holds waiting for a confirm or a release, keyed by {@code holdId}.
     */
    private final Map<String, MockHold> holds = new HashMap<>();

    /**
     * Accounts that were already granted a hold for an {@code order_id}, as
     * {@code "studentId:courseId:orderId"}. Accounting keeps one hold per account
     * and {@code order_id} whatever became of the first one, so an entry stays
     * after its hold is released, confirmed or expired.
     */
    private final Map<String, String> heldOrders = new HashMap<>();

    /**
     * Builds the balances from the {@code market.messaging.mock.bank} properties.
     *
     * @param properties messaging configuration
     */
    public MockBankBalances(MessagingProperties properties) {
        this.config = properties.getMock().getBank();
    }

    /**
     * Reserves {@code amount} if the student has enough coins in the course.
     * Asking again for a hold that is already reserved does not charge twice.
     * The hold is registered even when the pair has no balance.
     *
     * @param holdId identifier of the hold being granted
     * @param studentId student whose coins are held
     * @param courseId course the order belongs to
     * @param amount coins to hold
     * @return {@code true} if the hold is granted, {@code false} if funds are short
     * @throws NullPointerException if {@code amount} is null and a balance applies
     */
    public synchronized boolean tryReserve(String holdId, String studentId, String courseId, BigDecimal amount) {
        return tryReserve(holdId, studentId, courseId, amount, null, null, null);
    }

    /**
     * Reserves {@code amount} if the student has enough coins in the course, storing
     * order, expiration and order type metadata (US-9477 T01 / Task-9551).
     *
     * @param holdId identifier of the hold being granted
     * @param studentId student whose coins are held
     * @param courseId course the order belongs to
     * @param amount coins to hold
     * @param orderId order identifier the hold belongs to
     * @param expiresAt expiration instant of the hold
     * @param orderType order type of the hold
     * @return {@code true} if the hold is granted, {@code false} if funds are short
     * @throws NullPointerException if {@code amount} is null and a balance applies
     */
    public synchronized boolean tryReserve(String holdId, String studentId, String courseId, BigDecimal amount,
            String orderId, Instant expiresAt, String orderType) {
        return tryReserve(holdId, studentId, courseId, amount, orderId, expiresAt, orderType, null);
    }

    /**
     * Reserves {@code amount} and records the tenant owning the hold, so a
     * simulated account deactivation can route its reply to the correct tenant.
     *
     * @param holdId identifier of the hold being granted
     * @param studentId student whose coins are held
     * @param courseId course the order belongs to
     * @param amount coins to hold
     * @param orderId order identifier the hold belongs to
     * @param expiresAt expiration instant of the hold
     * @param orderType order type of the hold
     * @param organizationId organization of the hold
     * @return {@code true} if the hold is granted, {@code false} if funds are short
     */
    public synchronized boolean tryReserve(String holdId, String studentId, String courseId, BigDecimal amount,
            String orderId, Instant expiresAt, String orderType, UUID organizationId) {
        if (holds.containsKey(holdId)) {
            return true;
        }
        String key = key(studentId, courseId);
        BigDecimal available = availableOf(key);
        if (available == null) {
            holds.put(holdId, new MockHold(key, amount, false, orderId, expiresAt, orderType, organizationId));
            return true;
        }
        Objects.requireNonNull(amount, "amount must not be null when a balance is configured");
        if (available.compareTo(amount) < 0) {
            return false;
        }
        remaining.put(key, available.subtract(amount));
        holds.put(holdId, new MockHold(key, amount, true, orderId, expiresAt, orderType, organizationId));
        return true;
    }

    /**
     * Tells whether the account was already granted a hold for the order, in
     * any state, by a different command: Accounting would answer
     * {@code HOLD_ALREADY_EXISTS}. The same command delivered again is not a
     * second hold, it is answered with the first one.
     *
     * @param studentId student whose coins are held
     * @param courseId course the order belongs to
     * @param orderId external order identifier of the hold
     * @param commandId identifier of the command asking for the hold
     * @return {@code true} when another command already holds that order
     */
    public synchronized boolean hasHeldOrder(String studentId, String courseId, String orderId, String commandId) {
        String holder = heldOrders.get(key(studentId, courseId) + ":" + orderId);
        return holder != null && !holder.equals(commandId);
    }

    /**
     * Records that the account was granted a hold for the order.
     *
     * @param studentId student whose coins are held
     * @param courseId course the order belongs to
     * @param orderId external order identifier of the hold
     * @param commandId identifier of the command that obtained the hold
     */
    public synchronized void recordHeldOrder(String studentId, String courseId, String orderId, String commandId) {
        heldOrders.put(key(studentId, courseId) + ":" + orderId, commandId);
    }

    /**
     * Raises a pending hold to a new total, taking only the difference from
     * the balance when the hold was taken from one (US-9472 T02, T06).
     *
     * @param holdId identifier of the hold to increase
     * @param newTotal new total of the hold, greater than the held amount
     * @return {@code true} if the increase is granted, {@code false} if the
     *     hold is not pending or funds are short, in which case nothing changes
     */
    public synchronized boolean tryIncrease(String holdId, BigDecimal newTotal) {
        MockHold hold = holds.get(holdId);
        if (hold == null) {
            return false;
        }
        if (hold.limited()) {
            BigDecimal available = availableOf(hold.key());
            BigDecimal difference = newTotal.subtract(hold.amount());
            if (available == null || available.compareTo(difference) < 0) {
                return false;
            }
            remaining.put(hold.key(), available.subtract(difference));
        }
        holds.put(holdId, new MockHold(hold.key(), newTotal, hold.limited(), hold.orderId(), hold.expiresAt(),
                hold.orderType(), hold.organizationId()));
        return true;
    }

    /**
     * Amount currently held by a pending hold.
     *
     * @param holdId identifier of the hold
     * @return the held coins, or empty if the hold is not pending
     */
    public synchronized Optional<BigDecimal> amountOf(String holdId) {
        MockHold hold = holds.get(holdId);
        return hold == null ? Optional.empty() : Optional.ofNullable(hold.amount());
    }

    /**
     * Expiration instant of a pending hold (US-9477 T01 / Task-9551).
     *
     * @param holdId identifier of the hold
     * @return the expiration instant, or empty if the hold is not pending
     */
    public synchronized Optional<Instant> expiresAtOf(String holdId) {
        MockHold hold = holds.get(holdId);
        return hold == null ? Optional.empty() : Optional.ofNullable(hold.expiresAt());
    }

    /**
     * Keeps the coins of a confirmed hold charged.
     *
     * @param holdId identifier of the confirmed hold
     */
    public synchronized void confirm(String holdId) {
        holds.remove(holdId);
    }

    /**
     * Charges a set of holds at once, all or nothing, as Accounting's
     * collective charge does (US-9474 T02): only when every hold is pending
     * and together they add up to {@code total}.
     *
     * @param holdIds the expected holds, not empty
     * @param total the expected total of those holds
     * @return {@code true} if every hold was charged, {@code false} if nothing changed
     */
    public synchronized boolean confirmAll(List<String> holdIds, BigDecimal total) {
        if (holdIds.isEmpty() || !holds.keySet().containsAll(holdIds)) {
            return false;
        }
        BigDecimal held = holdIds.stream().map(holds::get).map(MockHold::amount)
                .filter(Objects::nonNull).reduce(BigDecimal.ZERO, BigDecimal::add);
        if (held.compareTo(total) != 0) {
            return false;
        }
        holdIds.forEach(holds::remove);
        return true;
    }

    /**
     * Gives back the coins of a released hold.
     *
     * @param holdId identifier of the released hold
     */
    public synchronized void release(String holdId) {
        refund(holds.remove(holdId));
    }

    /**
     * Releases every pending hold of a student in a course, as Accounting does
     * when it deactivates the account (US-9472 T06).
     *
     * @param studentId student identifier
     * @param courseId course identifier
     * @return the identifiers of the released holds, empty if there were none
     */
    public synchronized List<String> releaseAll(String studentId, String courseId) {
        return releaseAllWithOrganizations(studentId, courseId).stream().map(ReleasedHold::holdId).toList();
    }

    /**
     * Releases every pending hold and returns each hold's tenant for event routing.
     *
     * @param studentId student identifier
     * @param courseId course identifier
     * @return released hold identifiers and their owning organizations
     */
    public synchronized List<ReleasedHold> releaseAllWithOrganizations(String studentId, String courseId) {
        String key = key(studentId, courseId);
        List<ReleasedHold> released = new ArrayList<>();
        Iterator<Map.Entry<String, MockHold>> iterator = holds.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<String, MockHold> entry = iterator.next();
            if (key.equals(entry.getValue().key())) {
                iterator.remove();
                refund(entry.getValue());
                released.add(new ReleasedHold(entry.getKey(), entry.getValue().organizationId()));
            }
        }
        return released;
    }

    /**
     * Current balance of a student in a course.
     *
     * @param studentId student identifier
     * @param courseId course identifier
     * @return the remaining coins, or empty if the pair has no balance (unlimited)
     */
    public synchronized Optional<BigDecimal> balanceOf(String studentId, String courseId) {
        return Optional.ofNullable(availableOf(key(studentId, courseId)));
    }

    /**
     * Adds coins to a student's balance in a course. A pair that is still
     * unlimited becomes finite and starts from zero.
     *
     * @param studentId student identifier
     * @param courseId course identifier
     * @param amount coins to add, strictly positive
     * @return the balance after the credit
     * @throws IllegalArgumentException if {@code amount} is null or not positive
     */
    public synchronized BigDecimal credit(String studentId, String courseId, BigDecimal amount) {
        if (amount == null || amount.signum() <= 0) {
            throw new IllegalArgumentException("El monto a acreditar debe ser mayor a cero.");
        }
        String key = key(studentId, courseId);
        BigDecimal current = availableOf(key);
        BigDecimal updated = (current == null ? BigDecimal.ZERO : current).add(amount);
        remaining.put(key, updated);
        return updated;
    }

    /**
     * Sets the available balance of a student in a course to an exact value.
     * A pair that was unlimited becomes finite.
     *
     * @param studentId student identifier
     * @param courseId course identifier
     * @param balance coins available from now on, zero or more
     * @throws IllegalArgumentException if {@code balance} is null or negative
     */
    public synchronized void setBalance(String studentId, String courseId, BigDecimal balance) {
        if (balance == null || balance.signum() < 0) {
            throw new IllegalArgumentException("El saldo no puede ser negativo.");
        }
        remaining.put(key(studentId, courseId), balance);
    }

    /**
     * Gives the coins of a removed hold back to its balance, if it was taken from one.
     *
     * @param hold the removed hold, or {@code null} if there was none
     */
    private void refund(MockHold hold) {
        if (hold != null && hold.limited()) {
            remaining.merge(hold.key(), hold.amount(), BigDecimal::add);
        }
    }

    /**
     * Coins a student and course have available right now.
     *
     * @param key {@code "studentId:courseId"}
     * @return the available coins, or {@code null} if the pair is unlimited
     */
    private BigDecimal availableOf(String key) {
        return remaining.containsKey(key) ? remaining.get(key) : initialBalance(key);
    }

    /**
     * Balance a student and course start with: the override if there is one,
     * else the default balance.
     *
     * @param key {@code "studentId:courseId"}
     * @return the starting coins, or {@code null} if the pair is unlimited
     */
    private BigDecimal initialBalance(String key) {
        BigDecimal override = config.getBalances().get(key);
        return override != null ? override : config.getDefaultBalance();
    }

    /**
     * Builds the key the balances are stored and configured under.
     *
     * @param studentId student identifier
     * @param courseId course identifier
     * @return {@code "studentId:courseId"}
     */
    private static String key(String studentId, String courseId) {
        return studentId + ":" + courseId;
    }

    /**
     * Exposes the bank messaging configuration for inspection by clients.
     *
     * @return the bank configuration
     */
    public MessagingProperties.Bank getConfig() {
        return config;
    }

    /**
     * Extends the expiration of all unexpired pending holds for an order (US-9477 T01 / Task-9551).
     * Only extends {@code COLLECTIVE_PURCHASE} or {@code AUCTION_BID} holds that have not yet expired.
     * If the new expiration would shorten any unexpired hold, no hold is updated and
     * {@link ExtendResult#shortened()} is true.
     *
     * @param orderId collective order identifier
     * @param newExpiresAt requested new expiration instant
     * @param now current instant
     * @return outcome containing whether any hold was shortened and the sorted list of extended hold IDs
     */
    public synchronized ExtendResult extendHolds(String orderId, Instant newExpiresAt, Instant now) {
        List<Map.Entry<String, MockHold>> matching = new ArrayList<>();
        for (Map.Entry<String, MockHold> entry : holds.entrySet()) {
            MockHold hold = entry.getValue();
            if (isExtendable(hold, orderId, now)) {
                if (hold.expiresAt() != null && newExpiresAt.isBefore(hold.expiresAt())) {
                    return new ExtendResult(true, Collections.emptyList());
                }
                matching.add(entry);
            }
        }
        return new ExtendResult(false, applyExtensions(matching, newExpiresAt));
    }

    /**
     * Checks if a hold matches the order and is extendable.
     *
     * @param hold the hold
     * @param orderId target order ID
     * @param now current time
     * @return true if matching and extendable
     */
    private boolean isExtendable(MockHold hold, String orderId, Instant now) {
        if (!Objects.equals(orderId, hold.orderId())) {
            return false;
        }
        if (hold.orderType() != null && !"COLLECTIVE_PURCHASE".equals(hold.orderType())
                && !"AUCTION_BID".equals(hold.orderType())) {
            return false;
        }
        return hold.expiresAt() == null || hold.expiresAt().isAfter(now);
    }

    /**
     * Updates matching holds with the new expiration instant.
     *
     * @param matching matching entries
     * @param newExpiresAt new expiration instant
     * @return sorted list of extended hold IDs
     */
    private List<String> applyExtensions(List<Map.Entry<String, MockHold>> matching, Instant newExpiresAt) {
        List<String> extendedIds = new ArrayList<>();
        for (Map.Entry<String, MockHold> entry : matching) {
            holds.put(entry.getKey(), entry.getValue().withExpiresAt(newExpiresAt));
            extendedIds.add(entry.getKey());
        }
        Collections.sort(extendedIds);
        return Collections.unmodifiableList(extendedIds);
    }

    /**
     * Outcome of an attempt to extend holds for a collective order (US-9477 T01 / Task-9551).
     *
     * @param shortened whether any unexpired pending hold would be shortened by the new expiration
     * @param extendedHoldIds sorted list of hold identifiers whose expiration was extended
     */
    public record ExtendResult(boolean shortened, List<String> extendedHoldIds) {
    }

    /**
     * A released hold and the organization of its parent saga row.
     *
     * @param holdId identifier of the released hold
     * @param organizationId organization of the parent saga row
     */
    public record ReleasedHold(String holdId, UUID organizationId) {
    }

    /**
     * A pending hold of one account.
     *
     * @param key {@code "studentId:courseId"} the hold belongs to
     * @param amount held coins
     * @param limited whether the coins were taken from a finite balance
     * @param orderId the order the hold belongs to
     * @param expiresAt the expiration instant of the hold
     * @param orderType the order type of the hold
     * @param organizationId organization of the parent saga row
     */
    private record MockHold(String key, BigDecimal amount, boolean limited, String orderId, Instant expiresAt,
            String orderType, UUID organizationId) {

        MockHold withExpiresAt(Instant newExpiresAt) {
            return new MockHold(key, amount, limited, orderId, newExpiresAt, orderType, organizationId);
        }
    }
}
