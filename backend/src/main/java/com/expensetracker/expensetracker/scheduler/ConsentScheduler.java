package com.expensetracker.expensetracker.scheduler;

import com.expensetracker.expensetracker.model.BankConsent;
import com.expensetracker.expensetracker.model.Notification;
import com.expensetracker.expensetracker.repository.NotificationRepository;
import com.expensetracker.expensetracker.service.BankConsentService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDate;

/**
 * Keeps bank consents honest once a day: warns before one runs out, and marks the ones that
 * have.
 *
 * The warning matters as much as the expiry. A consent that lapses silently looks to the user
 * like the app quietly breaking — balances stop moving, with no reason given — so they are
 * told while they can still do something about it.
 *
 * Settings:
 *   app.consent.enabled  turn the daily check off (default true)
 *   app.consent.cron     when to run (default 07:30)
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "app.consent.enabled", havingValue = "true", matchIfMissing = true)
public class ConsentScheduler {

    /**
     * Three nudges, not one a day for a fortnight: two weeks out, a week out, and the day
     * before. More often than that is noise people learn to ignore.
     */
    public static final long[] WARN_AT_DAYS = {14, 7, 1};

    private final BankConsentService consents;
    private final NotificationRepository notifications;
    private final Clock clock;

    @Scheduled(cron = "${app.consent.cron:0 30 7 * * *}", zone = "${app.reminders.zone:Europe/London}")
    public void run() {
        int warned = warnAboutExpiring();
        int expired = consents.expireLapsed();
        if (warned > 0 || expired > 0) {
            log.info("Consent check: {} warning(s) raised, {} consent(s) expired", warned, expired);
        }
    }

    /**
     * Tells each user about a bank connection that will soon need their agreement again.
     *
     * @return how many warnings were raised
     */
    public int warnAboutExpiring() {
        int created = 0;
        for (BankConsent consent : consents.expiringSoon()) {
            long days = consents.daysLeft(consent);
            if (!shouldWarnAt(days)) continue;

            // The job can run more than once a day, and a consent sits at "7 days left" for a
            // whole day; the key makes a repeat harmless.
            String key = "consent-" + consent.getId() + "-" + consent.getConfirmedAt().toEpochMilli() + "-d" + days;
            if (notifications.existsByAlertKey(key)) continue;

            try {
                notifications.save(warning(consent, days, key));
                created++;
            } catch (RuntimeException ex) {
                // One user's notification failing must not stop everyone else being warned.
                log.warn("Could not warn user {} about consent {}: {}",
                        consent.getUser().getId(), consent.getId(), ex.getMessage());
            }
        }
        return created;
    }

    public static boolean shouldWarnAt(long daysLeft) {
        for (long d : WARN_AT_DAYS) {
            if (d == daysLeft) return true;
        }
        return false;
    }

    private Notification warning(BankConsent consent, long days, String key) {
        String bank = consent.getInstitutionName() == null ? "your bank" : consent.getInstitutionName();
        Notification notification = new Notification();
        notification.setUser(consent.getUser());
        notification.setAlertKey(key);
        notification.setLink("/settings");
        notification.setDueDate(LocalDate.now(clock));
        notification.setTitle("Confirm you still want to share " + bank);
        notification.setMessage(days == 1
                ? "Your permission for " + bank + " runs out tomorrow. Confirm it in Settings, or CashMatrix "
                  + "will stop reading that account."
                : "Your permission for " + bank + " runs out in " + days + " days. The rules say we must ask "
                  + "every 90 days. Confirm it in Settings to keep your balances up to date.");
        return notification;
    }
}
