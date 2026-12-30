package com.expensetracker.expensetracker.dto;

import com.expensetracker.expensetracker.service.ScamClaimRules;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * What the reimbursement rules say about one payment, ready for the screen.
 *
 * @param covered         nothing the user told us puts this outside the requirement; it is
 *                        not a promise of a refund, because the bank decides the claim
 * @param blockers        everything standing in the way, each with where the rule comes from
 * @param daysLeftToClaim days until the deadline, negative once it has gone
 * @param maximumPayout   the most the requirement could return, after the cap and excess
 * @param reimburseBy     when the bank should have paid, if a claim were made today
 * @param outcomeBy       the latest the bank must reach an outcome, even if it stops the clock
 * @param checkedOn       the day this answer was worked out, since the countdown moves
 */
public record ScamClaimAssessment(
        boolean covered,
        List<Blocker> blockers,
        LocalDate lastPayment,
        LocalDate claimDeadline,
        long daysLeftToClaim,
        boolean inTime,
        BigDecimal maximumPayout,
        BigDecimal amountAboveCap,
        BigDecimal excessThatMayApply,
        LocalDate reimburseBy,
        LocalDate outcomeBy,
        List<String> notes,
        LocalDate checkedOn
) {
    /** @param code a stable identifier so the screen can group without parsing prose */
    public record Blocker(String code, String reason, String source) {}

    public static ScamClaimAssessment from(ScamClaimRules.Assessment assessment, LocalDate checkedOn) {
        return new ScamClaimAssessment(
                assessment.covered(),
                assessment.blockers().stream()
                        .map(b -> new Blocker(b.code(), b.reason(), b.source()))
                        .toList(),
                assessment.lastPayment(),
                assessment.claimDeadline(),
                assessment.daysLeftToClaim(),
                assessment.inTime(),
                assessment.maximumPayout(),
                assessment.amountAboveCap(),
                assessment.excessThatMayApply(),
                assessment.reimburseBy(),
                assessment.outcomeBy(),
                assessment.notes(),
                checkedOn);
    }
}
