package com.expensetracker.expensetracker.service;

import com.expensetracker.expensetracker.model.CalendarEvent;
import com.expensetracker.expensetracker.model.EventType;
import com.expensetracker.expensetracker.model.Notification;
import com.expensetracker.expensetracker.model.User;
import com.expensetracker.expensetracker.repository.CalendarEventRepository;
import com.expensetracker.expensetracker.repository.NotificationRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Locale;

/**
 * Turns upcoming calendar items into notifications.
 *
 * A reminder is created once the due date is within the item's "remind me N days
 * before" window, and again is never created for the same occurrence (the
 * database enforces that). Items that were missed keep producing a reminder for
 * a short grace period so a server that was asleep on the due date still tells
 * the user, just later.
 */
@Service
@RequiredArgsConstructor
public class ReminderService {

    static final int OVERDUE_GRACE_DAYS = 7;
    static final int MAX_REMIND_DAYS = 30;
    static final int CLOSING_NOTICE_DAYS = 2;

    private final CalendarEventRepository eventRepository;
    private final NotificationRepository notificationRepository;
    private final Clock clock;

    /** Reminders for every user. Called by the scheduler. */
    @Transactional
    public int generateReminders() {
        LocalDate today = LocalDate.now(clock);
        return createDueReminders(eventRepository.findByNextDueDateBetween(
                today.minusDays(OVERDUE_GRACE_DAYS), today.plusDays(MAX_REMIND_DAYS)), today, false)
                + remindBeforeWindowsClose(eventRepository.findByJoinedOnGreaterThanEqual(CancelWindows.RULES_START), today, false);
    }

    /** Reminders for one user. Called when they open their notifications. */
    @Transactional
    public int generateReminders(User user) {
        LocalDate today = LocalDate.now(clock);
        return createDueReminders(eventRepository.findByUserAndNextDueDateBetween(
                user, today.minusDays(OVERDUE_GRACE_DAYS), today.plusDays(MAX_REMIND_DAYS)), today, true)
                + remindBeforeWindowsClose(eventRepository.findByUserAndJoinedOnGreaterThanEqual(user, CancelWindows.RULES_START), today, true);
    }

    /**
     * Subscriptions are charged automatically, so once the day has passed they simply
     * move on to their next occurrence. Bills and tasks wait for the user to confirm.
     */
    @Transactional
    public int rollSubscriptionsForward() {
        LocalDate today = LocalDate.now(clock);
        int rolled = 0;
        for (CalendarEvent event : eventRepository.findByTypeAndNextDueDateBefore(EventType.SUBSCRIPTION, today)) {
            if (event.getRecurrence().isRecurring()) {
                event.setNextDueDate(event.getRecurrence().firstOnOrAfter(event.getStartDate(), today));
                rolled++;
            }
        }
        return rolled;
    }

    private int createDueReminders(List<CalendarEvent> candidates, LocalDate today, boolean userIsPresent) {
        int created = 0;
        for (CalendarEvent event : candidates) {
            if (!event.isActive()) {
                continue;
            }
            LocalDate due = event.getNextDueDate();
            if (today.isBefore(due.minusDays(event.getRemindDaysBefore()))) {
                continue; // too early to bother them
            }
            if (notificationRepository.existsByEventAndDueDate(event, due)) {
                continue; // already reminded for this occurrence
            }
            Notification notification = buildNotification(event, due, today);
            if (userIsPresent) {
                // They are in the app right now and will see it there.
                notification.setEmailSent(true);
                notification.setPushSent(true);
            }
            notificationRepository.save(notification);
            created++;
        }
        return created;
    }

    /** One more alert, two days before a payment that has been taken can no longer be undone. */
    private int remindBeforeWindowsClose(List<CalendarEvent> candidates, LocalDate today, boolean userIsPresent) {
        int created = 0;
        for (CalendarEvent event : candidates) {
            CancelWindows.Window window = CancelWindows.open(event, today).orElse(null);
            if (window == null || window.kind() != CancelWindows.Kind.COOLING_OFF) {
                continue;
            }
            // The day of the alert is never the day of a payment (those are 7, 14, 28 or more days apart), so it
            // can't take the place of a payment's own reminder.
            LocalDate alertDay = window.lastDay().minusDays(CLOSING_NOTICE_DAYS);
            if (today.isBefore(alertDay) || notificationRepository.existsByEventAndDueDate(event, alertDay)) {
                continue;
            }
            String paid = event.getAmount() != null ? "You paid " + Money.format(event.getAmount(), null) : "The payment was taken";
            Notification notification = new Notification();
            notification.setUser(event.getUser());
            notification.setEvent(event);
            notification.setDueDate(alertDay);
            notification.setTitle("Last chance to cancel " + event.getTitle());
            notification.setMessage(paid + " on " + window.payment().format(DAY) + ". You can usually still cancel until "
                    + window.lastDay().format(DAY) + " and get back what you haven't used.");
            notification.setLink("/calendar?date=" + window.payment());
            notification.setEmailSent(userIsPresent);
            notification.setPushSent(userIsPresent);
            notificationRepository.save(notification);
            created++;
        }
        return created;
    }

    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("EEE d MMM", Locale.UK);

    private Notification buildNotification(CalendarEvent event, LocalDate due, LocalDate today) {
        long days = ChronoUnit.DAYS.between(today, due);
        String when;
        if (days == 0) {
            when = "due today";
        } else if (days == 1) {
            when = "due tomorrow";
        } else if (days > 1) {
            when = "due in " + days + " days";
        } else if (days == -1) {
            when = "was due yesterday";
        } else {
            when = "was due " + (-days) + " days ago";
        }

        // "£142.00 payment due on Sat 3 Oct.", or for a task without an amount "Task due on Sat 3 Oct."
        String kind = event.getType().name().toLowerCase(Locale.ROOT);
        String what = event.getAmount() != null
                ? Money.format(event.getAmount(), null) + " " + kind
                : Character.toUpperCase(kind.charAt(0)) + kind.substring(1);

        Notification notification = new Notification();
        notification.setUser(event.getUser());
        notification.setEvent(event);
        notification.setDueDate(due);
        boolean trialEnding = CancelWindows.open(event, today).filter(w -> w.kind() == CancelWindows.Kind.TRIAL).isPresent();
        if (trialEnding) {
            notification.setTitle(event.getTitle() + " free trial ends " + (days == 1 ? "today" : days == 2 ? "tomorrow" : "in " + (days - 1) + " days"));
            notification.setMessage((event.getAmount() != null ? Money.format(event.getAmount(), null) + " will be taken" : "The first payment is")
                    + " on " + due.format(DAY) + ". Cancel before then if you don't want it.");
        } else {
            notification.setTitle(event.getTitle() + " " + when);
            notification.setMessage(what + (days < 0 ? " was due on " : " due on ") + due.format(DAY) + ".");
        }
        return notification;
    }
}
