package com.expensetracker.expensetracker;

import com.expensetracker.expensetracker.config.EncryptOldTokens;
import com.expensetracker.expensetracker.model.BankAccount;
import com.expensetracker.expensetracker.model.User;
import com.expensetracker.expensetracker.repository.BankAccountRepository;
import com.expensetracker.expensetracker.repository.UserRepository;
import com.expensetracker.expensetracker.service.BankAccountService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Bank tokens are encrypted where they are stored, and passwords can't be guessed without limit. */
@SpringBootTest
@AutoConfigureMockMvc
class AccountProtectionTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired UserRepository users;
    @Autowired BankAccountRepository accounts;
    @Autowired BankAccountService accountService;
    @Autowired EncryptOldTokens encryptOldTokens;

    private BankAccount linkedAccount(String token) {
        User user = new User();
        user.setEmail(UUID.randomUUID() + "@example.com");
        user.setPasswordHash("x");
        user.setFullName("Bank Owner");
        users.save(user);
        BankAccount account = new BankAccount();
        account.setUser(user);
        account.setPlaidAccessToken(token);
        account.setPlaidItemId("item");
        account.setPlaidAccountId(UUID.randomUUID().toString());
        return accounts.save(account);
    }

    private String stored(BankAccount account) {
        return jdbc.queryForObject("SELECT plaid_access_token FROM bank_accounts WHERE id = ?", String.class, account.getId());
    }

    private String read(BankAccount account) {
        return accounts.findById(account.getId()).orElseThrow().getPlaidAccessToken();
    }

    @Test
    void theDatabaseHoldsOnlyAnEncryptedTokenAndTheAppReadsTheRealOne() {
        BankAccount account = linkedAccount("access-sandbox-secret");
        assertThat(stored(account)).startsWith("enc:v1:").doesNotContain("secret");
        assertThat(read(account)).isEqualTo("access-sandbox-secret");
    }

    @Test
    void tokensStoredBeforeEncryptionAreEncryptedOnceAtTheNextStart() {
        BankAccount account = linkedAccount("placeholder");
        jdbc.update("UPDATE bank_accounts SET plaid_access_token = 'access-old' WHERE id = ?", account.getId());

        encryptOldTokens.run(null);
        String afterFirst = stored(account);
        encryptOldTokens.run(null);

        assertThat(afterFirst).startsWith("enc:v1:");
        assertThat(stored(account)).isEqualTo(afterFirst);
        assertThat(read(account)).isEqualTo("access-old");
    }

    @Test
    void linkingTheBankAgainReplacesATokenThatCanNoLongerBeRead() {
        BankAccount account = linkedAccount("placeholder");
        jdbc.update("UPDATE bank_accounts SET plaid_access_token = 'enc:v1:made-with-another-key' WHERE id = ?", account.getId());

        accountService.saveAccounts(account.getUser(), "access-new", "item-new",
                Map.of("accounts", List.of(Map.of("account_id", account.getPlaidAccountId()))));

        assertThat(read(account)).isEqualTo("access-new");
    }

    @Test
    void afterTenWrongPasswordsEvenTheRightOneHasToWait() throws Exception {
        String email = UUID.randomUUID() + "@example.com";
        mvc.perform(post("/api/auth/signup").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("email", email, "password", "password123", "fullName", "Guess Me"))))
                .andExpect(status().isOk());

        for (int i = 0; i < 10; i++) logIn(email, "wrong-password").andExpect(status().isBadRequest());

        logIn(email, "password123")
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists("Retry-After"))
                .andExpect(jsonPath("$.error").value(containsString("Too many tries")));
    }

    private ResultActions logIn(String email, String password) throws Exception {
        return mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("email", email, "password", password))));
    }
}
