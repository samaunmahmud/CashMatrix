package com.expensetracker.expensetracker.repository;

import com.expensetracker.expensetracker.model.Housemate;
import com.expensetracker.expensetracker.model.Settlement;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.util.List;

public interface SettlementRepository extends JpaRepository<Settlement, Long> {

    List<Settlement> findByHousemateOrderBySettledOnDescIdDesc(Housemate housemate);

    @Query("select coalesce(sum(s.amount), 0) from Settlement s where s.housemate = :housemate")
    BigDecimal paidBy(@Param("housemate") Housemate housemate);
}
