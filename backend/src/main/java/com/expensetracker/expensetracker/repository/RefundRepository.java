package com.expensetracker.expensetracker.repository;

import com.expensetracker.expensetracker.model.BankAccount;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.repository.query.Param;
import com.expensetracker.expensetracker.model.Refund;
import com.expensetracker.expensetracker.model.User;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;

public interface RefundRepository extends JpaRepository<Refund, Long> {

    @Query("select r from Refund r join fetch r.purchase p join fetch p.bankAccount left join fetch r.received "
            + "where r.user = :user order by r.askedOn, r.id")
    List<Refund> findByUserWithPayments(User user);

    Optional<Refund> findByIdAndUser(Long id, User user);

    /** For when the user withdraws a bank: rows about its transactions have to go before they can. */
    @Modifying
    @Query("""
            delete from Refund x
            where x.purchase in (select t from Transaction t where t.bankAccount = :account)""")
    void deleteByAccount(@Param("account") BankAccount account);

    /**
     * The money for a purchase on another bank may have come back into this one. That purchase is
     * still the user's, so its refund stays and goes back to waiting instead of being deleted.
     */
    @Modifying
    @Query("""
            update Refund x set x.received = null
            where x.received in (select t from Transaction t where t.bankAccount = :account)""")
    void forgetMoneyReceivedIn(@Param("account") BankAccount account);
}
