package com.expensetracker.expensetracker.service.cards;

import com.expensetracker.expensetracker.service.cards.CardPayoff.Outcome;
import com.expensetracker.expensetracker.service.cards.CardPayoff.Plan;
import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The two claims the screen makes, attacked rather than confirmed: that the answer lies between the
 * ones at the lowest and highest rate, and that a suggested payment is the smallest one that will do.
 */
class CardPayoffTest {

    @Test
    void noMixOfRatesFallsOutsideTheRange() {
        Random random = new Random(20261227);
        int cleared = 0;
        for (int i = 0; i < 20_000; i++) {
            long balance = random.nextLong(1_000, 800_000);
            int low = random.nextInt(0, 40_000);
            int high = low + random.nextInt(0, 15_000);
            Plan plan = i % 2 == 0 ? Plan.fixed(random.nextLong(1_000, 40_000))
                    : new Plan(true, 0, random.nextInt(100, 300), random.nextLong(500, 2_500));
            Outcome best = CardPayoff.run(balance, low, plan);
            Outcome worst = CardPayoff.run(balance, high, plan);

            long owed = balance;
            long cost = 0;
            int months = 0;
            while (owed > 0 && months < CardPayoff.MAX_MONTHS) {
                long interest = CardPayoff.share(owed, random.nextInt(low, high + 1), 1_000_000);
                owed += interest - plan.due(owed, interest);
                cost += interest;
                months++;
            }
            if (owed == 0) {
                cleared++;
                assertThat(best.months()).isNotNull().isLessThanOrEqualTo(months);
                assertThat(best.interest()).isLessThanOrEqualTo(cost);
            } else {
                assertThat(worst.months()).isNull();
            }
            if (worst.months() != null) {
                assertThat(months).isLessThanOrEqualTo(worst.months());
                assertThat(cost).isLessThanOrEqualTo(worst.interest());
            }
        }
        assertThat(cleared).as("otherwise the search proved nothing").isGreaterThan(10_000);
    }

    @Test
    void aSuggestedPaymentIsEnoughAndAPoundLessIsNot() {
        Random random = new Random(42);
        for (int i = 0; i < 5_000; i++) {
            long balance = random.nextLong(1_000, 800_000);
            int rate = random.nextInt(1, 60_000);

            long leaves = CardPayoff.smallestPayment(balance, rate, p -> CardPayoff.leavesPersistentDebt(balance, rate, p));
            assertThat(CardPayoff.leavesPersistentDebt(balance, rate, leaves)).isTrue();
            if (leaves > 0) assertThat(CardPayoff.leavesPersistentDebt(balance, rate, leaves - 100)).isFalse();

            long clears = CardPayoff.smallestPayment(balance, rate, p -> CardPayoff.clearsWithin(balance, rate, p, 36));
            assertThat(CardPayoff.clearsWithin(balance, rate, clears, 36)).isTrue();
            assertThat(CardPayoff.clearsWithin(balance, rate, clears - 100, 36)).isFalse();

            // Halving only finds the smallest if paying more never undoes it.
            long more = leaves + random.nextLong(0, 50_000);
            assertThat(CardPayoff.leavesPersistentDebt(balance, rate, more)).isTrue();
        }
    }

    @Test
    void aPaymentThatOnlyCoversTheInterestNeverClearsIt() {
        assertThat(CardPayoff.run(100_000, 20_000, Plan.fixed(2_000))).isEqualTo(Outcome.NEVER);
        assertThat(CardPayoff.run(100_000, 20_000, Plan.fixed(2_001)).months()).isNotNull();
    }
}
