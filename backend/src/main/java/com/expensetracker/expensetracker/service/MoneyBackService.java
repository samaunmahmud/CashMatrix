package com.expensetracker.expensetracker.service;

import com.expensetracker.expensetracker.config.ResourceNotFoundException;
import com.expensetracker.expensetracker.dto.MoneyBack;
import com.expensetracker.expensetracker.model.BankAccount;
import com.expensetracker.expensetracker.model.ClearedCharge;
import com.expensetracker.expensetracker.model.Notification;
import com.expensetracker.expensetracker.model.Refund;
import com.expensetracker.expensetracker.model.Transaction;
import com.expensetracker.expensetracker.model.User;
import com.expensetracker.expensetracker.repository.BankAccountRepository;
import com.expensetracker.expensetracker.repository.ClearedChargeRepository;
import com.expensetracker.expensetracker.repository.NotificationRepository;
import com.expensetracker.expensetracker.repository.RefundRepository;
import com.expensetracker.expensetracker.repository.TransactionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/**
 * Money the user may be owed: refunds they are waiting for, and charges that look like doubles.
 *
 * The user marks a purchase as "waiting for a refund". Each sync then looks for the money coming back from the same shop
 * and says so when it does, or after two weeks when it hasn't.
 */
@Service
@RequiredArgsConstructor
public class MoneyBackService {

    static final int LATE_DAYS = 14;
    /** How long a refund that arrived stays on the list. */
    static final int SHOW_RECEIVED_DAYS = 30;
    /** Doubles older than this are left alone. */
    static final int DOUBLES_DAYS = 45;
    /** History that shows whether paying a shop twice is a habit. */
    static final int HABIT_DAYS = 180;

    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("EEE d MMM", Locale.UK);
    private static final String LINK = "/transactions";

    private final RefundRepository refundRepository;
    private final ClearedChargeRepository clearedRepository;
    private final TransactionRepository transactionRepository;
    private final BankAccountRepository bankAccountRepository;
    private final NotificationRepository notificationRepository;
    private final Clock clock;

    @Transactional(readOnly = true)
    public MoneyBack overview(User user) {
        LocalDate today = LocalDate.now(clock);
        List<Refund> refunds = refundRepository.findByUserWithPayments(user);
        List<MoneyBack.Item> items = new ArrayList<>();
        BigDecimal waitingFor = BigDecimal.ZERO;
        for (Refund refund : refunds) {
            if (refund.getReceived() != null) continue;
            waitingFor = waitingFor.add(refund.getAmount());
            items.add(item(refund, today));
        }
        refunds.stream()
                .filter(r -> r.getReceived() != null
                        && !r.getReceived().getTransactionDate().isBefore(today.minusDays(SHOW_RECEIVED_DAYS)))
                .sorted(Comparator.comparing((Refund r) -> r.getReceived().getTransactionDate()).reversed())
                .forEach(r -> items.add(item(r, today)));

        List<MoneyBack.DoubleCharge> doubles = doubleCharges(user, refunds, today).stream().map(pair -> {
            BankAccount account = pair.second().getBankAccount();
            return new MoneyBack.DoubleCharge(pair.second().getId(), MerchantNames.display(pair.second().getName()),
                    pair.second().getAmount(), account.getCurrency(), pair.second().getTransactionDate(),
                    pair.first().getTransactionDate(), account.getName());
        }).toList();
        return new MoneyBack(waitingFor, items, doubles);
    }

    /** Starts waiting for money back. If it already arrived, it is matched straight away. */
    @Transactional
    public MoneyBack.Item expect(User user, Long transactionId, BigDecimal amount) {
        Transaction purchase = owned(user, transactionId);
        if (purchase.getAmount().signum() <= 0) {
            throw new IllegalArgumentException("Only money you paid out can be refunded.");
        }
        BigDecimal expected = amount == null ? purchase.getAmount() : amount;
        if (expected.compareTo(purchase.getAmount()) > 0) {
            throw new IllegalArgumentException("That's more than you paid.");
        }
        List<Refund> refunds = refundRepository.findByUserWithPayments(user);
        if (refunds.stream().anyMatch(r -> r.getPurchase().getId().equals(transactionId))) {
            throw new IllegalArgumentException("You're already waiting for this refund.");
        }

        LocalDate today = LocalDate.now(clock);
        Refund refund = new Refund();
        refund.setUser(user);
        refund.setPurchase(purchase);
        refund.setAmount(expected);
        refund.setAskedOn(today);
        List<Transaction> since = transactionRepository.findByBankAccountInAndTransactionDateBetweenAndWithdrawnAtIsNull(
                bankAccountRepository.findByUser(user), purchase.getTransactionDate(), today);
        refund.setReceived(paymentFor(refund, since, usedBy(refunds)));
        return item(refundRepository.save(refund), today);
    }

