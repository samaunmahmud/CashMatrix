package com.expensetracker.expensetracker.service.trough;

import com.expensetracker.expensetracker.dto.BalanceForecast;
import com.expensetracker.expensetracker.dto.TroughForecast;
import com.expensetracker.expensetracker.model.BankAccount;
import com.expensetracker.expensetracker.model.CalendarEvent;
import com.expensetracker.expensetracker.model.Transaction;
import com.expensetracker.expensetracker.model.User;
import com.expensetracker.expensetracker.repository.BankAccountRepository;
import com.expensetracker.expensetracker.repository.TransactionRepository;
import com.expensetracker.expensetracker.service.BalanceForecastService;
import com.expensetracker.expensetracker.service.RegularIncome;
import com.expensetracker.expensetracker.service.SpendingForecastService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Whether the balance goes under in the gap before payday.
 *
 * <p>This is the question the day-by-day forecast cannot answer. That one draws a single line
 * through the average day's spending, which lands near the middle of what might happen — so being
 * shown a comfortable number says nothing about how often it goes wrong.
 *
 * <p>What it is aimed at is a timing problem rather than a spending one. A household whose month
 * balances perfectly still goes under for the few days between the last bill and the next payday,
 * and the fees land per item on the day it happens, not at the end of the month.
 */
@Service
@RequiredArgsConstructor
public class TroughService {

    /** How far back the spending record is read. Long enough to draw from, recent enough to apply. */
    static final int LOOK_BACK_DAYS = 120;

    private final BankAccountRepository bankAccountRepository;
    private final TransactionRepository transactionRepository;
    private final BalanceForecastService balanceForecast;
    private final SpendingForecastService spendingForecast;
    private final Clock clock;

    /** @return empty when there is no balance to start from, or the accounts are in different currencies */
    @Transactional(readOnly = true)
    public Optional<TroughForecast> forecast(User user) {
        Optional<BalanceForecast> line = balanceForecast.forecast(user);
        if (line.isEmpty()) {
            return Optional.empty();
        }
        BalanceForecast forecast = line.get();
        LocalDate today = LocalDate.now(clock);
        LocalDate until = forecast.safeUntil();

        List<TroughRisk.Change> changes = new ArrayList<>();
        for (BalanceForecast.Day day : forecast.days()) {
            for (BalanceForecast.Change change : day.change()) {
                changes.add(new TroughRisk.Change(day.date(), change.name(), change.amount().doubleValue()));
            }
        }

        DailySpending.Observed observed = observe(user, today);
        double balance = forecast.balance().doubleValue();
        // The seed is the account and the day, so the answer is the same all day and moves on when
        // the facts do. A figure about somebody's money should not jitter between page loads.
        long seed = (user.getId() == null ? 0L : user.getId()) * 1_000_003L + today.toEpochDay();

        TroughRisk.Risk risk = TroughRisk.assess(balance, changes, observed, today, until, seed);
        List<BillShift.Move> moves = BillShift.options(balance, changes, observed, today, until,
                forecast.payday() == null ? null : forecast.payday().date(), seed);

        return Optional.of(new TroughForecast(
                percent(risk.chanceUnder()), percent(risk.low()), percent(risk.high()),
                money(risk.middleTrough()), money(risk.badTrough()), money(risk.goodTrough()),
                forecast.lowest().balance(),
                risk.likeliestDay(), risk.firstUnderDay(), until,
                forecast.payday() == null ? null : forecast.payday().date(),
                forecast.currency(), risk.runs(), risk.certain(),
                observed.days(), observed.quiet(),
                headline(risk, forecast, moves),
                moves.stream().map(TroughService::move).toList(),
                notes(risk, observed, moves)));
    }

