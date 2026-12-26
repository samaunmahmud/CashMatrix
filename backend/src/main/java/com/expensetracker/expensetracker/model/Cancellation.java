package com.expensetracker.expensetracker.model;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

/**
 * What somebody says happened when they cancelled a subscription.
 *
 * <p>One row per cancellation rather than per subscription. Cancelling, being talked out of it and
 * cancelling again is a real sequence, and keeping only the latest would lose the dates that make
 * the earlier one provable.
 *
 * <p>{@code billsInAdvance} is asked for, never inferred. Nothing in the amounts reveals whether a
 * charge buys the month ahead or pays for the month just gone, and the same charge on the same day
 * is wrong in one case and owed in the other.
 *
 * <p>The note is kept in the user's own words and is never parsed. It is the thing somebody quotes
 * back in a complaint, and reading a meaning out of it would invent a certainty nobody has.
 */
@Entity
@Table(name = "cancellations")
@Getter
@Setter
@NoArgsConstructor
public class Cancellation {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    /** The calendar entry, when the app had spotted the subscription. Null when it had not. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "event_id")
    private CalendarEvent event;

    @Column(name = "merchant", nullable = false, length = 120)
    private String merchant;

    @Column(name = "usual_amount", nullable = false, precision = 12, scale = 2)
    private BigDecimal usualAmount;

    @Column(name = "days_between", nullable = false)
    private int daysBetween;

    @Column(name = "bills_in_advance", nullable = false)
    private boolean billsInAdvance;

    @Column(name = "cancelled_on", nullable = false)
    private LocalDate cancelledOn;

    /** A last charge they were told to expect, so it is not counted against the company. */
    @Column(name = "final_expected", precision = 12, scale = 2)
    private BigDecimal finalExpected;

    @Column(name = "note", length = 1000)
    private String note;

    /** When it was recorded here, which is not when it was cancelled. */
    @Column(name = "recorded_at", nullable = false)
    private Instant recordedAt;
}
