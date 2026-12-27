package com.expensetracker.expensetracker.service.cards;

import java.time.LocalDate;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * One line of a credit card's record, and what it was.
 *
 * <p>Plain Java, no Spring and no database, so it can be tested on its own. Money is in whole pence:
 * this gets added up over eighteen months and compared with a threshold, and a sum of doubles can
 * land on the wrong side of one.
 *
 * @param pence       money onto the card's debt is positive, money off it negative, as the bank feed has it
 * @param category    the bank's own category, never the user's: re-filing interest under "Bills" does
 *                    not stop it being interest
 * @param ownTransfer whether the app has matched this to money leaving another of the user's accounts
 */
public record CardLine(LocalDate on, long pence, String name, String category, boolean ownTransfer) {

    /**
     * CREDIT is money that came back and could be a payment or a refund. It is a kind of its own
     * because guessing would decide the answer for some people, and the feed does not say.
     */
    public enum Kind { INTEREST, FEE, PAYMENT, CREDIT, SPENDING }

    // Plaid's older categories arrive as words and its newer ones as codes. Both are in people's records.
    private static final Set<String> INTEREST_CATEGORIES =
            Set.of("INTEREST", "INTEREST CHARGED", "BANK_FEES_INTEREST_CHARGE");
    private static final Set<String> FEE_CATEGORIES =
            Set.of("BANK FEES", "LATE PAYMENT", "FOREIGN TRANSACTION", "CASH ADVANCE", "OVERDRAFT");
    private static final Set<String> PAYMENT_CATEGORIES = Set.of("CREDIT CARD", "PAYMENT");

    private static final Pattern INTEREST = Pattern.compile("\\binterest\\b");
    // Named fees only. "Charge" alone would turn every "TfL Travel Charge" into a cost of borrowing.
    private static final Pattern FEE = Pattern.compile(
            "\\b(late|annual|monthly|account|cash|cash advance|over ?limit|foreign|non-sterling|transaction|"
                    + "returned|balance transfer)( payment| usage| transaction)? (fee|charge)\\b");
    private static final Pattern PAYMENT = Pattern.compile(
            "\\bpayment\\b.*\\b(received|thank you)\\b|\\bthank you\\b.*\\bpayment\\b|\\bdirect debit\\b");
    private static final Pattern BOUNCED = Pattern.compile("\\b(returned|reversed|unpaid)\\b.*\\b(payment|direct debit)\\b");

    public Kind kind() {
        String bank = category == null ? "" : category.trim().toUpperCase(Locale.ROOT);
        String text = name == null ? "" : name.toLowerCase(Locale.ROOT);

        if (INTEREST_CATEGORIES.contains(bank)) return Kind.INTEREST;
        if (FEE_CATEGORIES.contains(bank) || bank.startsWith("BANK_FEES")) return Kind.FEE;
        // The name is only trusted where the bank has given no category. A shop called Special
        // Interest Books has one, and it is not a cost of borrowing.
        if (bank.isEmpty() && INTEREST.matcher(text).find()) return Kind.INTEREST;
        if (bank.isEmpty() && FEE.matcher(text).find()) return Kind.FEE;

        boolean calledPayment = PAYMENT_CATEGORIES.contains(bank) || bank.startsWith("LOAN_PAYMENTS");
        if (pence < 0) {
            boolean payment = ownTransfer || calledPayment || bank.startsWith("TRANSFER_IN") || PAYMENT.matcher(text).find();
            return payment ? Kind.PAYMENT : Kind.CREDIT;
        }
        // A direct debit that bounced comes back as money out. It undoes a payment; it is not shopping.
        return calledPayment || BOUNCED.matcher(text).find() ? Kind.PAYMENT : Kind.SPENDING;
    }

    /** Interest or a fee: the price of the debt, and not something anybody bought. */
    public boolean isCost() {
        Kind kind = kind();
        return kind == Kind.INTEREST || kind == Kind.FEE;
    }
}
