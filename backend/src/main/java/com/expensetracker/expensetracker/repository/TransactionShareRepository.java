package com.expensetracker.expensetracker.repository;

import com.expensetracker.expensetracker.model.Housemate;
import com.expensetracker.expensetracker.model.Transaction;
import com.expensetracker.expensetracker.model.TransactionShare;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.util.List;

public interface TransactionShareRepository extends JpaRepository<TransactionShare, Long> {

    List<TransactionShare> findByTransaction(Transaction transaction);

    List<TransactionShare> findByTransactionIn(List<Transaction> transactions);

    void deleteByTransaction(Transaction transaction);

    /**
     * What this person's shares come to, leaving out any transaction the bank has withdrawn: a
     * charge that was taken back is not money anybody owes.
     */
    @Query("""
            select coalesce(sum(s.amount), 0) from TransactionShare s
            where s.housemate = :housemate and s.transaction.withdrawnAt is null""")
    BigDecimal owedBy(@Param("housemate") Housemate housemate);

    /** How many bills this person has been in on, withdrawn ones left out. */
    @Query("""
            select count(s) from TransactionShare s
            where s.housemate = :housemate and s.transaction.withdrawnAt is null""")
    long countByHousemate(@Param("housemate") Housemate housemate);
}
