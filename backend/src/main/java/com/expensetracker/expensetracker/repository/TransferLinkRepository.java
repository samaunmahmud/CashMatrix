package com.expensetracker.expensetracker.repository;

import com.expensetracker.expensetracker.model.TransferLink;
import com.expensetracker.expensetracker.model.User;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;

public interface TransferLinkRepository extends JpaRepository<TransferLink, Long> {

    @Query("select l from TransferLink l"
            + " join fetch l.outgoing o join fetch o.bankAccount"
            + " join fetch l.incoming i join fetch i.bankAccount"
            + " where l.user = :user")
    List<TransferLink> findByUserWithLegs(User user);

    List<TransferLink> findByUser(User user);

    Optional<TransferLink> findByIdAndUser(Long id, User user);
}
