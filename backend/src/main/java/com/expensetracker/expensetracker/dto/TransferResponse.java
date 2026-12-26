package com.expensetracker.expensetracker.dto;

import com.expensetracker.expensetracker.model.TransferLink;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * One pair of transactions the app believes is money the user moved between their
 * own accounts.
 *
 * @param status     LINKED when it is already being left out of spending and income,
 *                   SUGGESTED when it is still counted and the user is being asked,
 *                   REJECTED when they said no
 * @param reason     a plain sentence the screen can show, so the user can see why
 */
public record TransferResponse(
        Long id,
        String status,
        String confidence,
        boolean ambiguous,
        boolean decidedByUser,
        int gapDays,
        BigDecimal amount,
        String currency,
        Leg out,
        Leg in,
        String reason) {

    /** One side of the pair, named so a person can recognise it. */
    public record Leg(Long transactionId, Long accountId, String accountName, String name, LocalDate date) {
    }

    public static TransferResponse of(TransferLink link) {
        var outgoing = link.getOutgoing();
        var incoming = link.getIncoming();
        return new TransferResponse(
                link.getId(),
                link.getStatus().name(),
                link.getConfidence(),
                link.isAmbiguous(),
                link.isDecidedByUser(),
                link.getGapDays(),
                outgoing.getAmount().abs(),
                outgoing.getBankAccount().getCurrency(),
                new Leg(outgoing.getId(), outgoing.getBankAccount().getId(),
                        outgoing.getBankAccount().getName(), outgoing.getName(), outgoing.getTransactionDate()),
                new Leg(incoming.getId(), incoming.getBankAccount().getId(),
                        incoming.getBankAccount().getName(), incoming.getName(), incoming.getTransactionDate()),
                reason(link));
    }

    private static String reason(TransferLink link) {
        String when = switch (link.getGapDays()) {
            case 0 -> "on the same day";
            case 1 -> "a day apart";
            default -> link.getGapDays() + " days apart";
        };
        String base = "The same amount left " + link.getOutgoing().getBankAccount().getName()
                + " and arrived in " + link.getIncoming().getBankAccount().getName() + ", " + when + ".";
        if (link.isAmbiguous()) {
            return base + " Another transaction was just as close a match, so this one is a guess.";
        }
        return base;
    }
}
