package com.expensetracker.expensetracker.service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.Month;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;

/**
 * Whether a payment the user believes was a scam falls under the UK reimbursement
 * requirement, and how long is left to claim it.
 *
 * <p>Since 7 October 2024 a bank must refund a customer who was tricked into sending
 * money to a fraudster, within limits. The rules are narrow and easy to fall outside,
 * and the part that catches people is the deadline: a claim made more than thirteen
 * months after the last payment is out of time. This works out where a payment stands
 * and what the bank owes by when.
 *
 * <p>Every answer here is worked out from the facts the user gives, because the bank feed
 * does not say which rail a payment went over or whether the person on the other end
 * meant to defraud anyone. Nothing in this class decides whether a payment was a scam.
 * The bank decides a claim, and this is not legal advice.
 *
 * <p>Sources, both read on 27 December 2026:
 * <ul>
 *   <li>Payment Systems Regulator, <em>APP fraud reimbursement protections</em>:
 *       <a href="https://www.psr.org.uk/information-for-consumers/app-fraud-reimbursement-protections/">psr.org.uk</a></li>
 *   <li>Financial Ombudsman Service, <em>APP fraud and other scams involving authorised
 *       payments or withdrawals</em>:
 *       <a href="https://www.financial-ombudsman.org.uk/businesses/complaints-deal/fraud-scams/app-fraud-scams-involving-authorised-payments">financial-ombudsman.org.uk</a></li>
 * </ul>
 */
public final class ScamClaimRules {

    /** Payments made before this date are outside the requirement. */
    public static final LocalDate RULES_START = LocalDate.of(2024, Month.OCTOBER, 7);

    /** The most a claim can be required to pay out, per scam. */
    public static final BigDecimal MAXIMUM_CLAIM = new BigDecimal("85000");

    /** The largest excess a firm may deduct, per scam. Firms may charge less, or none. */
    public static final BigDecimal MAXIMUM_EXCESS = new BigDecimal("100");

    /** Months after the last payment in which a claim must be made. */
    public static final int CLAIM_WINDOW_MONTHS = 13;

    /** Working days in which the firm should reimburse. */
    public static final int REIMBURSE_BUSINESS_DAYS = 5;

    /** Working days in which the firm must reach an outcome, even if it stops the clock. */
    public static final int OUTCOME_BUSINESS_DAYS = 35;

    /** How the money left the account. Eligibility turns on this and the feed does not say. */
    public enum Rail {
        /** Faster Payments or CHAPS: a transfer between two UK accounts. The covered case. */
        UK_BANK_TRANSFER,
        CARD,
        CASH,
        CHEQUE,
        INTERNATIONAL_TRANSFER,
        CRYPTOCURRENCY,
        /** The user does not know, so no answer can be given. */
        UNKNOWN
    }

    /** Who sent the money. Larger businesses are outside the requirement. */
    public enum Claimant { INDIVIDUAL, MICROENTERPRISE, CHARITY, LARGER_BUSINESS }

    /** What happened, which is not the same question as whether money was lost. */
    public enum Nature {
        /** Someone set out to deceive: the case the requirement covers. */
        SCAM,
        /** A real supplier took the money and the goods never came, or came broken. */
        CIVIL_DISPUTE
    }

    /** Where the money went. */
    public enum Destination {
        /** An account belonging to someone else. */
        SOMEONE_ELSE,
        /** An account the user controls, a crypto wallet of their own included. */
        OWN_ACCOUNT
    }

    private ScamClaimRules() {
    }

