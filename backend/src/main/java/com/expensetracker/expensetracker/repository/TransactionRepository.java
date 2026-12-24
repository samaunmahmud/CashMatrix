package com.expensetracker.expensetracker.repository;

import com.expensetracker.expensetracker.model.BankAccount;
import com.expensetracker.expensetracker.model.Transaction;
import com.expensetracker.expensetracker.model.User;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface TransactionRepository extends JpaRepository<Transaction, Long> {
    List<Transaction> findByBankAccountInOrderByTransactionDateDesc(List<BankAccount> bankAccounts);

    /** Used when consent is withdrawn: the transactions go with the account. Returns how many. */
    @Transactional
    @Modifying
    int deleteByBankAccount(BankAccount bankAccount);

    List<Transaction> findByBankAccountInAndTransactionDateBetween(List<BankAccount> bankAccounts, LocalDate from, LocalDate to);
    Optional<Transaction> findByPlaidTransactionId(String plaidTransactionId);
    Optional<Transaction> findByIdAndBankAccountUser(Long id, User user);
}
