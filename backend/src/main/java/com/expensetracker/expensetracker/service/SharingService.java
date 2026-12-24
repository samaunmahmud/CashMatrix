package com.expensetracker.expensetracker.service;

import com.expensetracker.expensetracker.config.ResourceNotFoundException;
import com.expensetracker.expensetracker.model.*;
import com.expensetracker.expensetracker.repository.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Splitting a bill with the people you live with.
 *
 * <p>A flatshare's groceries go through one person's card. Until this existed the whole amount
 * counted as theirs, so a budget said they spent £900 on food when £600 of it belonged to somebody
 * else — and every forecast built on that figure was wrong in the same direction.
 *
 * <p>The people are names, not accounts. Most people splitting the shopping are not going to sign
 * up to somebody else's expense tracker, and asking them to is how a feature like this goes unused.
 * Nothing here sends anybody a message or asks them for money; it keeps a record the user can read
 * out when they next talk.
 */
@Service
@RequiredArgsConstructor
public class SharingService {

    /** Any more than this and a bill is not being split, it is being catered. */
    public static final int MAX_PEOPLE_PER_BILL = 20;

    private final HousemateRepository housemates;
    private final TransactionShareRepository shares;
    private final SettlementRepository settlements;
    private final TransactionRepository transactions;
    private final Clock clock;

    /** What one person's account with the user comes to. */
    public record Balance(Long housemateId, String name, BigDecimal theirShareOfBills,
                          BigDecimal settled, BigDecimal owed, int billsShared, String summary) {
    }

    /** One person's part of one bill, for showing on the transaction. */
    public record Share(Long housemateId, String name, BigDecimal amount) {
    }

    @Transactional
    public Housemate addPerson(User user, String name) {
        String tidied = tidy(name);
        return housemates.findByUserAndNameIgnoreCase(user, tidied).orElseGet(() -> {
            Housemate person = new Housemate();
            person.setUser(user);
            person.setName(tidied);
            person.setCreatedAt(clock.instant());
            return housemates.save(person);
        });
    }

    public List<Housemate> people(User user) {
        return housemates.findByUserOrderByNameAsc(user);
    }

    /**
     * Splits a transaction between the user and the people named, replacing any earlier split.
     *
     * @param byName how much of the bill belongs to each person, by name
     */
    @Transactional
    public List<Share> split(User user, Long transactionId, Map<String, BigDecimal> byName) {
        Transaction tx = transactions.findByIdAndBankAccountUser(transactionId, user)
                .orElseThrow(() -> new ResourceNotFoundException("Transaction not found"));
        if (byName.size() > MAX_PEOPLE_PER_BILL) {
            throw bad("A bill can be split between at most " + MAX_PEOPLE_PER_BILL + " people.");
        }

        BigDecimal whole = tx.getAmount().abs();
        BigDecimal splitOff = BigDecimal.ZERO;
        Map<Housemate, BigDecimal> parts = new LinkedHashMap<>();
        for (Map.Entry<String, BigDecimal> entry : byName.entrySet()) {
            BigDecimal part = entry.getValue();
            if (part == null || part.signum() <= 0) {
                throw bad("Each person's share has to be more than nothing.");
            }
            parts.put(addPerson(user, entry.getKey()), part.setScale(2, RoundingMode.HALF_UP));
            splitOff = splitOff.add(part);
        }
        // More than the bill cannot be owed on it. Equal to the bill is allowed: somebody else's
        // shopping on your card happens, and then none of it is yours.
        if (splitOff.setScale(2, RoundingMode.HALF_UP).compareTo(whole) > 0) {
            throw bad("That splits £" + splitOff.setScale(2, RoundingMode.HALF_UP).toPlainString()
                    + " off a bill of £" + whole.toPlainString() + ".");
        }

        // The delete has to reach the database before the inserts. Hibernate orders inserts
        // before deletes within a transaction, so without this a split that replaces an earlier
        // one trips the unique constraint instead of replacing it.
        shares.deleteByTransaction(tx);
        shares.flush();
        List<Share> saved = new ArrayList<>();
        parts.forEach((person, amount) -> {
            TransactionShare share = new TransactionShare();
            share.setTransaction(tx);
            share.setHousemate(person);
            share.setAmount(amount);
            share.setCreatedAt(clock.instant());
            shares.save(share);
            saved.add(new Share(person.getId(), person.getName(), amount));
        });
        return saved;
    }

