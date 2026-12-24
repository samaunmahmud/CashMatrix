package com.expensetracker.expensetracker.dto;

import com.expensetracker.expensetracker.model.Transaction;
import com.expensetracker.expensetracker.service.MerchantNames;
import com.expensetracker.expensetracker.service.SharingService;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * One transaction as the app shows it.
 *
 * @param amount   Plaid's sign convention: positive is money out, negative is money in
 * @param merchant a readable merchant name ("NETFLIX.COM 866-579" becomes "Netflix")
 * @param retailer the merchant without branch words ("Tesco Express" becomes "Tesco"), for spending by retailer
 * @param withdrawn true when the bank has taken this charge back: kept in the list with a line
 *                  through it, and left out of every total
 * @param amendedFrom what the amount was when the bank first published it, if the bank has changed
 *                  it since. Null when it has stood still, which is almost always.
 * @param yourShare the part of it that is actually yours: the amount, less anything split onto the
 *                  people you live with. The same as the amount unless the bill was shared
 * @param sharedWith who the rest of it belongs to, and how much each of them owes. Empty unless
 *                  the bill was split
 */
public record TransactionResponse(
        Long id,
        Long accountId,
        String name,
        String merchant,
        String retailer,
        BigDecimal amount,
        String plaidCategory,
        String userCategory,
        LocalDate transactionDate,
        boolean pending,
        String note,
        boolean withdrawn,
        BigDecimal amendedFrom,
        BigDecimal yourShare,
        List<SharingService.Share> sharedWith
) {
    public static TransactionResponse from(Transaction tx) {
        return from(tx, null, List.of());
    }

    /** @param firstAmount the amount the bank first published, where it has amended it since */
    public static TransactionResponse from(Transaction tx, BigDecimal firstAmount) {
        return from(tx, firstAmount, List.of());
    }

    /** @param sharedWith the people this bill was split with, if any */
    public static TransactionResponse from(Transaction tx, BigDecimal firstAmount,
                                           List<SharingService.Share> sharedWith) {
        return new TransactionResponse(
                tx.getId(), tx.getBankAccount().getId(), tx.getName(), MerchantNames.display(tx.getName()),
                MerchantNames.retailer(tx.getName()),
                tx.getAmount(), tx.getPlaidCategory(), tx.getUserCategory(), tx.getTransactionDate(),
                Boolean.TRUE.equals(tx.getPending()), tx.getNote(),
                tx.getWithdrawnAt() != null, firstAmount, tx.getYourShare(),
                sharedWith == null ? List.of() : sharedWith);
    }
}
