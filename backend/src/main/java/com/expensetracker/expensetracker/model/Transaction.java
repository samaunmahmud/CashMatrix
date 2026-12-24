package com.expensetracker.expensetracker.model;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import com.fasterxml.jackson.annotation.JsonIgnore;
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
}