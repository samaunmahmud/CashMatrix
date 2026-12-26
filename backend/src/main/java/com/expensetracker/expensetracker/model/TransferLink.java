package com.expensetracker.expensetracker.model;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;

/**
 * Two transactions believed to be the same money moving between two of the user's
 * own accounts: one leg leaving, one arriving.
 *
 * <p>The account ids are kept here as well as on the transactions because the
 * figures that matter depend on them: money swept from a current account into
 * savings has really left the current account, so it is only ignored where both
 * of its accounts are inside the total being added up.
 */
@Entity
@Table(name = "transfer_links",
        uniqueConstraints = @UniqueConstraint(name = "uk_transfer_link_legs",
                columnNames = {"outgoing_transaction_id", "incoming_transaction_id"}))
@Getter
@Setter
@NoArgsConstructor
public class TransferLink {

    /** Whether this pair counts as a transfer, and who decided. */
    public enum Status {
        /** Counted as a transfer: both legs are left out of spending and income. */
        LINKED,
        /** Offered to the user, but still counted as ordinary money until they say so. */
        SUGGESTED,
        /** The user said these are not the same money. Never linked again. */
        REJECTED
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "outgoing_transaction_id", nullable = false)
    private Transaction outgoing;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "incoming_transaction_id", nullable = false)
    private Transaction incoming;

    @Column(name = "outgoing_account_id", nullable = false)
    private Long outgoingAccountId;

    @Column(name = "incoming_account_id", nullable = false)
    private Long incomingAccountId;

    /** Days between the two legs, 0 when both fell on the same day. */
    @Column(name = "gap_days", nullable = false)
    private int gapDays;

    /** The matcher's score, kept so a decision can be explained later. */
    @Column(nullable = false)
    private int points;

    @Column(nullable = false, length = 10)
    private String confidence;

    /** True when another leg was an equally good candidate, so this pair is a guess. */
    @Column(nullable = false)
    private boolean ambiguous;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private Status status = Status.SUGGESTED;

    /** True once the user has confirmed or rejected it, after which the matcher leaves it alone. */
    @Column(name = "decided_by_user", nullable = false)
    private boolean decidedByUser;

    @Column(name = "created_at", updatable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "updated_at")
    private Instant updatedAt = Instant.now();
}