    @Transactional
    public void stopWaiting(User user, Long refundId) {
        refundRepository.delete(refundRepository.findByIdAndUser(refundId, user)
                .orElseThrow(() -> new ResourceNotFoundException("Refund not found")));
    }

    /** "That's right, I did pay twice": the charge isn't brought up again. */
    @Transactional
    public void clearDouble(User user, Long transactionId) {
        Transaction charge = owned(user, transactionId);
        if (clearedRepository.findTransactionIds(user).contains(transactionId)) return;
        ClearedCharge cleared = new ClearedCharge();
        cleared.setTransaction(charge);
        clearedRepository.save(cleared);
    }

    /**
     * Run after each sync: matches refunds that arrived, and raises an alert for those, for late ones, and for new
     * charges that look like doubles.
     *
     * @param newTransactions what the sync has just saved, without an account's first import
     * @param userIsPresent   true when the user started the sync and will see the alerts in the app
     */
    @Transactional
    public int check(User user, Collection<Transaction> newTransactions, boolean userIsPresent) {
        LocalDate today = LocalDate.now(clock);
        List<Refund> refunds = refundRepository.findByUserWithPayments(user);
        Set<Long> used = usedBy(refunds);
        int raised = 0;

        for (Refund refund : refunds) {
            if (refund.getReceived() != null) continue;
            String shop = MerchantNames.display(refund.getPurchase().getName());
            String currency = refund.getPurchase().getBankAccount().getCurrency();
            String asked = Money.format(refund.getAmount(), currency);
            Transaction payment = paymentFor(refund, newTransactions, used);
            if (payment != null) {
                refund.setReceived(payment);
                used.add(payment.getId());
                BigDecimal got = payment.getAmount().negate();
                boolean all = got.compareTo(refund.getAmount()) >= 0;
                raised += raise(user, "refund-" + refund.getId() + "-in", payment.getTransactionDate(),
                        "Your " + shop + " refund has arrived",
                        Money.format(got, currency) + " came back on " + payment.getTransactionDate().format(DAY)
                                + (all ? "." : ". You were expecting " + asked + "."), userIsPresent);
            } else if (isLate(refund, today)) {
                raised += raise(user, "refund-" + refund.getId() + "-late", today,
                        "Still no refund from " + shop,
                        "You've been waiting for " + asked + " since " + refund.getAskedOn().format(DAY)
                                + ". It may be time to chase it.", userIsPresent);
            }
        }

        Set<Long> arrivedNow = newTransactions.stream().map(Transaction::getId).collect(Collectors.toSet());
        for (DoubleCharges.Pair pair : arrivedNow.isEmpty() ? List.<DoubleCharges.Pair>of() : doubleCharges(user, refunds, today)) {
            if (!arrivedNow.contains(pair.second().getId()) && !arrivedNow.contains(pair.first().getId())) continue;
            Transaction charge = pair.second();
            String amount = Money.format(charge.getAmount(), charge.getBankAccount().getCurrency());
            boolean sameDay = pair.first().getTransactionDate().equals(charge.getTransactionDate());
            raised += raise(user, "double-" + charge.getId(), charge.getTransactionDate(),
                    "Did " + MerchantNames.display(charge.getName()) + " charge you twice?",
                    amount + " was taken twice, " + (sameDay ? "both on " + charge.getTransactionDate().format(DAY)
                            : "on " + pair.first().getTransactionDate().format(DAY) + " and " + charge.getTransactionDate().format(DAY))
                            + ".", userIsPresent);
        }
        return raised;
    }

