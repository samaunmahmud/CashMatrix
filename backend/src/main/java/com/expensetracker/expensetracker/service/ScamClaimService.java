package com.expensetracker.expensetracker.service;

import com.expensetracker.expensetracker.dto.ScamClaimAssessment;
import com.expensetracker.expensetracker.dto.ScamClaimCandidate;
import com.expensetracker.expensetracker.dto.ScamClaimCheckRequest;
import com.expensetracker.expensetracker.model.BankAccount;
import com.expensetracker.expensetracker.model.Transaction;
import com.expensetracker.expensetracker.model.User;
import com.expensetracker.expensetracker.repository.BankAccountRepository;
import com.expensetracker.expensetracker.repository.TransactionRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Finds payments worth a second look, and works out where one stands under the
 * reimbursement rules.
 *
 * <p>The deadline is the reason this exists. Thirteen months after the last payment a
 * claim is out of time, and someone who only realises in month fourteen has lost the
 * right to it. The app already holds the dates, so it can say how long is left.
 *
 * <p>What it deliberately does not do is decide that a payment was a scam. It cannot:
 * the feed does not say which rail the money went over, who received it, or what they
 * intended. Everything the answer turns on is asked of the user.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ScamClaimService {

    /**
     * How a bank tends to label money sent to a person rather than paid to a shop.
     * Deliberately loose: a name this misses is still checkable by hand, and a name it
     * catches wrongly costs the user nothing but a glance.
     */
    private static final Pattern LOOKS_LIKE_A_TRANSFER = Pattern.compile(
            "\\b(faster payment|fp to|bank transfer|transfer to|payment to|sent to|bank giro|"
                    + "standing order|mobile payment|pay person|to a person)\\b",
            Pattern.CASE_INSENSITIVE);

    /** "J PATEL", "MR A SMITH": initials and a surname, which shops do not use. */
    private static final Pattern LOOKS_LIKE_A_PERSON = Pattern.compile(
            "^(MR|MRS|MS|MISS|DR)?\\s*[A-Z](\\s|\\.)?[A-Z]?\\s+[A-Z][A-Z'\\-]{1,19}$");

    private static final String TRANSFER_CATEGORY = "transfer";

    private final TransactionRepository transactions;
    private final BankAccountRepository accounts;
    private final Clock clock;

    /**
     * Transfers still inside the thirteen-month window, soonest deadline first, so the
     * ones about to run out sit at the top.
     */
    @Transactional(readOnly = true)
    public List<ScamClaimCandidate> candidates(User user) {
        LocalDate today = LocalDate.now(clock);
        List<BankAccount> userAccounts = accounts.findByUser(user);
        if (userAccounts.isEmpty()) {
            return List.of();
        }
        return transactions.findByBankAccountInOrderByTransactionDateDesc(userAccounts).stream()
                .filter(tx -> tx.getAmount() != null && tx.getAmount().signum() > 0)
                .filter(tx -> !Boolean.TRUE.equals(tx.getPending()))
                .filter(tx -> !tx.getTransactionDate().isBefore(ScamClaimRules.RULES_START))
                .filter(tx -> !ScamClaimRules.claimDeadline(tx.getTransactionDate()).isBefore(today))
                .flatMap(tx -> reasonFor(tx).stream().map(reason -> toCandidate(tx, reason, today)))
                .sorted((a, b) -> Long.compare(a.daysLeftToClaim(), b.daysLeftToClaim()))
                .toList();
    }

    /** What the rules say, given what the user has told us. */
    public ScamClaimAssessment check(ScamClaimCheckRequest request) {
        LocalDate today = LocalDate.now(clock);
        ScamClaimRules.Facts facts = new ScamClaimRules.Facts(
                request.paymentDates(),
                request.amount(),
                request.rail(),
                request.claimant(),
                request.nature(),
                request.destination(),
                request.vulnerable(),
                request.sendingFirmCovered(),
                today);
        ScamClaimAssessment assessment = ScamClaimAssessment.from(ScamClaimRules.assess(facts), today);
        // Worth knowing how often people reach for this, and how many are already too
        // late, without recording what was paid or to whom.
        log.info("Scam claim check: covered={} inTime={} daysLeft={} payments={}",
                assessment.covered(), assessment.inTime(), assessment.daysLeftToClaim(),
                request.paymentDates().size());
        return assessment;
    }

    private ScamClaimCandidate toCandidate(Transaction tx, String reason, LocalDate today) {
        LocalDate deadline = ScamClaimRules.claimDeadline(tx.getTransactionDate());
        return new ScamClaimCandidate(
                tx.getId(),
                tx.getTransactionDate(),
                MerchantNames.display(tx.getName()),
                tx.getAmount(),
                deadline,
                java.time.temporal.ChronoUnit.DAYS.between(today, deadline),
                reason);
    }

    /** Why this payment was picked out, or nothing if it was not. */
    private java.util.Optional<String> reasonFor(Transaction tx) {
        String name = tx.getName() == null ? "" : tx.getName().trim();
        String category = Spending.categoryOf(tx).toLowerCase(Locale.UK);

        if (LOOKS_LIKE_A_TRANSFER.matcher(name).find()) {
            return java.util.Optional.of("Your bank labelled this as a transfer rather than a purchase.");
        }
        if (category.contains(TRANSFER_CATEGORY)) {
            return java.util.Optional.of("It is filed under transfers.");
        }
        if (LOOKS_LIKE_A_PERSON.matcher(name).matches()) {
            return java.util.Optional.of("The name reads like a person rather than a shop.");
        }
        return java.util.Optional.empty();
    }
}
