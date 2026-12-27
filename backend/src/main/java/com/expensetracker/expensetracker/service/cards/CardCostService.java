package com.expensetracker.expensetracker.service.cards;

import com.expensetracker.expensetracker.config.ResourceNotFoundException;
import com.expensetracker.expensetracker.dto.CardCostReport;
import com.expensetracker.expensetracker.model.BankAccount;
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
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Gathers a card's record for {@link CardCost}, which does the sums and knows nothing about the database.
 *
 * <p>Nothing is stored. The rate and the minimum payment a user types in are used for that one answer
 * and forgotten, so this needs no table and holds nothing new about anybody.
 */
@Service
@RequiredArgsConstructor
public class CardCostService {

    /** What the FCA requires at least (CONC 6.7.5R): the interest, plus 1% of what is owed. */
    static final BigDecimal MINIMUM_PERCENT = new BigDecimal("1");
    /** A common least payment among UK cards, not a rule. The screen says it is assumed. */
    static final BigDecimal MINIMUM_AMOUNT = new BigDecimal("25");

    private final BankAccountRepository bankAccountRepository;
    private final TransactionRepository transactionRepository;
    private final TransferService transferService;
    private final Clock clock;

    /** Anything left null is worked out or assumed. */
    public record Asked(BigDecimal rate, BigDecimal minimumPercent, BigDecimal minimumAmount, BigDecimal payment) {
        static final Asked NOTHING = new Asked(null, null, null, null);
    }

    /** Every credit card in pounds. The rule is a UK one, so a card in another currency has no answer here. */
    @Transactional(readOnly = true)
    public List<CardCostReport> all(User user) {
        List<BankAccount> accounts = bankAccountRepository.findByUser(user);
        return reports(user, accounts, accounts.stream().filter(CardCostService::isUkCard).toList(), Asked.NOTHING);
    }

    @Transactional(readOnly = true)
    public CardCostReport one(User user, Long accountId, Asked asked) {
        check("The interest rate", asked.rate(), "0", "200");
        check("The minimum percentage", asked.minimumPercent(), "0", "100");
        check("The minimum amount", asked.minimumAmount(), "0", "1000");
        check("The payment", asked.payment(), "1", "1000000");
        BankAccount card = bankAccountRepository.findByIdAndUser(accountId, user)
                .filter(CardCostService::isUkCard)
                .orElseThrow(() -> new ResourceNotFoundException("No such credit card"));
        return reports(user, bankAccountRepository.findByUser(user), List.of(card), asked).get(0);
    }

    private List<CardCostReport> reports(User user, List<BankAccount> accounts, List<BankAccount> cards, Asked asked) {
        if (cards.isEmpty()) return List.of();
        LocalDate today = LocalDate.now(clock);
        // A pending charge isn't in the balance yet and its amount can still change.
        Map<Long, List<Transaction>> byCard = transactionRepository
                .findByBankAccountInAndWithdrawnAtIsNullOrderByTransactionDateDesc(cards).stream()
                .filter(tx -> !Boolean.TRUE.equals(tx.getPending()))
                .collect(Collectors.groupingBy(tx -> tx.getBankAccount().getId()));
        // Money matched to another of the user's accounts is a payment whatever the bank called it.
        Set<Long> ownMoney = transferService.excludedTransactionIds(user, accounts.stream().map(BankAccount::getId).toList());

        BigDecimal percent = asked.minimumPercent() == null ? MINIMUM_PERCENT : asked.minimumPercent();
        BigDecimal amount = asked.minimumAmount() == null ? MINIMUM_AMOUNT : asked.minimumAmount();
        CardCost.Terms terms = new CardCost.Terms(monthlyPpm(asked.rate()), (int) pence(percent).longValue(),
                pence(amount), pence(asked.payment()));
        return cards.stream().map(card -> {
            List<CardLine> lines = byCard.getOrDefault(card.getId(), List.of()).stream()
                    .map(tx -> new CardLine(tx.getTransactionDate(), pence(tx.getAmount()), tx.getName(),
                            tx.getPlaidCategory(), ownMoney.contains(tx.getId())))
                    .toList();
            Long balance = pence(card.getCurrentBalance());
            return CardCostReport.of(card.getId(), card.getName(), balance, today,
                    CardCost.report(lines, balance, today, terms), new CardCostReport.Terms(percent, amount));
        }).toList();
    }

    private static boolean isUkCard(BankAccount account) {
        return "credit".equalsIgnoreCase(account.getType())
                && (account.getCurrency() == null || "GBP".equalsIgnoreCase(account.getCurrency()));
    }

    /** Statements quote a yearly rate with the compounding in it, so a month is its twelfth root and not a twelfth. */
    static Integer monthlyPpm(BigDecimal yearlyPercent) {
        if (yearlyPercent == null) return null;
        return (int) Math.round((Math.pow(1 + yearlyPercent.doubleValue() / 100, 1.0 / 12) - 1) * 1_000_000);
    }

    /** Hundredths: pounds to pence, and per cent to basis points. */
    private static Long pence(BigDecimal amount) {
        return amount == null ? null : amount.movePointRight(2).setScale(0, RoundingMode.HALF_UP).longValueExact();
    }

    private static void check(String what, BigDecimal value, String least, String most) {
        if (value != null && (value.compareTo(new BigDecimal(least)) < 0 || value.compareTo(new BigDecimal(most)) > 0)) {
            throw new IllegalArgumentException(what + " has to be between " + least + " and " + most);
        }
    }
}
