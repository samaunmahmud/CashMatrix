package com.expensetracker.expensetracker.service;

import com.expensetracker.expensetracker.model.*;
import com.expensetracker.expensetracker.model.TransactionAmendment.Field;
import com.expensetracker.expensetracker.repository.*;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Keeps our copy of a transaction in step with the bank's, and checks that the balance still adds up.
 *
 * <p>A bank's first word on a transaction is not its last. A card hold of £1.00 at a petrol station
 * settles days later at £62.40. A restaurant adds the tip. A merchant's name arrives as
 * {@code SQ *COFFEE 0123} and is tidied up to {@code Blue Bottle Coffee}. A charge is withdrawn
 * altogether when a payment is reversed. Until this class existed, a transaction was stored the
 * first time it was seen and never looked at again, so the app kept whatever it was told first —
 * and a balance built on it stayed quietly wrong.
 *
 * <p>Three things happen here, in order, every sync:
 *
 * <ol>
 *   <li><b>Amendments.</b> Anything the bank now reports differently is updated in place, and the
 *       change is recorded so the user can see it was the bank's doing and not ours.</li>
 *   <li><b>Withdrawals.</b> A transaction of ours inside the window the sync re-read, which the bank
 *       no longer mentions, has been withdrawn. It is marked, kept, and left out of every total.</li>
 *   <li><b>The balance check.</b> The balance the bank reports now is compared with the one our own
 *       movement accounts for. Two figures agreeing is not proof that nothing is missing; two
 *       figures disagreeing is proof that something is.</li>
 * </ol>
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class BankChangeService {

    /** Money is only said to have moved if it moved by at least a penny. */
    private static final BigDecimal PENNY = new BigDecimal("0.01");

    private final TransactionRepository transactionRepository;
    private final TransactionAmendmentRepository amendmentRepository;
    private final BalanceCheckRepository balanceCheckRepository;
    private final NotificationRepository notificationRepository;
    private final Clock clock;

    /** What one sync found, so the caller can tell the user about it. */
    public record Changes(List<TransactionAmendment> amendments, List<Transaction> withdrawn) {

        static Changes none() {
            return new Changes(List.of(), List.of());
        }
    }

    /**
     * Brings a transaction we already hold into line with what the bank now says.
     *
     * @param stored what we have
     * @param tx     what Plaid reports this time
     * @return the changes recorded, newest first; empty when nothing has changed
     */
    @Transactional
    public List<TransactionAmendment> amend(Transaction stored, Map<String, Object> tx) {
        Instant now = clock.instant();
        List<TransactionAmendment> changes = new ArrayList<>();

        BigDecimal reportedAmount = new BigDecimal(tx.get("amount").toString());
        if (stored.getAmount().compareTo(reportedAmount) != 0) {
            BigDecimal moved = reportedAmount.subtract(stored.getAmount());
            changes.add(new TransactionAmendment(stored, Field.AMOUNT, stored.getAmount().toPlainString(),
                    reportedAmount.toPlainString(), moved, now));
            stored.setAmount(reportedAmount);
        }

        LocalDate reportedDate = LocalDate.parse((String) tx.get("date"));
        if (!stored.getTransactionDate().equals(reportedDate)) {
            changes.add(new TransactionAmendment(stored, Field.DATE, stored.getTransactionDate().toString(),
                    reportedDate.toString(), null, now));
            stored.setTransactionDate(reportedDate);
        }

        String reportedName = (String) tx.get("name");
        if (reportedName != null && !reportedName.equals(stored.getName())) {
            changes.add(new TransactionAmendment(stored, Field.NAME, stored.getName(), reportedName, null, now));
            stored.setName(reportedName);
        }

        boolean reportedPending = Boolean.TRUE.equals(tx.get("pending"));
        if (Boolean.TRUE.equals(stored.getPending()) != reportedPending) {
            changes.add(new TransactionAmendment(stored, Field.PENDING, String.valueOf(stored.getPending()),
                    String.valueOf(reportedPending), null, now));
            stored.setPending(reportedPending);
        }

        if (changes.isEmpty()) {
            return List.of();
        }
        // A transaction the bank had withdrawn and now mentions again was withdrawn by mistake,
        // or has been re-presented; either way it is live money again.
        if (stored.getWithdrawnAt() != null) {
            changes.add(new TransactionAmendment(stored, Field.WITHDRAWN, "withdrawn", "back",
                    stored.getAmount(), now));
            stored.setWithdrawnAt(null);
        }
        transactionRepository.save(stored);
        return amendmentRepository.saveAll(changes);
    }

    /**
     * Marks what the bank has stopped mentioning.
     *
     * <p>Only ever called for a sync that read every page it asked for. A sync that failed halfway
     * would otherwise look exactly like a bank withdrawing a month of transactions, and the cure
     * would be far worse than the disease.
     *
     * @param account the account
     * @param from    the first day the sync asked for
     * @param to      the last day it asked for
     * @param seen    the Plaid ids the sync was given for this account
     */
    @Transactional
    public List<Transaction> markWithdrawn(BankAccount account, LocalDate from, LocalDate to, java.util.Set<String> seen) {
        Instant now = clock.instant();
        List<Transaction> gone = transactionRepository
                .findByBankAccountAndTransactionDateBetweenAndWithdrawnAtIsNull(account, from, to).stream()
                .filter(stored -> stored.getPlaidTransactionId() != null)
                .filter(stored -> !seen.contains(stored.getPlaidTransactionId()))
                .toList();
        if (gone.isEmpty()) {
            return List.of();
        }
        List<TransactionAmendment> records = new ArrayList<>();
        for (Transaction stored : gone) {
            stored.setWithdrawnAt(now);
            // The money comes back, so the change is the opposite sign to the charge itself.
            records.add(new TransactionAmendment(stored, Field.WITHDRAWN, stored.getAmount().toPlainString(),
                    "withdrawn", stored.getAmount().negate(), now));
        }
        transactionRepository.saveAll(gone);
        amendmentRepository.saveAll(records);
        return gone;
    }

    /**
     * Checks one account's balance against the movement recorded since the last check, and stores
     * the result.
     *
     * @return the check, or null when the account has no balance from the bank to check against
     */
    @Transactional
    public BalanceCheck reconcile(BankAccount account) {
        if (account.getCurrentBalance() == null) {
            return null;        // nothing to reconcile against until the bank has told us a balance
        }
        BalanceCheck previous = balanceCheckRepository
                .findFirstByBankAccountOrderByCheckedAtDesc(account).orElse(null);
        Instant since = previous == null ? null : previous.getCheckedAt();

        List<BankReconciliation.Movement> newMoney = new ArrayList<>();
        List<BankReconciliation.Movement> amendments = new ArrayList<>();
        List<BankReconciliation.Movement> withdrawn = new ArrayList<>();

        if (since != null) {
            for (Transaction fresh : transactionRepository.findByBankAccountAndCreatedAtAfter(account, since)) {
                if (fresh.getWithdrawnAt() == null) {
                    newMoney.add(new BankReconciliation.Movement(fresh.getAmount(), fresh.getName()));
                }
            }
            for (TransactionAmendment change : amendmentRepository.moneyMovedSince(account, since)) {
                // A transaction that arrived and was amended in the same window is already counted
                // at its new amount, so only amendments to older money belong here.
                if (change.getTransaction().getCreatedAt() != null
                        && change.getTransaction().getCreatedAt().isAfter(since)) {
                    continue;
                }
                if (change.getField() == Field.WITHDRAWN) {
                    withdrawn.add(new BankReconciliation.Movement(change.getAmountChange().negate(),
                            change.getTransaction().getName()));
                } else {
                    amendments.add(new BankReconciliation.Movement(change.getAmountChange(),
                            change.getTransaction().getName()));
                }
            }
        }

        BankReconciliation.Check result = BankReconciliation.check(
                previous == null ? null : previous.getReportedBalance(),
                account.getCurrentBalance(), newMoney, amendments, withdrawn);

        BalanceCheck check = new BalanceCheck();
        check.setBankAccount(account);
        check.setVerdict(result.verdict());
        check.setPreviousBalance(previous == null ? null : previous.getReportedBalance());
        check.setReportedBalance(result.reported());
        check.setExpectedBalance(result.expected());
        check.setDifference(result.difference());
        check.setMovementsCounted(result.counted());
        check.setExplanation(result.explanation());
        check.setCheckedAt(clock.instant());
        return balanceCheckRepository.save(check);
    }

    /** Tells the user what the bank changed, where it changed the money and not just the wording. */
    @Transactional
    public int tell(User user, Changes changes) {
        int told = 0;
        for (TransactionAmendment change : changes.amendments()) {
            if (change.getField() != Field.AMOUNT || change.getAmountChange() == null
                    || change.getAmountChange().abs().compareTo(PENNY) < 0) {
                continue;       // a tidied-up name or a hold clearing is recorded, not announced
            }
            told += raise(user, "bank-amended-" + change.getTransaction().getId() + "-" + change.getId(),
                    change.getTransaction().getTransactionDate(),
                    settled(change) ? "A charge settled for more" : "A charge changed",
                    change.getTransaction().getName() + " was £" + change.getOldValue()
                            + " and is now £" + change.getNewValue()
                            + (settled(change) ? ". Card holds often settle at the full amount days later."
                            : ". Your bank changed it after it had gone through."),
                    "/transactions") ? 1 : 0;
        }
        for (Transaction gone : changes.withdrawn()) {
            told += raise(user, "bank-withdrew-" + gone.getId(), gone.getTransactionDate(),
                    "A charge was taken back",
                    gone.getName() + " for £" + gone.getAmount().abs().toPlainString()
                            + " is no longer on your statement. Your bank has withdrawn it, so the money is"
                            + " back. It stays in your list with a line through it.",
                    "/transactions") ? 1 : 0;
        }
        return told;
    }

    /** Tells the user when an account's balance cannot be explained by the transactions we hold. */
    @Transactional
    public boolean tell(User user, BankAccount account, BalanceCheck check) {
        if (check == null || !check.getVerdict().equals(BankReconciliation.Verdict.UNEXPLAINED)) {
            return false;
        }
        return raise(user, "balance-check-" + check.getId(), LocalDate.now(clock),
                "The figures on " + account.getName() + " don't add up",
                check.getExplanation(), "/accounts");
    }

    private static boolean settled(TransactionAmendment change) {
        return change.getAmountChange().signum() > 0;
    }

    /** @return true if this alert is new; the unique key is what stops the same thing being said twice */
    private boolean raise(User user, String key, LocalDate about, String title, String message, String link) {
        if (notificationRepository.existsByAlertKey(key)) {
            return false;
        }
        Notification notification = new Notification();
        notification.setUser(user);
        notification.setAlertKey(key);
        notification.setDueDate(about);
        notification.setTitle(title);
        notification.setMessage(message);
        notification.setLink(link);
        try {
            notificationRepository.save(notification);
            return true;
        } catch (RuntimeException alreadyThere) {
            log.debug("Alert {} was raised by another sync at the same moment", key);
            return false;
        }
    }

    /** Everything the bank has changed about these transactions, newest first. */
    public List<TransactionAmendment> historyOf(List<Transaction> transactions) {
        return transactions.isEmpty() ? List.of()
                : amendmentRepository.findByTransactionInOrderBySeenAtDesc(transactions);
    }

    /** Everything the bank has changed about one transaction, oldest first. */
    public List<TransactionAmendment> historyOf(Transaction transaction) {
        return amendmentRepository.findByTransactionOrderBySeenAtAsc(Objects.requireNonNull(transaction));
    }
}
