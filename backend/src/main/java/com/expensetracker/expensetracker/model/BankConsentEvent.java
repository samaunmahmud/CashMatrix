package com.expensetracker.expensetracker.model;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;

/**
 * One entry in a bank connection's consent history.
 *
 * Kept so the user can see for themselves when they agreed, when they were asked again, and
 * when access stopped — and so there is a record of it afterwards. The history outlives the
 * financial data: withdrawing consent deletes the accounts and transactions, but the proof
 * that access was granted and then stopped is the one thing worth keeping.
 */
@Entity
@Table(name = "bank_consent_events")
@Getter
@Setter
@NoArgsConstructor
public class BankConsentEvent {

    public enum Type {
        /** The bank was connected and the user agreed for the first time. */
        GRANTED,
        /** The user was asked again and said yes. */
        RECONFIRMED,
        /** Nobody said yes in time, so access stopped by itself. */
        EXPIRED,
        /** The user said no and the data was deleted. */
        WITHDRAWN
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "consent_id", nullable = false)
    private BankConsent consent;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private Type type;

    @Column(name = "occurred_at", nullable = false, updatable = false)
    private Instant occurredAt;

    /** A short human-readable note, e.g. how many accounts the consent covered. */
    @Column(length = 200)
    private String detail;

    public BankConsentEvent(BankConsent consent, Type type, Instant occurredAt, String detail) {
        this.consent = consent;
        this.type = type;
        this.occurredAt = occurredAt;
        this.detail = detail;
    }
}
