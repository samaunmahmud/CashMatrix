package com.expensetracker.expensetracker.model;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Duration;
import java.time.Instant;

/**
 * The user's permission for CashMatrix to read one bank connection.
 *
 * CashMatrix reads accounts through Plaid, which makes it an account information service.
 * Under the FCA's SCA-RTS a provider in that position may keep reading without sending the
 * customer back to their bank every 90 days (the Article 10A exemption), but only in exchange
 * for asking the customer directly, at least every 90 days, whether they still agree — and for
 * stopping if they do not. See {@code docs/open-banking-consent.md} for the sources.
 *
 * So the lifetime of this row, not the existence of an access token, is what decides whether a
 * sync may run.
 */
@Entity
@Table(name = "bank_consents",
       uniqueConstraints = @UniqueConstraint(name = "uk_consent_user_item",
                                             columnNames = {"user_id", "plaid_item_id"}))
@Getter
@Setter
@NoArgsConstructor
public class BankConsent {

    /**
     * How long one confirmation lasts. 90 days is the regulator's maximum, not a number we
     * chose, so it is expressed as the rule rather than as a configurable setting.
     */
    public static final Duration CONSENT_WINDOW = Duration.ofDays(90);

    /** How long before expiry the user starts being warned. */
    public static final Duration WARN_WINDOW = Duration.ofDays(14);

    public enum Status {
        /** Within its 90 days: syncing is allowed. */
        ACTIVE,
        /** The 90 days ran out without a reconfirmation. Syncing stops until the user agrees again. */
        EXPIRED,
        /** The user withdrew it. Syncing stops and the data it covered has been deleted. */
        WITHDRAWN
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    /** Plaid's id for the bank login. Consent is per login, not per account, as the bank sees it. */
    @Column(name = "plaid_item_id", nullable = false)
    private String plaidItemId;

    /** What to call the bank on screen. Plaid does not always tell us, so this may be null. */
    @Column(name = "institution_name")
    private String institutionName;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private Status status = Status.ACTIVE;

    /** When the user first connected this bank. Never moves, so the history stays truthful. */
    @Column(name = "granted_at", nullable = false, updatable = false)
    private Instant grantedAt;

    /** The most recent time the user said yes — the grant itself counts as the first one. */
    @Column(name = "confirmed_at", nullable = false)
    private Instant confirmedAt;

    /** {@link #confirmedAt} plus the 90 days. Stored rather than derived so a query can sort on it. */
    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @Column(name = "withdrawn_at")
    private Instant withdrawnAt;

    /** True while this consent still permits a sync. */
    public boolean allowsAccess(Instant now) {
        return status == Status.ACTIVE && now.isBefore(expiresAt);
    }

    /** Records a fresh "yes" and restarts the 90 days. */
    public void confirm(Instant now) {
        this.confirmedAt = now;
        this.expiresAt = now.plus(CONSENT_WINDOW);
        this.status = Status.ACTIVE;
        this.withdrawnAt = null;
    }
}
