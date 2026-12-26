package com.expensetracker.expensetracker;

import com.expensetracker.expensetracker.model.BankAccount;
import com.expensetracker.expensetracker.model.Transaction;
import com.expensetracker.expensetracker.model.User;
import com.expensetracker.expensetracker.repository.BankAccountRepository;
import com.expensetracker.expensetracker.repository.TransactionRepository;
import com.expensetracker.expensetracker.repository.UserRepository;
import com.expensetracker.expensetracker.security.JwtService;
import com.expensetracker.expensetracker.security.UserPrincipal;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** "Today" is 2026-09-20, so the month in progress is September and the comparison runs against August. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(FixedClockTestConfig.class)
class SpendingChangeApiTest {

    @Autowired MockMvc mvc;
    @Autowired JwtService jwtService;
    @Autowired UserRepository userRepository;
    @Autowired BankAccountRepository bankAccountRepository;
    @Autowired TransactionRepository transactionRepository;

    User user;
    BankAccount account;

    @BeforeEach
    void seed() {
        user = newUser();
        account = newAccount(user);

        // Enough whole months behind July for groceries to have a usual swing.
        spend("Groceries", "200.00", "2026-04-10");
        spend("Groceries", "212.00", "2026-05-10");
        spend("Groceries", "206.00", "2026-06-10");

        // July: four shops at £55. August: five, at £61.85 — one more shop, each dearer.
        spend("Groceries", "52.40", "2026-07-04");
        spend("Groceries", "61.15", "2026-07-11");
        spend("Groceries", "48.90", "2026-07-18");
        spend("Groceries", "57.55", "2026-07-25");
        spend("Groceries", "58.70", "2026-08-03");
        spend("Groceries", "64.25", "2026-08-08");
        spend("groceries", "55.10", "2026-08-15");   // same category, different capitals
        spend("Groceries", "69.40", "2026-08-22");
        spend("GROCERIES", "61.80", "2026-08-29");

        // Transport: half as many journeys, each half as much again.
        spend("Transport", "18.00", "2026-07-06");
        spend("Transport", "18.00", "2026-07-13");
        spend("Transport", "18.00", "2026-07-20");
        spend("Transport", "18.00", "2026-07-27");
        spend("Transport", "27.50", "2026-08-05");
        spend("Transport", "26.90", "2026-08-19");

        // Money arriving, which is not spending.
        spend("Salary", "-2400.00", "2026-07-28");
        spend("Salary", "-2400.00", "2026-08-28");
    }

    @Test
    void saysHowMuchOfEachCategorysChangeWasPayingMoreOftenAndHowMuchWasPayingMore() throws Exception {
        mvc.perform(get("/api/insights/changes").param("month", "2026-08").header("Authorization", auth()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.before").value("2026-07"))
                .andExpect(jsonPath("$.after").value("2026-08"))
                .andExpect(jsonPath("$.afterPartial").value(false))
                .andExpect(jsonPath("$.categories[0].category").value("Groceries"))
                .andExpect(jsonPath("$.categories[0].paymentsBefore").value(4))
                .andExpect(jsonPath("$.categories[0].paymentsAfter").value(5))
                .andExpect(jsonPath("$.categories[0].totalBefore").value(220.00))
                .andExpect(jsonPath("$.categories[0].totalAfter").value(309.25))
                .andExpect(jsonPath("$.categories[0].averageBefore").value(55.00))
                .andExpect(jsonPath("$.categories[0].averageAfter").value(61.85))
                .andExpect(jsonPath("$.categories[0].change").value(89.25))
                .andExpect(jsonPath("$.categories[0].howOften").value(58.43))
                .andExpect(jsonPath("$.categories[0].howMuch").value(30.82))
                .andExpect(jsonPath("$.categories[0].cause").value("HOW_OFTEN"))
                .andExpect(jsonPath("$.categories[0].unusual").value(true))
                .andExpect(jsonPath("$.categories[1].category").value("Transport"))
                .andExpect(jsonPath("$.categories[1].change").value(-17.60))
                .andExpect(jsonPath("$.categories[1].howOften").value(-45.20))
                .andExpect(jsonPath("$.categories[1].howMuch").value(27.60))
                .andExpect(jsonPath("$.categories[1].cause").value("BOTH"))
                // Income is not spending, so there is no Salary row.
                .andExpect(jsonPath("$.categories.length()").value(2))
                .andExpect(jsonPath("$.change").value(71.65))
                .andExpect(jsonPath("$.howOften").value(13.23))
                .andExpect(jsonPath("$.howMuch").value(58.42));
    }

    @Test
    void defaultsToTheMonthInProgressAndSaysSo() throws Exception {
        mvc.perform(get("/api/insights/changes").header("Authorization", auth()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.before").value("2026-08"))
                .andExpect(jsonPath("$.after").value("2026-09"))
                .andExpect(jsonPath("$.afterPartial").value(true));
    }

    @Test
    void refusesAMonthThatHasNotHappenedAndRubbishInput() throws Exception {
        mvc.perform(get("/api/insights/changes").param("month", "2027-01").header("Authorization", auth()))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/insights/changes").param("month", "soon").header("Authorization", auth()))
                .andExpect(status().isBadRequest());
    }

    @Test
    void needsAuthenticationLikeEverythingElse() throws Exception {
        mvc.perform(get("/api/insights/changes")).andExpect(status().isUnauthorized());
    }

    @Test
    void comesBackEmptyRatherThanBrokenForSomeoneWithNoBank() throws Exception {
        User nobody = newUser();
        mvc.perform(get("/api/insights/changes").header("Authorization", auth(nobody)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.categories.length()").value(0))
                .andExpect(jsonPath("$.change").value(0))
                .andExpect(jsonPath("$.historyStart").value(nullValue()));
    }

    @Test
    void leavesACategoryWithoutEnoughHistoryUnjudgedRatherThanGuessing() throws Exception {
        User newcomer = newUser();
        account = newAccount(newcomer);
        spend("Coffee", "3.20", "2026-07-02");
        spend("Coffee", "3.20", "2026-07-16");
        spend("Coffee", "9.90", "2026-08-04");

        mvc.perform(get("/api/insights/changes").param("month", "2026-08").header("Authorization", auth(newcomer)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.categories[0].category").value("Coffee"))
                .andExpect(jsonPath("$.categories[0].usualSwing").value(nullValue()))
                .andExpect(jsonPath("$.categories[0].unusual").value(false));
    }

    private void spend(String category, String amount, String date) {
        Transaction tx = new Transaction();
        tx.setBankAccount(account);
        tx.setPlaidTransactionId(UUID.randomUUID().toString());
        tx.setName(category);
        tx.setPlaidCategory(category);
        tx.setAmount(new BigDecimal(amount));
        tx.setTransactionDate(LocalDate.parse(date));
        transactionRepository.save(tx);
    }

    private BankAccount newAccount(User owner) {
        BankAccount a = new BankAccount();
        a.setUser(owner);
        a.setPlaidAccessToken("t-" + UUID.randomUUID());
        a.setPlaidItemId("i-" + UUID.randomUUID());
        a.setPlaidAccountId("a-" + UUID.randomUUID());
        a.setName("Current");
        return bankAccountRepository.save(a);
    }

    private User newUser() {
        User u = new User();
        u.setEmail(UUID.randomUUID() + "@example.com");
        u.setPasswordHash("x");
        u.setFullName("Change Test");
        return userRepository.save(u);
    }

    private String auth() {
        return auth(user);
    }

    private String auth(User u) {
        return "Bearer " + jwtService.generateToken(new UserPrincipal(u));
    }
}
