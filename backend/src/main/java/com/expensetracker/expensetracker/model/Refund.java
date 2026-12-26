package com.expensetracker.expensetracker.model;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

/** A purchase the user is waiting to get money back for. Done once {@code received} is set. */
@Entity
@Table(name = "refunds")
@Getter
@Setter
@NoArgsConstructor
public class Refund {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "transaction_id", nullable = false, unique = true)
    private Transaction purchase;

    // Unique, so one payment can't settle two refunds.
    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "received_id", unique = true)
    private Transaction received;

    // How much should come back: all of the purchase, or part of it.
    @Column(nullable = false)
    private BigDecimal amount;

    @Column(name = "asked_on", nullable = false)
    private LocalDate askedOn;

    @Column(name = "created_at", updatable = false)
    private Instant createdAt = Instant.now();
}
