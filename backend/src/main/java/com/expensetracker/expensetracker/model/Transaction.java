package com.expensetracker.expensetracker.model;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import com.fasterxml.jackson.annotation.JsonIgnore;
import org.hibernate.annotations.Formula;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

@Entity
@Table(name = "transactions")
@Getter
@Setter
@NoArgsConstructor
public class Transaction {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @JsonIgnore
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "bank_account_id", nullable = false)
    private BankAccount bankAccount;

    @Column(name = "plaid_transaction_id", unique = true)
    private String plaidTransactionId;

    @Column(nullable = false)
    private BigDecimal amount;

    @Column(nullable = false)
    private String name;

    @Column(name = "plaid_category")
    private String plaidCategory;

    @Column(name = "user_category")
    private String userCategory;

    /**
     * The bank's own reference for this entry on a statement: its AccountServicerReference, or its
     * EndToEndId where there is none. Null for a Plaid transaction, which has its own id above.
     * Statements overlap by design, so this is what stops a second file importing the same money.
     */
    @Column(name = "external_ref", length = 140)
    private String externalRef;

    /** PLAID or STATEMENT. */
    @Column(nullable = false, length = 16)
    private String source = "PLAID";

    @Column(name = "transaction_date", nullable = false)
    private LocalDate transactionDate;

    private Boolean pending = false;

    // The user's own reminder about what it was for ("Mum's birthday present").
    @Column(length = 200)
    private String note;

    @Column(name = "created_at", updatable = false)
    private Instant createdAt = Instant.now();

    /**
     * When the bank withdrew this transaction, if it has. A charge the bank takes back is kept
     * rather than deleted — the user saw it, and a row that vanishes without a trace is how an app
     * loses their trust — but it is left out of every total.
     */
    @Column(name = "withdrawn_at")
    private Instant withdrawnAt;

    /**
     * What has been split off this transaction onto other people.
     *
     * <p>Read with the transaction rather than loaded separately, deliberately. Every total in the
     * app goes through {@link #getYourShare()}, and a share that had to be fetched by hand is a
     * share some code path would one day forget to fetch — and that path would quietly count a
     * flatmate's groceries as the user's own. A subquery on every read costs something; a budget
     * that is wrong and looks right costs more.
     */
    @Formula("(select coalesce(sum(s.amount), 0) from transaction_shares s where s.transaction_id = id)")
    private BigDecimal splitOff;

    /**
     * The part of this transaction that is actually the user's: the amount, less anything split
     * onto somebody else. This is the figure every total should use. A flatshare's groceries on
     * one person's card are not one person's spending.
     */
    public BigDecimal getYourShare() {
        return splitOff == null || splitOff.signum() == 0 ? amount : amount.subtract(splitOff);
    }

    /** True when any of this transaction belongs to somebody else. */
    public boolean isShared() {
        return splitOff != null && splitOff.signum() != 0;
    }
}