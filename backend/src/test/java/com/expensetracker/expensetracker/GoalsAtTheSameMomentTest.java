package com.expensetracker.expensetracker;

import com.expensetracker.expensetracker.dto.ContributionRequest;
import com.expensetracker.expensetracker.dto.GoalRequest;
import com.expensetracker.expensetracker.model.Recurrence;
import com.expensetracker.expensetracker.model.SavingsGoal;
import com.expensetracker.expensetracker.model.User;
import com.expensetracker.expensetracker.repository.GoalContributionRepository;
import com.expensetracker.expensetracker.repository.SavingsGoalRepository;
import com.expensetracker.expensetracker.repository.UserRepository;
import com.expensetracker.expensetracker.service.GoalService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static org.assertj.core.api.Assertions.assertThat;

/** Two changes to one goal that overlap. The saved amount must still be the sum of the contributions. */
@SpringBootTest
@Import(FixedClockTestConfig.class)
class GoalsAtTheSameMomentTest {

    static final LocalDate TODAY = LocalDate.parse(FixedClockTestConfig.TODAY);

    @Autowired UserRepository userRepository;
    @Autowired SavingsGoalRepository goalRepository;
    @Autowired GoalContributionRepository contributionRepository;
    @Autowired GoalService goalService;
    @Autowired PlatformTransactionManager transactions;

    User user;

    @BeforeEach
    void seed() {
        // Earlier tests' plans would also be processed, so start from a clean slate of due plans.
        goalRepository.findAll().forEach(g -> {
            g.setPlanNextDate(null);
            goalRepository.save(g);
        });
        user = new User();
        user.setEmail(UUID.randomUUID() + "@example.com");
        user.setPasswordHash("x");
        user.setFullName("Same Moment Test");
        user = userRepository.save(user);
    }

    @Test
    void twoContributionsBothCount() throws Exception {
        Long id = goalService.create(user, holiday()).id();

        overlap(() -> goalService.contribute(user, id, amount("10")), () -> goalService.contribute(user, id, amount("20")));

        assertThat(goal(id).getSavedAmount()).isEqualByComparingTo("30").isEqualByComparingTo(contributions());
    }

    @Test
    void aContributionAndTheRegularSavingBothCount() throws Exception {
        GoalRequest request = holiday();
        request.setPlanAmount(new BigDecimal("50"));
        request.setPlanFrequency(Recurrence.MONTHLY);
        request.setPlanStartDate(TODAY);
        request.setPlanAutoRecord(true);
        Long id = goalService.create(user, request).id();

        overlap(goalService::processPlans, () -> goalService.contribute(user, id, amount("10")));

        assertThat(goal(id).getSavedAmount()).isEqualByComparingTo("60").isEqualByComparingTo(contributions());
        // The contribution must not put the old saving day back, or the same saving would come due again.
        assertThat(goal(id).getPlanNextDate()).isEqualTo(TODAY.plusMonths(1));
    }

    /**
     * Does the first change but keeps its transaction open while the second one starts. With a lock, the second
     * waits until the first is saved. Without one, it works with the old amount, and one of the two is lost.
     */
    private void overlap(Runnable first, Runnable second) throws Exception {
        CompletableFuture<Void> other = new TransactionTemplate(transactions).execute(status -> {
            first.run();
            CompletableFuture<Void> started = CompletableFuture.runAsync(second);
            try {
                started.get(500, TimeUnit.MILLISECONDS);
            } catch (TimeoutException waiting) {
                // It waits for the first one, which is what we want.
            } catch (Exception ex) {
                throw new IllegalStateException(ex);
            }
            return started;
        });
        other.get(10, TimeUnit.SECONDS);
    }

    private SavingsGoal goal(Long id) {
        return goalRepository.findById(id).orElseThrow();
    }

    private BigDecimal contributions() {
        return contributionRepository.totalForUserBetween(user, TODAY.minusYears(1), TODAY.plusYears(1));
    }

    private static GoalRequest holiday() {
        GoalRequest request = new GoalRequest();
        request.setName("Holiday");
        request.setTargetAmount(new BigDecimal("1000"));
        return request;
    }

    private static ContributionRequest amount(String amount) {
        ContributionRequest request = new ContributionRequest();
        request.setAmount(new BigDecimal(amount));
        return request;
    }
}
