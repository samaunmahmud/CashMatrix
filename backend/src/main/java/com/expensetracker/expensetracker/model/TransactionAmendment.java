package com.expensetracker.expensetracker.model;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import com.fasterxml.jackson.annotation.JsonIgnore;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * A change the bank made to a transaction after we had already stored it.
 *
 * <p>Kept rather than applied silently, for two reasons. The user needs to see that the £1.00 on
 * their statement became £62.40 and that the app did not get it wrong, and the balance check needs
 * to know that money moved without a new transaction arriving.
 */
@Entity
@Table(name = "transaction_amendments")
@Getter
@Setter
@NoArgsConstructor
public class TransactionAmendment {

    /** What the bank changed. */
    public enum Field { AMOUNT, DATE, NAME, PENDING, WITHDRAWN }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @JsonIgnore
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "transaction_id", nullable = false)
    private Transaction transaction;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private Field field;

    @Column(name = "old_value", length = 200)
    private String oldValue;

    @Column(name = "new_value", length = 200)
    private String newValue;

    /**
     * For AMOUNT and WITHDRAWN: how much the money moved, money out positive. An amount that went
     * up by £61.40 is +61.40; a withdrawn charge of £30 is −30.00, because that money came back.
     */
    @Column(name = "amount_change", precision = 14, scale = 2)
    private BigDecimal amountChange;

    @Column(name = "seen_at", nullable = false)
    private Instant seenAt;

    public TransactionAmendment(Transaction transaction, Field field, String oldValue, String newValue,
                               BigDecimal amountChange, Instant seenAt) {
        this.transaction = transaction;
        this.field = field;
        this.oldValue = oldValue;
        this.newValue = newValue;
        this.amountChange = amountChange;
        this.seenAt = seenAt;
    }
}
