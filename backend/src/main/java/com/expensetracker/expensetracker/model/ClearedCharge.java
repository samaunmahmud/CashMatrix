package com.expensetracker.expensetracker.model;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;

/** A charge that looked like a double, which the user says is right. */
@Entity
@Table(name = "cleared_charges")
@Getter
@Setter
@NoArgsConstructor
public class ClearedCharge {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "transaction_id", nullable = false, unique = true)
    private Transaction transaction;

    @Column(name = "created_at", updatable = false)
    private Instant createdAt = Instant.now();
}
