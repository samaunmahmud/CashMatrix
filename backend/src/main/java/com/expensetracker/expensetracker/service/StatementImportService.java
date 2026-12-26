package com.expensetracker.expensetracker.service;

import com.expensetracker.expensetracker.model.BankAccount;
import com.expensetracker.expensetracker.model.Transaction;
import com.expensetracker.expensetracker.model.User;
import com.expensetracker.expensetracker.repository.BankAccountRepository;
import com.expensetracker.expensetracker.repository.TransactionRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.InputStream;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Brings a camt.053 statement into an account of its own, for a bank Plaid does not cover or a bank
 * the user would rather not connect.
 *
 * <p>Two things decide whether this can be trusted. The first is that importing the same file twice
 * must not double anyone's money: statements overlap by design, so an entry is matched on the bank's
 * own reference, and where a file gives none, on the amount, the date and the description against
 * what the account already holds. The second is that the import either adds up or says it does not:
 * a statement carries its own opening and closing balance, and if they disagree with the entries
 * between them, the user is told rather than left with a quietly wrong balance.
 */
@Service
public class StatementImportService {

    private static final Logger log = LoggerFactory.getLogger(StatementImportService.class);

    public static final String SOURCE = "STATEMENT";

    /**
     * What one import did.
     *
     * @param imported    entries saved as new transactions
     * @param alreadyHad  entries the account already held, from an earlier file or from Plaid
     * @param pending     entries the statement had not booked, which are not money that has moved
     * @param balanced    whether the file's own opening and closing balances agree with its entries
     */
    public record Result(String accountName, Long accountId, String iban, String currency, LocalDate from,
                         LocalDate to, int imported, int alreadyHad, int pending, boolean balanced,
                         BigDecimal closingBalance, String note) {
    }

    private final BankAccountRepository bankAccountRepository;
    private final TransactionRepository transactionRepository;
    private final CategoryRuleService categoryRuleService;

    public StatementImportService(BankAccountRepository bankAccountRepository,
                                  TransactionRepository transactionRepository,
                                  CategoryRuleService categoryRuleService) {
        this.bankAccountRepository = bankAccountRepository;
        this.transactionRepository = transactionRepository;
        this.categoryRuleService = categoryRuleService;
    }

    /** Imports every statement in one camt.053 file. */
    @Transactional
    public List<Result> importCamt053(User user, InputStream xml) {
        List<Camt053Parser.Statement> statements = Camt053Parser.parse(xml);
        List<Result> results = new ArrayList<>();
        for (Camt053Parser.Statement statement : statements) {
            results.add(importStatement(user, statement));
        }
        return results;
    }

    private Result importStatement(User user, Camt053Parser.Statement statement) {
        BankAccount account = accountFor(user, statement);
        LocalDate from = earliest(statement);
        LocalDate to = latest(statement);

        List<Transaction> existing = from == null ? List.of()
                : transactionRepository.findByBankAccountAndTransactionDateBetween(account, from, to);
        Set<String> seen = new HashSet<>();
        for (Transaction transaction : existing) {
            seen.add(fingerprint(transaction.getAmount(), transaction.getTransactionDate(), transaction.getName()));
        }

        var rules = categoryRuleService.rulesFor(user);
        int imported = 0;
        int alreadyHad = 0;
        for (Camt053Parser.Entry entry : statement.entries()) {
            // CashMatrix keeps Plaid's convention: money out is positive. camt.053 is the other way
            // round, so every entry turns over on the way in.
            BigDecimal amount = entry.amount().negate();
            String fingerprint = fingerprint(amount, entry.bookedOn(), entry.description());
            if (alreadyHere(account, entry, fingerprint, seen)) {
                alreadyHad++;
                continue;
            }

            Transaction transaction = new Transaction();
            transaction.setBankAccount(account);
            transaction.setAmount(amount);
            transaction.setName(entry.description());
            transaction.setTransactionDate(entry.bookedOn());
            transaction.setPending(false);
            transaction.setExternalRef(entry.reference());
            transaction.setSource(SOURCE);
            String rule = rules.get(MerchantNames.key(entry.description()));
            if (rule != null) {
                transaction.setUserCategory(rule);
            }
            transactionRepository.save(transaction);
            seen.add(fingerprint);
            imported++;
        }

        if (statement.closingBalance() != null) {
            account.setCurrentBalance(statement.closingBalance());
            account.setBalanceUpdatedAt(java.time.Instant.now());
        }
        account.setTransactionsSyncedAt(java.time.Instant.now());
        bankAccountRepository.save(account);

        boolean balanced = statement.balances();
        if (!balanced && statement.openingBalance() != null && statement.closingBalance() != null) {
            log.warn("Statement {} for account {} does not add up: {} + {} != {}", statement.identification(),
                    account.getId(), statement.openingBalance(), statement.movement(), statement.closingBalance());
        }
        return new Result(account.getName(), account.getId(), account.getIban(), statement.currency(),
                statement.from() == null ? from : statement.from(), statement.to() == null ? to : statement.to(),
                imported, alreadyHad, statement.pendingEntries(), balanced, statement.closingBalance(),
                note(statement, imported, alreadyHad, balanced));
    }

