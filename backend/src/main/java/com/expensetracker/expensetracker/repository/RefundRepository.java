package com.expensetracker.expensetracker.repository;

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
}
