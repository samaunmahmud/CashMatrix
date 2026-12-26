package com.expensetracker.expensetracker.service;

import com.expensetracker.expensetracker.dto.BalanceForecast;
import com.expensetracker.expensetracker.dto.BalanceForecast.Change;
import com.expensetracker.expensetracker.dto.BalanceForecast.Day;
import com.expensetracker.expensetracker.dto.BalanceForecast.Payday;
import com.expensetracker.expensetracker.model.BankAccount;
import com.expensetracker.expensetracker.model.CalendarEvent;
import com.expensetracker.expensetracker.model.Transaction;
import com.expensetracker.expensetracker.model.User;
import com.expensetracker.expensetracker.repository.BankAccountRepository;
import com.expensetracker.expensetracker.repository.TransactionRepository;
import com.expensetracker.expensetracker.service.transfers.TransferService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

/**
 * The balance of the current accounts day by day, and what is safe to spend before payday.
 *
 * Starts from the bank's balance, takes off the calendar's bills and the usual everyday spending, and adds regular
 * income. Only what goes through these accounts counts: a subscription that is charged to a credit card doesn't
 * touch the balance on the day, so it is left out.
 */
@Service
@RequiredArgsConstructor
public class BalanceForecastService {

    static final int DAYS_AHEAD = 35;

    private final BankAccountRepository bankAccountRepository;
    private final TransactionRepository transactionRepository;
    private final SpendingForecastService spendingForecast;
    private final TransferService transferService;
    private final Clock clock;

    /** @return empty when no current account has a balance, or they are in different currencies */
    @Transactional(readOnly = true)
    public Optional<BalanceForecast> forecast(User user) {
        List<BankAccount> all = bankAccountRepository.findByUser(user);
        List<BankAccount> current = all.stream().filter(BalanceForecastService::isCurrent).toList();
        // Different currencies can't be added up.
        if (current.isEmpty() || current.stream().map(a -> String.valueOf(a.getCurrency())).distinct().count() > 1) return Optional.empty();

        LocalDate today = LocalDate.now(clock);
        LocalDate end = today.plusDays(DAYS_AHEAD);
        LocalDate paceFrom = YearMonth.from(today).minusMonths(SpendingForecastService.PACE_MONTHS).atDay(1);
        LocalDate incomeFrom = today.minusDays(RegularIncome.LOOK_BACK_DAYS);
        List<Transaction> history = transactionRepository.findByBankAccountInAndTransactionDateBetweenAndWithdrawnAtIsNull(
                all, paceFrom.isBefore(incomeFrom) ? paceFrom : incomeFrom, today);
        List<Long> currentIds = current.stream().map(BankAccount::getId).toList();
        // Only transfers whose both ends are current accounts are ignored here. Money swept
        // into savings has genuinely left the balance this forecast is about, so it stays.
        List<Transaction> through = TransferService.without(
                history.stream().filter(tx -> currentIds.contains(tx.getBankAccount().getId())).toList(),
                transferService.excludedTransactionIds(user, currentIds));

        List<CalendarEvent> bills = spendingForecast.bills(user).stream()
                .filter(bill -> !paidElsewhere(bill, history, currentIds)).toList();
        BigDecimal perDay = SpendingForecastService.everydayPerDay(
                through.stream().filter(tx -> !tx.getTransactionDate().isBefore(paceFrom)).toList(), spendingForecast.bills(user), today);

        LocalDate tomorrow = today.plusDays(1);
        Map<LocalDate, List<Change>> changes = new TreeMap<>();
        for (CalendarEvent bill : bills) {
            for (LocalDate date : SpendingForecastService.dueDates(bill, tomorrow, end)) {
                changes.computeIfAbsent(date, d -> new ArrayList<>()).add(new Change(bill.getTitle(), bill.getAmount().negate()));
            }
        }
        List<RegularIncome.Income> incomes = RegularIncome.expected(through.stream()
                .filter(tx -> !tx.getTransactionDate().isBefore(incomeFrom)).toList(), today, end);
        for (RegularIncome.Income income : incomes) {
            for (LocalDate date : income.dates()) {
                changes.computeIfAbsent(date, d -> new ArrayList<>()).add(new Change(income.name(), income.amount()));
            }
        }

        BigDecimal balance = current.stream().map(BankAccount::getCurrentBalance).reduce(BigDecimal.ZERO, BigDecimal::add);
        List<Day> days = days(balance, today, end, changes, perDay == null ? BigDecimal.ZERO : perDay);
        Payday payday = incomes.stream()
                .map(i -> new Payday(i.name(), i.dates().get(0), i.amount()))
                // Of two incomes that are both regular, the bigger one is the payday people plan around.
                .max(Comparator.comparing(Payday::amount)).orElse(null);

        LocalDate until = payday == null ? end : payday.date();
        List<Change> before = changes.entrySet().stream()
                .filter(e -> e.getKey().isBefore(until))
                .flatMap(e -> e.getValue().stream()).filter(c -> c.amount().signum() < 0).toList();
        BigDecimal billsBefore = before.stream().map(c -> c.amount().negate()).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal safe = balance.subtract(billsBefore);
        long daysLeft = Math.max(1, ChronoUnit.DAYS.between(today, until));

        return Optional.of(new BalanceForecast(balance, current.get(0).getCurrency(), days,
                days.stream().min(Comparator.comparing(Day::balance)).orElseThrow(), payday, until, billsBefore, before.size(), safe,
                safe.max(BigDecimal.ZERO).divide(BigDecimal.valueOf(daysLeft), 2, RoundingMode.DOWN), perDay));
    }

    private static List<Day> days(BigDecimal start, LocalDate today, LocalDate end, Map<LocalDate, List<Change>> changes, BigDecimal perDay) {
        List<Day> days = new ArrayList<>();
        BigDecimal balance = start;
        days.add(new Day(today, balance, List.of()));
        for (LocalDate date = today.plusDays(1); !date.isAfter(end); date = date.plusDays(1)) {
            List<Change> onDay = changes.getOrDefault(date, List.of());
            balance = balance.subtract(perDay).add(onDay.stream().map(Change::amount).reduce(BigDecimal.ZERO, BigDecimal::add));
            days.add(new Day(date, balance.setScale(2, RoundingMode.HALF_UP), onDay));
        }
        return days;
    }

    // "Current account" is what the bank calls checking; savings aren't for spending.
    private static boolean isCurrent(BankAccount account) {
        return "depository".equalsIgnoreCase(account.getType()) && !"savings".equalsIgnoreCase(account.getSubtype())
                && account.getCurrentBalance() != null;
    }

    /** Whether the bill was last charged to another account, such as a credit card. */
    private static boolean paidElsewhere(CalendarEvent bill, List<Transaction> history, List<Long> currentIds) {
        List<String> words = BillMatcher.words(bill.getTitle());
        return history.stream()
                .filter(Spending::isSpending)
                .filter(tx -> BillMatcher.sharesWord(words, tx.getName()))
                .max(Comparator.comparing(Transaction::getTransactionDate))
                .map(tx -> !currentIds.contains(tx.getBankAccount().getId()))
                .orElse(false);
    }
}
