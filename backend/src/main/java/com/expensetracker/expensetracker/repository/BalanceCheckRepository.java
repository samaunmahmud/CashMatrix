package com.expensetracker.expensetracker.repository;

import com.expensetracker.expensetracker.model.BalanceCheck;
import com.expensetracker.expensetracker.model.BankAccount;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface BalanceCheckRepository extends JpaRepository<BalanceCheck, Long> {

    Optional<BalanceCheck> findFirstByBankAccountOrderByCheckedAtDesc(BankAccount bankAccount);

    List<BalanceCheck> findByBankAccountInOrderByCheckedAtDesc(List<BankAccount> bankAccounts);

    void deleteByBankAccount(BankAccount bankAccount);
}
