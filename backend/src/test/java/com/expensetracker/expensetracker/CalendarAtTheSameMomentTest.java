package com.expensetracker.expensetracker;

import com.expensetracker.expensetracker.dto.CalendarEventRequest;
import com.expensetracker.expensetracker.model.CalendarEvent;
import com.expensetracker.expensetracker.model.EventType;
import com.expensetracker.expensetracker.model.Recurrence;
import com.expensetracker.expensetracker.model.User;
import com.expensetracker.expensetracker.repository.CalendarEventRepository;
import com.expensetracker.expensetracker.repository.UserRepository;
import com.expensetracker.expensetracker.service.CalendarService;
import com.expensetracker.expensetracker.service.ReminderService;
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

/** Two changes to one calendar item that overlap. Neither may undo the other. */
@SpringBootTest
@Import(FixedClockTestConfig.class)
class CalendarAtTheSameMomentTest {

    static final LocalDate TODAY = LocalDate.parse(FixedClockTestConfig.TODAY);
    static final LocalDate DUE = TODAY.plusDays(5);

    @Autowired UserRepository userRepository;
    @Autowired CalendarEventRepository eventRepository;
    @Autowired CalendarService calendarService;
    @Autowired ReminderService reminderService;
    @Autowired PlatformTransactionManager transactions;

    User user;

    @BeforeEach
    void seed() {
        user = new User();
        user.setEmail(UUID.randomUUID() + "@example.com");
        user.setPasswordHash("x");
        user.setFullName("Same Moment Test");
        user = userRepository.save(user);
    }

    @Test
    void markingAsPaidKeepsANewAmount() throws Exception {
        Long id = calendarService.create(user, rent("50", DUE)).id();

        overlap(() -> calendarService.complete(user, id, DUE), () -> calendarService.update(user, id, rent("75", DUE)));

        assertThat(event(id).getAmount()).isEqualByComparingTo("75");
        assertThat(event(id).getNextDueDate()).isEqualTo(DUE.plusMonths(1));
    }

    @Test
    void aNewAmountKeepsThePayment() throws Exception {
        Long id = calendarService.create(user, rent("50", DUE)).id();

        overlap(() -> calendarService.update(user, id, rent("75", DUE)), () -> calendarService.complete(user, id, DUE));

        assertThat(event(id).getAmount()).isEqualByComparingTo("75");
        assertThat(event(id).getNextDueDate()).isEqualTo(DUE.plusMonths(1));
    }

    @Test
    void theDueDateBelongsToTheNewStartDate() throws Exception {
        LocalDate moved = DUE.plusDays(3);
        Long paidFirst = calendarService.create(user, rent("50", DUE)).id();
        Long movedFirst = calendarService.create(user, rent("50", DUE)).id();

        overlap(() -> calendarService.complete(user, paidFirst, DUE), () -> calendarService.update(user, paidFirst, rent("50", moved)));
        overlap(() -> calendarService.update(user, movedFirst, rent("50", moved)), () -> calendarService.complete(user, movedFirst, DUE));

        for (Long id : new Long[] {paidFirst, movedFirst}) {
            assertThat(event(id).getStartDate()).isEqualTo(moved);
            assertThat(event(id).getNextDueDate()).isEqualTo(moved);
        }
    }

    @Test
    void aDoublePressMovesABillOnlyOneMonth() throws Exception {
        Long id = calendarService.create(user, rent("50", DUE)).id();

        overlap(() -> calendarService.complete(user, id, DUE), () -> calendarService.complete(user, id, DUE));

        assertThat(event(id).getNextDueDate()).isEqualTo(DUE.plusMonths(1));
    }

    @Test
    void theBackgroundJobKeepsANewAmount() throws Exception {
        CalendarEventRequest request = rent("50", DUE);
        request.setType(EventType.SUBSCRIPTION);
        Long id = calendarService.create(user, request).id();
        CalendarEvent charged = event(id);
        charged.setStartDate(TODAY.minusDays(1));
        charged.setNextDueDate(TODAY.minusDays(1));
        eventRepository.save(charged);
        request.setStartDate(TODAY.minusDays(1));
        request.setAmount(new BigDecimal("75"));

        overlap(reminderService::rollSubscriptionsForward, () -> calendarService.update(user, id, request));

        assertThat(event(id).getAmount()).isEqualByComparingTo("75");
        assertThat(event(id).getNextDueDate()).isEqualTo(TODAY.minusDays(1).plusMonths(1));
    }

    /**
     * Does the first change but keeps its transaction open while the second one starts. With a lock, the second
     * waits until the first is saved. Without one, it works with the old item, and one of the two is lost.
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

    private CalendarEvent event(Long id) {
        return eventRepository.findById(id).orElseThrow();
    }

    private static CalendarEventRequest rent(String amount, LocalDate startDate) {
        CalendarEventRequest request = new CalendarEventRequest();
        request.setTitle("Rent");
        request.setType(EventType.PAYMENT);
        request.setAmount(new BigDecimal(amount));
        request.setStartDate(startDate);
        request.setRecurrence(Recurrence.MONTHLY);
        return request;
    }
}
