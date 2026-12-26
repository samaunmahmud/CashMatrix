package com.expensetracker.expensetracker;

import com.expensetracker.expensetracker.dto.CalendarEventRequest;
import com.expensetracker.expensetracker.dto.CancelWindow;
import com.expensetracker.expensetracker.model.CalendarEvent;
import com.expensetracker.expensetracker.model.EventType;
import com.expensetracker.expensetracker.model.Notification;
import com.expensetracker.expensetracker.model.Recurrence;
import com.expensetracker.expensetracker.model.User;
import com.expensetracker.expensetracker.repository.NotificationRepository;
import com.expensetracker.expensetracker.repository.UserRepository;
import com.expensetracker.expensetracker.security.JwtService;
import com.expensetracker.expensetracker.security.UserPrincipal;
import com.expensetracker.expensetracker.service.CalendarService;
import com.expensetracker.expensetracker.service.CancelWindows;
import com.expensetracker.expensetracker.service.CancelWindows.Kind;
import com.expensetracker.expensetracker.service.CancelWindows.Window;
import com.expensetracker.expensetracker.service.ReminderService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Free trials and the UK's 14 days to cancel. "Today" is Friday 2027-01-15, after the new rules began. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(CancelInTimeTest.January2027.class)
class CancelInTimeTest {

    @TestConfiguration
    static class January2027 {
        @Bean
        @Primary
        Clock januaryClock() {
            return Clock.fixed(Instant.parse("2027-01-15T09:00:00Z"), ZoneId.of("Europe/London"));
        }
    }

    @Autowired CalendarService calendar;
    @Autowired ReminderService reminders;
    @Autowired NotificationRepository notifications;
    @Autowired UserRepository users;
    @Autowired JwtService jwt;
    @Autowired MockMvc mvc;

    User user;

    @BeforeEach
    void newUser() {
        user = new User();
        user.setEmail(UUID.randomUUID() + "@example.com");
        user.setPasswordHash("x");
        user.setFullName("Trial Test");
        users.save(user);
    }

    // --- counting the days ----------------------------------------------------------

    private static Window open(String joined, String firstPayment, Recurrence every, String today) {
        CalendarEvent event = new CalendarEvent();
        event.setType(EventType.SUBSCRIPTION);
        event.setJoinedOn(joined == null ? null : LocalDate.parse(joined));
        event.setStartDate(LocalDate.parse(firstPayment));
        event.setRecurrence(every);
        return CancelWindows.open(event, LocalDate.parse(today)).orElse(null);
    }

    private static Window coolingOff(String payment, String lastDay) {
        return new Window(Kind.COOLING_OFF, LocalDate.parse(payment), LocalDate.parse(lastDay));
    }

    @Test
    void theGovernmentsOwnExampleSignedUpOnTheFirstEndsOnTheFifteenth() {
        assertThat(open("2027-01-01", "2027-01-01", Recurrence.MONTHLY, "2027-01-15")).isEqualTo(coolingOff("2027-01-01", "2027-01-15"));
        assertThat(open("2027-01-01", "2027-01-01", Recurrence.MONTHLY, "2027-01-16")).isNull();
    }

    @Test
    void aTrialIsFreeUntilTheDayBeforeTheFirstPaymentAndThenHasFourteenMoreDays() {
        assertThat(open("2027-01-02", "2027-02-01", Recurrence.MONTHLY, "2027-01-31"))
                .isEqualTo(new Window(Kind.TRIAL, LocalDate.parse("2027-02-01"), LocalDate.parse("2027-01-31")));
        assertThat(open("2027-01-02", "2027-02-01", Recurrence.MONTHLY, "2027-02-01")).isEqualTo(coolingOff("2027-02-01", "2027-02-15"));
        assertThat(open("2027-01-02", "2027-02-01", Recurrence.MONTHLY, "2027-02-16")).isNull();
    }

    @Test
    void aYearlyRenewalOpensANewWindowButAMonthlyOrWeeklyOneDoesNot() {
        assertThat(open("2027-01-10", "2027-01-10", Recurrence.YEARLY, "2028-01-12")).isEqualTo(coolingOff("2028-01-10", "2028-01-24"));
        assertThat(open("2027-01-10", "2027-01-10", Recurrence.YEARLY, "2028-01-09")).isNull();
        assertThat(open("2027-01-10", "2027-01-10", Recurrence.MONTHLY, "2027-02-12")).isNull();
        assertThat(open("2027-01-10", "2027-01-10", Recurrence.WEEKLY, "2027-01-25")).isNull();
        assertThat(open("2028-02-29", "2028-02-29", Recurrence.YEARLY, "2029-03-01")).isEqualTo(coolingOff("2029-02-28", "2029-03-14"));
    }

