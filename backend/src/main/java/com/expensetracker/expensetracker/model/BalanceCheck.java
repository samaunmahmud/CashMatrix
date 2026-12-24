package com.expensetracker.expensetracker.model;

import com.expensetracker.expensetracker.service.BankReconciliation;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import com.fasterxml.jackson.annotation.JsonIgnore;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * One reconciliation of an account: what the bank said the balance was, what our own record of the
 * movement accounts for, and the difference between them.
 *
 * <p>Kept so that the app can say when the figures last added up, and so that the next check knows
 * which balance to start counting from.
 */
@Entity
@Table(name = "balance_checks")
@Getter
@Setter
@NoArgsConstructor
public class BalanceCheck {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @JsonIgnore
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "bank_account_id", nullable = false)
    private BankAccount bankAccount;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 24)
    private BankReconciliation.Verdict verdict;

    @Column(name = "previous_balance", precision = 14, scale = 2)
    private BigDecimal previousBalance;

    @Column(name = "reported_balance", nullable = false, precision = 14, scale = 2)
    private BigDecimal reportedBalance;

    @Column(name = "expected_balance", nullable = false, precision = 14, scale = 2)
    private BigDecimal expectedBalance;

    @Column(nullable = false, precision = 14, scale = 2)
    private BigDecimal difference;

    @Column(name = "movements_counted", nullable = false)
    private int movementsCounted;

    @Column(nullable = false, length = 600)
    private String explanation;

    @Column(name = "checked_at", nullable = false)
    private Instant checkedAt;
}