    /**
     * An entry is already here when the bank's own reference is, or — for a file that gives no
     * reference — when the same amount, day and description are. The second rule can only be as good
     * as the file: two identical charges on one day with no reference are one entry to it.
     */
    private boolean alreadyHere(BankAccount account, Camt053Parser.Entry entry, String fingerprint, Set<String> seen) {
        if (entry.reference() != null) {
            return transactionRepository.findByBankAccountAndExternalRef(account, entry.reference()).isPresent();
        }
        return seen.contains(fingerprint);
    }

    private static String fingerprint(BigDecimal amount, LocalDate on, String description) {
        String name = description == null ? "" : description.trim().toUpperCase(java.util.Locale.ROOT)
                .replaceAll("\\s+", " ");
        return amount.stripTrailingZeros().toPlainString() + "|" + on + "|" + name;
    }

    /** The statement's own account, made on the first import and added to on every one after. */
    private BankAccount accountFor(User user, Camt053Parser.Statement statement) {
        String iban = statement.iban();
        Optional<BankAccount> existing = iban == null ? Optional.empty()
                : bankAccountRepository.findByUserAndIban(user, iban);
        if (existing.isPresent()) {
            return existing.get();
        }
        BankAccount account = new BankAccount();
        account.setUser(user);
        account.setSource(SOURCE);
        account.setIban(iban);
        account.setName(name(statement));
        account.setOfficialName(statement.accountName());
        account.setType("depository");
        account.setCurrency(statement.currency());
        return bankAccountRepository.save(account);
    }

    private static String name(Camt053Parser.Statement statement) {
        if (statement.accountName() != null) {
            return statement.accountName();
        }
        String iban = statement.iban();
        return iban == null ? "Imported statement"
                : "Statement account " + iban.substring(Math.max(0, iban.length() - 4));
    }

    private static LocalDate earliest(Camt053Parser.Statement statement) {
        return statement.entries().stream().map(Camt053Parser.Entry::bookedOn).min(LocalDate::compareTo)
                .orElse(statement.from());
    }

    private static LocalDate latest(Camt053Parser.Statement statement) {
        return statement.entries().stream().map(Camt053Parser.Entry::bookedOn).max(LocalDate::compareTo)
                .orElse(statement.to());
    }

    /** What to tell the user in one line. */
    private static String note(Camt053Parser.Statement statement, int imported, int alreadyHad, boolean balanced) {
        if (!balanced && statement.openingBalance() != null && statement.closingBalance() != null) {
            return "This file does not add up: its own opening and closing balances are "
                    + statement.openingBalance() + " and " + statement.closingBalance()
                    + ", but the entries between them come to " + statement.movement()
                    + ". The transactions were imported; check the file against your bank.";
        }
        if (imported == 0 && alreadyHad > 0) {
            return "Every entry in this file was already here.";
        }
        if (statement.pendingEntries() > 0) {
            return "Entries the bank had not booked yet were left out; they arrive with the next statement.";
        }
        return null;
    }
}