    /** Everyday spending, one figure per day, with the bills already taken out. */
    private DailySpending.Observed observe(User user, LocalDate today) {
        LocalDate from = today.minusDays(LOOK_BACK_DAYS);
        LocalDate to = today.minusDays(1);
        List<BankAccount> accounts = bankAccountRepository.findByUser(user);
        if (accounts.isEmpty()) {
            return DailySpending.observe(List.of(), from, to);
        }
        List<Transaction> history = transactionRepository
                .findByBankAccountInAndTransactionDateBetweenAndWithdrawnAtIsNull(accounts, from, to);
        List<CalendarEvent> bills = spendingForecast.bills(user);
        List<DailySpending.Spend> spends = SpendingForecastService.everydayOnly(history, bills).stream()
                .map(tx -> new DailySpending.Spend(tx.getTransactionDate(), Math.abs(tx.getAmount().doubleValue())))
                .toList();
        return DailySpending.observe(spends, from, to);
    }

    private static String headline(TroughRisk.Risk risk, BalanceForecast forecast, List<BillShift.Move> moves) {
        String currency = forecast.currency();
        if (risk.certain()) {
            return risk.chanceUnder() > 0
                    ? "On the bills alone, the balance goes under on " + risk.firstUnderDay() + "."
                    : "On the bills alone the balance stays positive. There is not enough of a spending record "
                            + "to say how likely that is once everyday spending is counted.";
        }
        if (!risk.worthSaying()) {
            return "The balance holds up. In " + percent(risk.chanceUnder()).setScale(0, RoundingMode.HALF_UP)
                    + " futures in a hundred it still goes under, which is about as safe as this gets.";
        }
        String warning = "In about " + percent(risk.chanceUnder()).setScale(0, RoundingMode.HALF_UP)
                + " futures in a hundred the balance goes under before " + forecast.safeUntil()
                + ", usually around " + risk.firstUnderDay() + ".";
        Optional<BillShift.Move> best = moves.stream().filter(BillShift.Move::worthSuggesting).findFirst();
        return best.map(move -> warning + " Moving the " + currency + money(move.amount()).setScale(0, RoundingMode.HALF_UP)
                        + " " + move.name() + " from " + move.due() + " to " + move.moveTo()
                        + " would take most of that away.")
                .orElse(warning);
    }

    private static List<String> notes(TroughRisk.Risk risk, DailySpending.Observed observed, List<BillShift.Move> moves) {
        List<String> notes = new ArrayList<>();
        if (!risk.certain()) {
            notes.add("The everyday spending in these futures is drawn from your own last "
                    + observed.days() + " days, in whole weeks so the weekly rhythm survives. It assumes the "
                    + "coming weeks look like the recent ones, which a holiday or a birthday breaks.");
        }
        if (!observed.enough()) {
            notes.add("There is not enough of a spending record to draw from yet — "
                    + observed.spendingDays() + " days with anything spent on them, over "
                    + observed.days() + " — so only the bills and income with known dates are counted. "
                    + "The real low point will be lower than this.");
        }
        if (moves.stream().anyMatch(move -> !move.movable())) {
            notes.add("Rent, loans and council tax are shown but never suggested: a landlord or a lender will "
                    + "not move a date to suit a cash-flow chart. They are listed because they explain where "
                    + "the trouble comes from.");
        }
        notes.add("Only money going through your current accounts counts. A bill charged to a credit card does "
                + "not touch the balance on the day.");
        return List.copyOf(notes);
    }

    private static TroughForecast.Move move(BillShift.Move move) {
        return new TroughForecast.Move(move.name(), money(move.amount()), move.due(), move.moveTo(),
                percent(move.chanceThen()), money(move.troughThen()),
                BigDecimal.valueOf(move.helps()).setScale(1, RoundingMode.HALF_UP),
                percent(move.shareOfRisk()), move.movable(), move.worthSuggesting());
    }

    private static BigDecimal percent(double share) {
        return BigDecimal.valueOf(share * 100).setScale(1, RoundingMode.HALF_UP);
    }

    private static BigDecimal money(double amount) {
        if (Double.isNaN(amount) || Double.isInfinite(amount)) {
            return null;
        }
        return BigDecimal.valueOf(amount).setScale(2, RoundingMode.HALF_UP);
    }
}
