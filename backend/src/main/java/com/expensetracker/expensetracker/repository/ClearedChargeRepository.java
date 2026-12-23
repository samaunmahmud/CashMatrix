package com.expensetracker.expensetracker.repository;

import com.expensetracker.expensetracker.model.ClearedCharge;
import com.expensetracker.expensetracker.model.User;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.Set;

public interface ClearedChargeRepository extends JpaRepository<ClearedCharge, Long> {

    @Query("select c.transaction.id from ClearedCharge c where c.transaction.bankAccount.user = :user")
    Set<Long> findTransactionIds(User user);
}
