package com.expensetracker.expensetracker.service.cancelled;

import com.expensetracker.expensetracker.config.ResourceNotFoundException;
import com.expensetracker.expensetracker.dto.CancellationRequest;
import com.expensetracker.expensetracker.dto.StillChargingReport;
import com.expensetracker.expensetracker.model.BankAccount;
import com.expensetracker.expensetracker.model.Cancellation;
import com.expensetracker.expensetracker.model.Transaction;
import com.expensetracker.expensetracker.model.User;
import com.expensetracker.expensetracker.repository.BankAccountRepository;
import com.expensetracker.expensetracker.repository.CalendarEventRepository;
import com.expensetracker.expensetracker.repository.CancellationRepository;
import com.expensetracker.expensetracker.repository.TransactionRepository;
import com.expensetracker.expensetracker.service.Spending;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;

/**
 * Records a cancellation and checks the bank feed against it.
 *
 * <p>Gathering only: the judgement is in {@link StillCharging}, which has no database in it and can
 * be checked on its own.
 */
@Service
@RequiredArgsConstructor
public class CancellationService {

    private final CancellationRepository cancellations;
    private final CalendarEventRepository events;
    private final BankAccountRepository accounts;
    private final TransactionRepository transactions;
    private final Clock clock;

    @Transactional
    public StillChargingReport record(User user, CancellationRequest request) {
        Cancellation cancellation = new Cancellation();
        cancellation.setUser(user);
        if (request.eventId() != null) {
            cancellation.setEvent(events.findById(request.eventId())
                    .filter(event -> event.getUser().getId().equals(user.getId()))
                    .orElseThrow(() -> new ResourceNotFoundException("Calendar entry not found")));
        }
        cancellation.setMerchant(request.merchant().trim());
        cancellation.setUsualAmount(request.usualAmount());
        cancellation.setDaysBetween(request.daysBetween());
        cancellation.setBillsInAdvance(request.billsInAdvance());
        cancellation.setCancelledOn(request.cancelledOn());
        cancellation.setFinalExpected(request.finalExpected());
        cancellation.setNote(request.note());
        cancellation.setRecordedAt(clock.instant());
        return report(user, cancellations.save(cancellation));
    }

    /** Every cancellation on record, newest first, each checked against the feed. */
    @Transactional(readOnly = true)
    public List<StillChargingReport> all(User user) {
        return cancellations.findByUserOrderByCancelledOnDesc(user).stream()
                .map(cancellation -> report(user, cancellation))
                .toList();
    }

    @Transactional(readOnly = true)
    public StillChargingReport one(User user, Long id) {
        return report(user, cancellations.findByIdAndUser(id, user)
                .orElseThrow(() -> new ResourceNotFoundException("Cancellation not found")));
    }

    @Transactional
    public void forget(User user, Long id) {
        cancellations.delete(cancellations.findByIdAndUser(id, user)
                .orElseThrow(() -> new ResourceNotFoundException("Cancellation not found")));
    }

    private StillChargingReport report(User user, Cancellation cancellation) {
        List<BankAccount> own = accounts.findByUser(user);
        List<StillCharging.Charge> charges = own.isEmpty() ? List.of()
                : transactions.findByBankAccountInAndTransactionDateBetweenAndWithdrawnAtIsNull(
                        own, cancellation.getCancelledOn(), LocalDate.now(clock)).stream()
                .filter(Spending::isSpending)
                .map(CancellationService::charge)
                .toList();

        StillCharging.Subscription subscription = new StillCharging.Subscription(
                cancellation.getMerchant(), cancellation.getUsualAmount().doubleValue(),
                cancellation.getDaysBetween(), cancellation.isBillsInAdvance());
        StillCharging.Cancellation when = new StillCharging.Cancellation(
                cancellation.getCancelledOn(),
                cancellation.getFinalExpected() == null ? null : cancellation.getFinalExpected().doubleValue(),
                cancellation.getNote());

        StillCharging.Report report = StillCharging.read(subscription, when, charges);

        return new StillChargingReport(
                cancellation.getId(), cancellation.getMerchant(), cancellation.getCancelledOn(),
                cancellation.isBillsInAdvance(), cancellation.getNote(),
                report.charges().stream()
                        .map(judged -> new StillChargingReport.Charge(
                                judged.charge().on(), money(judged.charge().amount()),
                                judged.charge().description(), judged.verdict().name(),
                                judged.coversFrom(), judged.coversUntil(), judged.why()))
                        .toList(),
                money(report.owed()), money(report.arguable()),
                report.wrongCount(), report.arguableCount(),
                report.summary(), report.limitation());
    }

    /**
     * The statement name is kept as the bank wrote it rather than tidied, because that is the
     * string somebody has to find on their own statement when they complain.
     */
    private static StillCharging.Charge charge(Transaction tx) {
        String description = tx.getName() == null ? "" : tx.getName();
        return new StillCharging.Charge(tx.getTransactionDate(),
                Math.abs(tx.getAmount().doubleValue()), description);
    }

    private static BigDecimal money(double amount) {
        return BigDecimal.valueOf(amount).setScale(2, RoundingMode.HALF_UP);
    }
}
