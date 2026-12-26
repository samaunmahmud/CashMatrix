package com.expensetracker.expensetracker.repository;

import com.expensetracker.expensetracker.model.BankConnection;
import com.expensetracker.expensetracker.model.User;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface BankConnectionRepository extends JpaRepository<BankConnection, Long> {

    Optional<BankConnection> findByPlaidItemId(String plaidItemId);

    Optional<BankConnection> findByIdAndUser(Long id, User user);

    List<BankConnection> findByUserOrderByInstitutionNameAsc(User user);

    void deleteByUserAndPlaidItemId(User user, String plaidItemId);
}
