package com.expensetracker.expensetracker.repository;

import com.expensetracker.expensetracker.model.BankAccount;
import com.expensetracker.expensetracker.model.Transaction;
import com.expensetracker.expensetracker.model.User;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface TransactionRepository extends JpaRepository<Transaction, Long> {
    /**
     * Every transaction on these accounts, withdrawn ones included, for showing the user their list.
     * A charge the bank has taken back is still something they saw, so it stays on the screen with a
     * mark on it rather than disappearing. Anything that adds money up wants one of the two methods
     * below instead.
     */
    List<Transaction> findByBankAccountInOrderByTransactionDateDesc(List<BankAccount> bankAccounts);

    /** The same, without the transactions the bank has withdrawn: for anything that totals money. */
    List<Transaction> findByBankAccountInAndWithdrawnAtIsNullOrderByTransactionDateDesc(List<BankAccount> bankAccounts);

    List<Transaction> findByBankAccountInAndTransactionDateBetweenAndWithdrawnAtIsNull(List<BankAccount> bankAccounts, LocalDate from, LocalDate to);

    /** Used when consent is withdrawn: the transactions go with the account. Returns how many. */
    @Transactional
    @Modifying
    int deleteByBankAccount(BankAccount bankAccount);

    Optional<Transaction> findByPlaidTransactionId(String plaidTransactionId);
    /** A statement entry already imported: its bank reference, in the account it belongs to. */
    Optional<Transaction> findByBankAccountAndExternalRef(BankAccount bankAccount, String externalRef);

    /** Everything already on the account over the statement's own period, for matching what has no reference. */
    List<Transaction> findByBankAccountAndTransactionDateBetween(BankAccount bankAccount, LocalDate from, LocalDate to);
    Optional<Transaction> findByIdAndBankAccountUser(Long id, User user);

    /**
     * Transactions on one account first stored after a moment, whatever they are dated. The balance
     * check counts money by when it turned up, not by the day it happened: a card payment made on
     * Friday can land on Tuesday, and counting it by its date would make a healthy account look
     * short every weekend.
     */
    List<Transaction> findByBankAccountAndCreatedAtAfter(BankAccount bankAccount, Instant since);

    /** What one sync re-read, so anything of ours it did not mention can be looked at. */
    List<Transaction> findByBankAccountAndTransactionDateBetweenAndWithdrawnAtIsNull(
            BankAccount bankAccount, LocalDate from, LocalDate to);
}