    private List<DoubleCharges.Pair> doubleCharges(User user, List<Refund> refunds, LocalDate today) {
        List<Transaction> history = transactionRepository.findByBankAccountInAndTransactionDateBetweenAndWithdrawnAtIsNull(
                bankAccountRepository.findByUser(user), today.minusDays(HABIT_DAYS), today);
        Set<Long> settled = new HashSet<>(clearedRepository.findTransactionIds(user));
        refunds.forEach(refund -> settled.add(refund.getPurchase().getId()));
        LocalDate since = today.minusDays(DOUBLES_DAYS);
        return DoubleCharges.find(history).stream()
                .filter(pair -> !pair.second().getTransactionDate().isBefore(since))
                .filter(pair -> !settled.contains(pair.second().getId()) && !settled.contains(pair.first().getId()))
                .toList();
    }

    /**
     * The payment that brought this refund back: money in from the same shop, on or after the day of the purchase.
     * The exact amount is preferred, then a smaller one, since shops keep postage or refund in part.
     */
    private static Transaction paymentFor(Refund refund, Collection<Transaction> candidates, Set<Long> used) {
        Transaction purchase = refund.getPurchase();
        String shop = MerchantNames.key(purchase.getName());
        if (shop == null) return null;
        String currency = purchase.getBankAccount().getCurrency();
        List<Transaction> fromShop = candidates.stream()
                .filter(tx -> tx.getAmount().signum() < 0 && !Boolean.TRUE.equals(tx.getPending()))
                .filter(tx -> !used.contains(tx.getId()))
                .filter(tx -> !tx.getTransactionDate().isBefore(purchase.getTransactionDate()))
                .filter(tx -> Objects.equals(tx.getBankAccount().getCurrency(), currency))
                .filter(tx -> shop.equals(MerchantNames.key(tx.getName())))
                .sorted(Comparator.comparing(Transaction::getTransactionDate).thenComparing(Transaction::getId))
                .toList();
        Predicate<Transaction> exact = tx -> tx.getAmount().negate().compareTo(refund.getAmount()) == 0;
        Predicate<Transaction> part = tx -> tx.getAmount().negate().compareTo(refund.getAmount()) < 0;
        return fromShop.stream().filter(exact).findFirst()
                .or(() -> fromShop.stream().filter(part).findFirst())
                .orElse(null);
    }

    private static Set<Long> usedBy(List<Refund> refunds) {
        return refunds.stream().filter(r -> r.getReceived() != null).map(r -> r.getReceived().getId())
                .collect(Collectors.toCollection(HashSet::new));
    }

    private Transaction owned(User user, Long transactionId) {
        return transactionRepository.findByIdAndBankAccountUser(transactionId, user)
                .orElseThrow(() -> new ResourceNotFoundException("Transaction not found"));
    }

    private static boolean isLate(Refund refund, LocalDate today) {
        return refund.getReceived() == null && refund.getAskedOn().plusDays(LATE_DAYS).isBefore(today);
    }

    private static MoneyBack.Item item(Refund refund, LocalDate today) {
        Transaction purchase = refund.getPurchase();
        Transaction received = refund.getReceived();
        return new MoneyBack.Item(refund.getId(), purchase.getId(), MerchantNames.display(purchase.getName()), refund.getAmount(),
                purchase.getBankAccount().getCurrency(), purchase.getTransactionDate(), refund.getAskedOn(),
                ChronoUnit.DAYS.between(refund.getAskedOn(), today), isLate(refund, today),
                received == null ? null : received.getAmount().negate(), received == null ? null : received.getTransactionDate());
    }

    private int raise(User user, String key, LocalDate date, String title, String message, boolean userIsPresent) {
        if (notificationRepository.existsByAlertKey(key)) return 0;
        Notification notification = new Notification();
        notification.setUser(user);
        notification.setAlertKey(key);
        notification.setLink(LINK);
        notification.setDueDate(date);
        notification.setTitle(title);
        notification.setMessage(message);
        notification.setEmailSent(userIsPresent);
        notification.setPushSent(userIsPresent);
        notificationRepository.save(notification);
        return 1;
    }
}
