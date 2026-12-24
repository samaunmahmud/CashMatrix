package com.expensetracker.expensetracker.service;

import com.expensetracker.expensetracker.model.BankAccount;
import com.expensetracker.expensetracker.repository.BankAccountRepository;
import com.expensetracker.expensetracker.repository.BankConsentRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Gives a consent record to bank connections made before consents existed.
 *
 * Without this, everyone who had already linked a bank would stop syncing the moment this
 * feature shipped, with no way back except reconnecting — which is a worse outcome for them
 * than the problem being fixed. The FCA handled the same transition by giving firms four
 * months to reconfirm existing customers rather than cutting them off on day one.
 *
 * So each existing connection gets a consent dated from when the bank was actually linked,
 * and a fresh 90-day window from today, with the history saying it was backfilled. Those users
 * will be asked to reconfirm within the next 90 days like everyone else.
 *
 * Idempotent: a connection that already has a consent is left alone, so restarting changes
 * nothing.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ConsentBackfill implements ApplicationRunner {

    private final BankAccountRepository bankAccounts;
    private final BankConsentRepository consents;
    private final BankConsentService consentService;

    @Override
    public void run(ApplicationArguments args) {
        int created = backfill();
        if (created > 0) {
            log.info("Gave a consent record to {} bank connection(s) linked before consent tracking. "
                    + "Each has 90 days before the user is asked to reconfirm.", created);
        }
    }

    /** @return how many consents were created */
    public int backfill() {
        // One consent per login, so group the accounts by their Plaid item first.
        Map<String, BankAccount> oneAccountPerItem = new LinkedHashMap<>();
        Map<String, Integer> countPerItem = new LinkedHashMap<>();
        for (BankAccount account : bankAccounts.findAll()) {
            if (account.getPlaidItemId() == null) continue;
            String key = account.getUser().getId() + "|" + account.getPlaidItemId();
            oneAccountPerItem.putIfAbsent(key, account);
            countPerItem.merge(key, 1, Integer::sum);
        }

        int created = 0;
        for (Map.Entry<String, BankAccount> entry : oneAccountPerItem.entrySet()) {
            BankAccount account = entry.getValue();
            boolean alreadyKnown = consents
                    .findByUserAndPlaidItemId(account.getUser(), account.getPlaidItemId())
                    .isPresent();
            if (alreadyKnown) continue;

            var consent = consentService.grant(account.getUser(), account.getPlaidItemId(), null,
                    countPerItem.getOrDefault(entry.getKey(), 1));
            // Say when they really connected the bank, rather than pretending they agreed today.
            if (account.getCreatedAt() != null) {
                consent.setGrantedAt(account.getCreatedAt());
                consents.save(consent);
            }
            created++;
        }
        return created;
    }
}
