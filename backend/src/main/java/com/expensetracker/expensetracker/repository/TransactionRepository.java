package com.expensetracker.expensetracker.repository;

import com.expensetracker.expensetracker.model.BankAccount;
import com.expensetracker.expensetracker.model.Transaction;
import com.expensetracker.expensetracker.model.User;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface TransactionRepository extends JpaRepository<Transaction, Long> {
    List<Transaction> findByBankAccountInOrderByTransactionDateDesc(List<BankAccount> bankAccounts);
    List<Transaction> findByBankAccountInAndTransactionDateBetween(List<BankAccount> bankAccounts, LocalDate from, LocalDate to);
    Optional<Transaction> findByPlaidTransactionId(String plaidTransactionId);
    /** A statement entry already imported: its bank reference, in the account it belongs to. */
    Optional<Transaction> findByBankAccountAndExternalRef(BankAccount bankAccount, String externalRef);

    /** Everything already on the account over the statement's own period, for matching what has no reference. */
    List<Transaction> findByBankAccountAndTransactionDateBetween(BankAccount bankAccount, LocalDate from, LocalDate to);
    Optional<Transaction> findByIdAndBankAccountUser(Long id, User user);
}