    @Test
    void contractsMadeBeforeTheRulesBeganArePromisedNothingAfterTheyPay() {
        assertThat(open("2026-12-31", "2027-01-10", Recurrence.YEARLY, "2027-01-09").kind()).isEqualTo(Kind.TRIAL);
        assertThat(open("2026-12-31", "2027-01-10", Recurrence.YEARLY, "2027-01-10")).isNull();
        assertThat(open(null, "2027-01-10", Recurrence.YEARLY, "2027-01-11")).as("they already had it").isNull();
    }

    // --- through the app --------------------------------------------------------------

    private Long add(String title, String joined, String firstPayment, Recurrence every, int remindDays) {
        CalendarEventRequest request = new CalendarEventRequest();
        request.setTitle(title);
        request.setType(EventType.SUBSCRIPTION);
        request.setAmount(new BigDecimal("49.99"));
        request.setJoinedOn(joined == null ? null : LocalDate.parse(joined));
        request.setStartDate(LocalDate.parse(firstPayment));
        request.setRecurrence(every);
        request.setRemindDaysBefore(remindDays);
        return calendar.create(user, request).id();
    }

    private List<Notification> alerts() {
        return notifications.findTop50ByUserOrderByCreatedAtDescIdDesc(user);
    }

    @Test
    void listsWhatCanStillBeCancelledMostUrgentFirst() {
        add("Headspace", "2027-01-03", "2027-01-03", Recurrence.YEARLY, 1); // until the 17th
        add("Audible", "2026-12-20", "2027-01-20", Recurrence.MONTHLY, 1); // an old contract, still on its trial
        add("Calm", "2027-01-14", "2027-01-21", Recurrence.YEARLY, 1);
        add("Netflix", null, "2027-01-15", Recurrence.MONTHLY, 1);

        List<CancelWindow> windows = calendar.cancelInTime(user);

        assertThat(windows).extracting(CancelWindow::title).containsExactly("Headspace", "Audible", "Calm");
        assertThat(windows).extracting(CancelWindow::daysLeft).containsExactly(2L, 4L, 5L);
        assertThat(windows).extracting(CancelWindow::secondChance).containsExactly(false, false, true);
    }

    @Test
    void aTrialsReminderSaysWhatWillBeTakenAndWhen() {
        add("Audible", "2026-12-20", "2027-01-17", Recurrence.MONTHLY, 3);
        reminders.generateReminders(user);
        assertThat(alerts()).singleElement().satisfies(alert -> {
            assertThat(alert.getTitle()).isEqualTo("Audible free trial ends tomorrow");
            assertThat(alert.getMessage()).isEqualTo("£49.99 will be taken on Sun 17 Jan. Cancel before then if you don't want it.");
        });
    }

    @Test
    void remindsOnceShortlyBeforeAPaymentCanNoLongerBeUndone() {
        add("Headspace", "2027-01-03", "2027-01-03", Recurrence.YEARLY, 1);
        add("Calm", "2027-01-04", "2027-01-04", Recurrence.YEARLY, 1); // three days left: not yet

        assertThat(reminders.generateReminders(user)).isEqualTo(1);
        assertThat(reminders.generateReminders(user)).isZero();

        assertThat(alerts()).singleElement().satisfies(alert -> {
            assertThat(alert.getTitle()).isEqualTo("Last chance to cancel Headspace");
            assertThat(alert.getMessage()).isEqualTo("You paid £49.99 on Sun 3 Jan. You can usually still cancel until Sun 17 Jan "
                    + "and get back what you haven't used.");
            assertThat(alert.getLink()).isEqualTo("/calendar?date=2027-01-03");
        });
    }

    @Test
    void theHourlyJobLeavesTheAlertToBeEmailed() {
        add("Headspace", "2027-01-03", "2027-01-03", Recurrence.YEARLY, 1);
        reminders.generateReminders();
        assertThat(alerts()).singleElement().satisfies(alert -> assertThat(alert.isEmailSent()).isFalse());
    }

    @Test
    void aFirstPaymentBeforeSigningUpIsRefusedAndOnlySubscriptionsKeepTheDate() throws Exception {
        assertThatThrownBy(() -> add("Calm", "2027-01-10", "2027-01-09", Recurrence.MONTHLY, 1))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("signed up");

        String token = jwt.generateToken(new UserPrincipal(user));
        mvc.perform(post("/api/calendar/events").header("Authorization", "Bearer " + token).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"title":"Rent","type":"PAYMENT","amount":900,"startDate":"2027-01-20","recurrence":"MONTHLY","joinedOn":"2027-01-01"}"""))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.joinedOn").isEmpty());
        mvc.perform(get("/api/calendar/cancel-in-time").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andExpect(jsonPath("$").isEmpty());
        mvc.perform(get("/api/calendar/cancel-in-time")).andExpect(status().is4xxClientError());
    }
}
