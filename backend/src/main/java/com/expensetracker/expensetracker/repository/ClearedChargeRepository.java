package com.expensetracker.expensetracker.repository;

import com.expensetracker.expensetracker.model.BankAccount;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.repository.query.Param;
import com.expensetracker.expensetracker.model.ClearedCharge;
import com.expensetracker.expensetracker.model.User;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.Set;

public interface ClearedChargeRepository extends JpaRepository<ClearedCharge, Long> {

    @Query("select c.transaction.id from ClearedCharge c where c.transaction.bankAccount.user = :user")
    Set<Long> findTransactionIds(User user);

    /** For when the user withdraws a bank: rows about its transactions have to go before they can. */
    @Modifying
    @Query("""
            delete from ClearedCharge x
            where x.transaction in (select t from Transaction t where t.bankAccount = :account)""")
    void deleteByAccount(@Param("account") BankAccount account);
}
