package com.expensetracker.expensetracker.repository;

import com.expensetracker.expensetracker.model.BankConsent;
import com.expensetracker.expensetracker.model.BankConsentEvent;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface BankConsentEventRepository extends JpaRepository<BankConsentEvent, Long> {

    List<BankConsentEvent> findByConsentOrderByOccurredAtAscIdAsc(BankConsent consent);
}
