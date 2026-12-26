package com.expensetracker.expensetracker.repository;

import org.springframework.data.jpa.repository.Modifying;
import com.expensetracker.expensetracker.model.BankAccount;
import com.expensetracker.expensetracker.model.Transaction;
import com.expensetracker.expensetracker.model.TransactionAmendment;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;

public interface TransactionAmendmentRepository extends JpaRepository<TransactionAmendment, Long> {

    List<TransactionAmendment> findByTransactionOrderBySeenAtAsc(Transaction transaction);

    List<TransactionAmendment> findByTransactionInOrderBySeenAtDesc(List<Transaction> transactions);

    /** The amendments on one account since a moment: what the balance check has to account for. */
    @Query("""
            select a from TransactionAmendment a
            where a.transaction.bankAccount = :account and a.seenAt > :since and a.amountChange is not null
            order by a.seenAt""")
    List<TransactionAmendment> moneyMovedSince(@Param("account") BankAccount account, @Param("since") Instant since);

    /** For when the user withdraws a bank: rows about its transactions have to go before they can. */
    @Modifying
    @Query("""
            delete from TransactionAmendment x
            where x.transaction in (select t from Transaction t where t.bankAccount = :account)""")
    void deleteByAccount(@Param("account") BankAccount account);
}
