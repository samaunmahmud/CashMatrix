package com.expensetracker.expensetracker.model;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * One person's part of one transaction.
 *
 * <p>There is deliberately no row for the user's own part: their share is the amount less whatever
 * has been split off it. One number cannot disagree with itself, which is the point.
 */
@Entity
@Table(name = "transaction_shares",
        uniqueConstraints = @UniqueConstraint(name = "transaction_shares_once",
                columnNames = {"transaction_id", "housemate_id"}))
@Getter
@Setter
@NoArgsConstructor
public class TransactionShare {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @JsonIgnore
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "transaction_id", nullable = false)
    private Transaction transaction;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "housemate_id", nullable = false)
    private Housemate housemate;

    @Column(nullable = false, precision = 14, scale = 2)
    private BigDecimal amount;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();
}