    /** Splits a bill evenly between the user and the people named, which is the usual case. */
    @Transactional
    public List<Share> splitEvenly(User user, Long transactionId, List<String> names) {
        Transaction tx = transactions.findByIdAndBankAccountUser(transactionId, user)
                .orElseThrow(() -> new ResourceNotFoundException("Transaction not found"));
        if (names.isEmpty()) {
            throw bad("Name at least one person to split it with.");
        }
        int ways = names.size() + 1;                       // the others, and the user
        BigDecimal whole = tx.getAmount().abs();
        BigDecimal each = whole.divide(BigDecimal.valueOf(ways), 2, RoundingMode.DOWN);
        // Rounding down leaves a penny or two over; the user keeps them rather than quietly
        // charging a flatmate an extra penny for the arithmetic.
        Map<String, BigDecimal> byName = new LinkedHashMap<>();
        for (String name : names) {
            byName.merge(tidy(name), each, BigDecimal::add);
        }
        return split(user, transactionId, byName);
    }

    @Transactional
    public void unsplit(User user, Long transactionId) {
        Transaction tx = transactions.findByIdAndBankAccountUser(transactionId, user)
                .orElseThrow(() -> new ResourceNotFoundException("Transaction not found"));
        shares.deleteByTransaction(tx);
    }

    /** Who owes what, worst first. */
    public List<Balance> balances(User user) {
        List<Balance> all = new ArrayList<>();
        for (Housemate person : housemates.findByUserOrderByNameAsc(user)) {
            BigDecimal theirShare = shares.owedBy(person);
            BigDecimal paid = settlements.paidBy(person);
            BigDecimal owed = theirShare.subtract(paid);
            all.add(new Balance(person.getId(), person.getName(), theirShare, paid, owed,
                    (int) shares.countByHousemate(person), summarise(person.getName(), owed)));
        }
        all.sort((a, b) -> b.owed().compareTo(a.owed()));
        return all;
    }

    /** Records money handed over. Positive when they paid the user, negative when the user paid them. */
    @Transactional
    public Settlement settle(User user, Long housemateId, BigDecimal amount, LocalDate on, String note) {
        Housemate person = housemates.findByIdAndUser(housemateId, user)
                .orElseThrow(() -> new ResourceNotFoundException("Person not found"));
        if (amount == null || amount.signum() == 0) {
            throw bad("A settlement of nothing is not a settlement.");
        }
        Settlement settlement = new Settlement();
        settlement.setHousemate(person);
        settlement.setAmount(amount.setScale(2, RoundingMode.HALF_UP));
        settlement.setSettledOn(on == null ? LocalDate.now(clock) : on);
        settlement.setNote(note == null || note.isBlank() ? null : note.trim());
        settlement.setCreatedAt(clock.instant());
        return settlements.save(settlement);
    }

    /** The shares on these transactions, for showing beside them. */
    public Map<Long, List<Share>> sharesOn(List<Transaction> list) {
        Map<Long, List<Share>> byTransaction = new LinkedHashMap<>();
        if (list.isEmpty()) {
            return byTransaction;
        }
        for (TransactionShare share : shares.findByTransactionIn(list)) {
            byTransaction.computeIfAbsent(share.getTransaction().getId(), id -> new ArrayList<>())
                    .add(new Share(share.getHousemate().getId(), share.getHousemate().getName(), share.getAmount()));
        }
        return byTransaction;
    }

    private static String summarise(String name, BigDecimal owed) {
        int direction = owed.signum();
        if (direction == 0) {
            return name + " is square with you.";
        }
        return direction > 0
                ? name + " owes you £" + owed.toPlainString() + "."
                : "You owe " + name + " £" + owed.negate().toPlainString() + ".";
    }

    private static String tidy(String name) {
        if (name == null || name.isBlank()) {
            throw bad("A person needs a name.");
        }
        String tidied = name.trim().replaceAll("\\s+", " ");
        if (tidied.length() > 60) {
            throw bad("That name is too long.");
        }
        return tidied;
    }

    private static ResponseStatusException bad(String why) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, why);
    }
}