    /**
     * What the user tells us about a payment, or a run of payments to the same fraud.
     *
     * @param paymentDates every payment being claimed for; the window runs from the last
     * @param amount       the total sent, in pounds
     * @param vulnerable   the user says they were vulnerable to this particular scam,
     *                     which bars both the excess and the gross-negligence refusal
     * @param sendingFirmCovered the account was not held at a credit union, municipal
     *                     bank or national savings bank, which are outside the arrangements
     * @param claimedOn    the day the claim is made, normally today
     */
    public record Facts(
            List<LocalDate> paymentDates,
            BigDecimal amount,
            Rail rail,
            Claimant claimant,
            Nature nature,
            Destination destination,
            boolean vulnerable,
            boolean sendingFirmCovered,
            LocalDate claimedOn
    ) {
        public Facts {
            if (paymentDates == null || paymentDates.isEmpty()) {
                throw new IllegalArgumentException("a claim needs at least one payment date");
            }
            if (amount == null || amount.signum() <= 0) {
                throw new IllegalArgumentException("a claim needs a positive amount");
            }
            if (claimedOn == null) {
                throw new IllegalArgumentException("a claim needs the date it is being made");
            }
            paymentDates = List.copyOf(paymentDates);
        }

        /** The payment the thirteen months run from. */
        public LocalDate lastPayment() {
            return paymentDates.stream().max(LocalDate::compareTo).orElseThrow();
        }

        public LocalDate firstPayment() {
            return paymentDates.stream().min(LocalDate::compareTo).orElseThrow();
        }
    }

    /**
     * One reason a claim does not get through, in words the user can act on.
     *
     * @param code   a stable identifier, so the front end can explain without parsing prose
     * @param reason what stands in the way
     * @param source where the rule comes from
     */
    public record Blocker(String code, String reason, String source) {}

    /**
     * What the rules say about a payment.
     *
     * @param covered          nothing in the facts puts the claim outside the requirement
     * @param blockers         everything that does, empty when covered
     * @param claimDeadline    the last day a claim can be made, thirteen months after the
     *                         last payment
     * @param daysLeftToClaim  days from the claim date to the deadline, negative when past
     * @param maximumPayout    the most this claim could return, after the cap and excess
     * @param amountAboveCap   anything over the £85,000 cap, which the requirement does
     *                         not reach even though the ombudsman might
     * @param excessThatMayApply the excess the firm could deduct, zero for a vulnerable user
     * @param reimburseBy      when the firm should have paid, if a claim is made on time
     * @param outcomeBy        when the firm must have reached an outcome at the latest
     * @param notes            things that change the answer but do not block it
     */
    public record Assessment(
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
            List<String> notes
    ) {}

    /** The last day a claim can be made for a payment made on {@code lastPayment}. */
    public static LocalDate claimDeadline(LocalDate lastPayment) {
        return lastPayment.plusMonths(CLAIM_WINDOW_MONTHS);
    }

