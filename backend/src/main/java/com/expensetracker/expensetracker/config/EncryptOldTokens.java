package com.expensetracker.expensetracker.config;

import com.expensetracker.expensetracker.security.TokenCipher;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** Encrypts the bank tokens that were stored before encryption was added. Finds nothing to do on later starts. */
@Slf4j
@Component
@RequiredArgsConstructor
public class EncryptOldTokens implements ApplicationRunner {

    private final JdbcTemplate jdbc;
    private final TokenCipher cipher;

    @Override
    public void run(ApplicationArguments args) {
        int changed = 0;
        // Plain SQL, because the entity never shows whether the stored value was encrypted.
        for (var row : jdbc.queryForList("SELECT id, plaid_access_token FROM bank_accounts WHERE plaid_access_token NOT LIKE 'enc:%'")) {
            String token = (String) row.get("plaid_access_token");
            changed += jdbc.update("UPDATE bank_accounts SET plaid_access_token = ? WHERE id = ? AND plaid_access_token = ?",
                    cipher.encrypt(token), row.get("id"), token);
        }
        if (changed > 0) log.info("Encrypted {} bank tokens that were stored as plain text", changed);
    }
}
