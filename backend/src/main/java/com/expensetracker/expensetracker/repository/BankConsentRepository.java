package com.expensetracker.expensetracker.repository;

import com.expensetracker.expensetracker.model.BankConsent;
import com.expensetracker.expensetracker.model.User;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface BankConsentRepository extends JpaRepository<BankConsent, Long> {

    List<BankConsent> findByUserOrderByGrantedAtAsc(User user);

    Optional<BankConsent> findByUserAndPlaidItemId(User user, String plaidItemId);

    /** Consents whose 90 days have run out but which nobody has marked expired yet. */
    List<BankConsent> findByStatusAndExpiresAtLessThanEqual(BankConsent.Status status, Instant now);

    /** Still live, but running out inside the window. Closest to expiry first. */
    List<BankConsent> findByStatusAndExpiresAtGreaterThanAndExpiresAtLessThanEqualOrderByExpiresAtAsc(
            BankConsent.Status status, Instant now, Instant until);
}