    public static Assessment assess(Facts facts) {
        List<Blocker> blockers = new ArrayList<>();
        List<String> notes = new ArrayList<>();

        LocalDate lastPayment = facts.lastPayment();
        LocalDate deadline = claimDeadline(lastPayment);
        long daysLeft = ChronoUnit.DAYS.between(facts.claimedOn(), deadline);
        boolean inTime = !facts.claimedOn().isAfter(deadline);

        if (facts.firstPayment().isBefore(RULES_START)) {
            if (lastPayment.isBefore(RULES_START)) {
                blockers.add(new Blocker("before-the-rules",
                        "The requirement covers payments made on or after 7 October 2024. "
                                + "Transfers made before then were covered by a voluntary code instead, "
                                + "and the bank may still look at a complaint.",
                        "PSR, APP fraud reimbursement protections"));
            } else {
                notes.add("Some of these payments were made before 7 October 2024. "
                        + "The requirement only reaches the ones made on or after that date; "
                        + "ask the bank to look at the earlier ones under the voluntary code.");
            }
        }

        switch (facts.rail()) {
            case UK_BANK_TRANSFER -> { }
            case UNKNOWN -> blockers.add(new Blocker("rail-unknown",
                    "This only applies to transfers between UK bank accounts over Faster Payments "
                            + "or CHAPS. Check your statement for how the money left before going further.",
                    "PSR, APP fraud reimbursement protections"));
            case CARD -> blockers.add(new Blocker("rail-card",
                    "Card payments are not covered by this requirement, but they have their own "
                            + "protection: ask your bank about a chargeback, or about section 75 if "
                            + "it was a credit card.",
                    "PSR, APP fraud reimbursement protections"));
            case CASH, CHEQUE -> blockers.add(new Blocker("rail-cash-or-cheque",
                    "Cash and cheques are not covered by this requirement. They have separate "
                            + "protections, so it is still worth telling the bank.",
                    "PSR, APP fraud reimbursement protections"));
            case INTERNATIONAL_TRANSFER -> blockers.add(new Blocker("rail-international",
                    "International payments are outside this requirement. The ombudsman can still "
                            + "look at whether the bank should have stepped in.",
                    "Financial Ombudsman Service, APP fraud and other scams"));
            case CRYPTOCURRENCY -> blockers.add(new Blocker("rail-crypto",
                    "Payments made in cryptocurrency are outside this requirement.",
                    "Financial Ombudsman Service, APP fraud and other scams"));
        }

        if (facts.destination() == Destination.OWN_ACCOUNT) {
            blockers.add(new Blocker("own-account",
                    "Money moved to an account you control is not covered, even when it was "
                            + "stolen from there afterwards, and that includes a crypto wallet in your "
                            + "name. The ombudsman can still ask whether the bank should have warned you.",
                    "Financial Ombudsman Service, APP fraud and other scams"));
        }

        if (facts.nature() == Nature.CIVIL_DISPUTE) {
            blockers.add(new Blocker("civil-dispute",
                    "Paying a real business for something that never arrived, or arrived faulty, "
                            + "is a dispute rather than a scam, and is covered by the Consumer Rights "
                            + "Act instead.",
                    "PSR, APP fraud reimbursement protections"));
        }

        if (facts.claimant() == Claimant.LARGER_BUSINESS) {
            blockers.add(new Blocker("larger-business",
                    "The requirement covers individuals, microenterprises and charities. "
                            + "Larger businesses fall outside it.",
                    "PSR and FOS, APP scam reimbursement"));
        }

        if (!facts.sendingFirmCovered()) {
            blockers.add(new Blocker("firm-outside",
                    "Credit unions, municipal banks and national savings banks are outside these "
                            + "arrangements.",
                    "PSR, APP fraud reimbursement protections"));
        }

        if (!inTime) {
            blockers.add(new Blocker("out-of-time",
                    "A claim has to be made within thirteen months of the last payment, and that "
                            + "ran out on " + deadline + ". It is still worth asking: the bank can "
                            + "look at it anyway, and the ombudsman has its own time limits.",
                    "PSR and FOS, APP scam reimbursement"));
        }

        BigDecimal excess = facts.vulnerable() ? BigDecimal.ZERO : MAXIMUM_EXCESS;
        BigDecimal withinCap = facts.amount().min(MAXIMUM_CLAIM);
        BigDecimal aboveCap = facts.amount().subtract(withinCap).max(BigDecimal.ZERO);
        BigDecimal payout = withinCap.subtract(excess).max(BigDecimal.ZERO);

        if (aboveCap.signum() > 0) {
            notes.add("The requirement stops at £85,000 per scam. The Financial Ombudsman Service "
                    + "can look at more than that, so take the rest to them if the bank refuses.");
        }
        if (facts.vulnerable()) {
            notes.add("Because you were vulnerable to this scam, the bank cannot deduct an excess, "
                    + "and cannot refuse you on the grounds of gross negligence.");
        } else {
            notes.add("The bank may deduct an excess of up to £100. Some banks charge less, or "
                    + "nothing at all.");
        }
        if (facts.paymentDates().size() > 1) {
            notes.add("The thirteen months run from the last payment, "
                    + lastPayment + ", so the earlier ones are still in time.");
        }

        LocalDate reimburseBy = BankHolidays.plusBusinessDays(facts.claimedOn(), REIMBURSE_BUSINESS_DAYS);
        LocalDate outcomeBy = BankHolidays.plusBusinessDays(facts.claimedOn(), OUTCOME_BUSINESS_DAYS);

        return new Assessment(
                blockers.isEmpty(),
                List.copyOf(blockers),
                lastPayment,
                deadline,
                daysLeft,
                inTime,
                payout,
                aboveCap,
                excess,
                reimburseBy,
                outcomeBy,
                List.copyOf(notes));
    }
}
