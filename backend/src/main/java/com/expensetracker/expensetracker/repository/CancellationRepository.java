package com.expensetracker.expensetracker.repository;

import com.expensetracker.expensetracker.model.Cancellation;
import com.expensetracker.expensetracker.model.User;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface CancellationRepository extends JpaRepository<Cancellation, Long> {

    /** Newest first: the latest cancellation of a thing is the one being checked. */
    List<Cancellation> findByUserOrderByCancelledOnDesc(User user);

    Optional<Cancellation> findByIdAndUser(Long id, User user);
}
