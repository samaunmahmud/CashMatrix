package com.expensetracker.expensetracker.repository;

import com.expensetracker.expensetracker.model.Housemate;
import com.expensetracker.expensetracker.model.User;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface HousemateRepository extends JpaRepository<Housemate, Long> {

    List<Housemate> findByUserOrderByNameAsc(User user);

    Optional<Housemate> findByIdAndUser(Long id, User user);

    Optional<Housemate> findByUserAndNameIgnoreCase(User user, String name);
}
