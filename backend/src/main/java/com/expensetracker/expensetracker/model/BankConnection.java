package com.expensetracker.expensetracker.model;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;

/**
 * The health of one bank connection.
 *
 * <p>One row per Plaid item, not per account: consent, credentials and errors all belong to the
 * item, and a bank with four accounts behind one login breaks all four together.
 *
 * <p>The error code is stored as the provider sent it rather than as a parsed state. A code this
 * app has never seen is then still recorded and still visible, instead of being flattened into
 * "something went wrong" at the point where the information would have been useful.
 */
@Entity
@Table(name = "bank_connections",
        uniqueConstraints = @UniqueConstraint(name = "bank_connections_item_once",
                columnNames = {"plaid_item_id"}))
@Getter
@Setter
@NoArgsConstructor
public class BankConnection {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @Column(name = "plaid_item_id", nullable = false, length = 128)
    private String plaidItemId;

    @Column(name = "institution_name", length = 120)
    private String institutionName;

    @Column(name = "error_code", length = 64)
    private String errorCode;

    @Column(name = "error_since")
    private Instant errorSince;

    @Column(name = "consent_expires_at")
    private Instant consentExpiresAt;

    @Column(name = "last_synced_at")
    private Instant lastSyncedAt;

    @Column(name = "last_webhook_at")
    private Instant lastWebhookAt;

    @Column(name = "ended_at")
    private Instant endedAt;

    @Column(name = "reconnect_count", nullable = false)
    private Integer reconnectCount = 0;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    /** Records an error, keeping the time it first appeared so "since" means what it says. */
    public void fail(String code, Instant at) {
        if (!code.equals(this.errorCode)) {
            this.errorSince = at;
        }
        this.errorCode = code;
    }

    /** Clears an error. Used when the item heals, and after a successful reconnection. */
    public void recover() {
        this.errorCode = null;
        this.errorSince = null;
    }
}
