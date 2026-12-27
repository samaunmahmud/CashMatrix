package com.expensetracker.expensetracker;

import com.expensetracker.expensetracker.model.BankAccount;
import com.expensetracker.expensetracker.model.Transaction;
import com.expensetracker.expensetracker.model.User;
import com.expensetracker.expensetracker.repository.BankAccountRepository;
import com.expensetracker.expensetracker.repository.TransactionRepository;
import com.expensetracker.expensetracker.repository.TransferLinkRepository;
import com.expensetracker.expensetracker.repository.UserRepository;
import com.expensetracker.expensetracker.service.DemoAccountService;
import tools.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.util.AopTestUtils;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsStringIgnoringCase;
import static org.hamcrest.Matchers.greaterThan;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** "Today" is 2026-09-20. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(FixedClockTestConfig.class)
class DemoAccountTest {

    static final String DEMO_EMAIL = "sam.carter@cashmatrix.example";

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired UserRepository userRepository;
    @Autowired BankAccountRepository bankAccountRepository;
    @Autowired TransactionRepository transactionRepository;
    @Autowired TransferLinkRepository linkRepository;
    @Autowired DemoAccountService demoAccountService;

    String token;

    @BeforeEach
    void openTheDemo() throws Exception {
        String body = mvc.perform(post("/api/auth/demo"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value(DEMO_EMAIL))
                .andExpect(jsonPath("$.fullName").value("Sam Carter"))
                .andExpect(jsonPath("$.demo").value(true))
                .andReturn().getResponse().getContentAsString();
        token = json.readTree(body).get("token").asString();
    }

    @Test
    void theDemoComesWithAccountsHistoryBudgetsGoalsAndACalendar() throws Exception {
        mvc.perform(get("/api/accounts").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(4)))
                .andExpect(jsonPath("$[*].type", hasItem("credit")))
                .andExpect(jsonPath("$[0].currency").value("GBP"));
        mvc.perform(get("/api/transactions").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()", greaterThan(1500)))
                .andExpect(jsonPath("$[0].transactionDate").value(FixedClockTestConfig.TODAY));
        mvc.perform(get("/api/budgets").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.budgets", hasSize(5)));
        mvc.perform(get("/api/goals").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(3)))
                .andExpect(jsonPath("$[0].name").value("Holiday in Lisbon"))
                .andExpect(jsonPath("$[0].savedAmount").value(870.0));
        mvc.perform(get("/api/calendar/events").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(10)));
        mvc.perform(get("/api/insights").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk());
        mvc.perform(get("/api/insights/summary").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk());
    }

    @Test
    void theDemoShowsARecentPriceRiseAndTheCalendarHasTheNewPrice() throws Exception {
        mvc.perform(get("/api/notifications").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].title", hasItem("Spotify has gone up to £12.99")));
        mvc.perform(get("/api/calendar/events").header("Authorization", "Bearer " + token))
                .andExpect(jsonPath("$[?(@.title == 'Spotify')].amount", hasItem(12.99)));
    }

    @Test
    void subscriptionsNotYetOnTheCalendarAreSuggestedIncludingAYearlyOne() throws Exception {
        mvc.perform(get("/api/subscriptions/suggestions").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].name", hasItem("Disney Plus")))
                .andExpect(jsonPath("$[*].name", hasItem("Amazon Prime")))
                .andExpect(jsonPath("$[?(@.name == 'Netflix')]").isEmpty());
    }

    @Test
    void theDemoHasACardWhosePaymentsMostlyGoOnInterest() throws Exception {
        mvc.perform(get("/api/cards/cost").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.name == 'Harbour Card')].verdict", hasItem("PERSISTENT")))
                .andExpect(jsonPath("$[?(@.name == 'Rewards Credit Card')].verdict", hasItem("NO_COST")));
        // Interest comes monthly like a subscription, but nobody can cancel it.
        mvc.perform(get("/api/subscriptions/suggestions").header("Authorization", "Bearer " + token))
                .andExpect(jsonPath("$[*].name", not(hasItem(containsStringIgnoringCase("interest")))))
                .andExpect(jsonPath("$[*].name", not(hasItem(containsStringIgnoringCase("fee")))));
    }

    /** The demo account on a server that ran before the second card was added. */
    @Test
    void anOlderDemoAccountIsGivenTheSecondCardAndItsHistory() throws Exception {
        User user = userRepository.findByEmail(DEMO_EMAIL).orElseThrow();
        List<BankAccount> accounts = bankAccountRepository.findByUser(user);
        BankAccount oldCard = accounts.stream().filter(a -> a.getName().equals("Harbour Card")).findFirst().orElseThrow();
        List<String> before = harbourIds(accounts);
        linkRepository.deleteAll();
        transactionRepository.deleteAll(transactionRepository.findByBankAccountInOrderByTransactionDateDesc(accounts).stream()
                .filter(tx -> tx.getPlaidTransactionId().startsWith("demo-old-card-")).toList());
        bankAccountRepository.delete(oldCard);
        ReflectionTestUtils.setField((Object) AopTestUtils.getUltimateTargetObject(demoAccountService), "freshOn", null);

        mvc.perform(post("/api/auth/demo")).andExpect(status().isOk());

        assertThat(harbourIds(bankAccountRepository.findByUser(user))).isEqualTo(before).hasSizeGreaterThan(90);
    }

    private List<String> harbourIds(List<BankAccount> accounts) {
        return transactionRepository.findByBankAccountInOrderByTransactionDateDesc(accounts).stream()
                .map(Transaction::getPlaidTransactionId).filter(id -> id.startsWith("demo-old-card-")).sorted().toList();
    }

    @Test
    void openingTheDemoAgainReusesTheSameAccountAndData() throws Exception {
        User user = userRepository.findByEmail(DEMO_EMAIL).orElseThrow();
        long before = transactionRepository.findByBankAccountInOrderByTransactionDateDesc(bankAccountRepository.findByUser(user)).size();

        mvc.perform(post("/api/auth/demo")).andExpect(status().isOk());
        mvc.perform(post("/api/transactions/sync").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk());

        assertThat(bankAccountRepository.findByUser(user)).hasSize(4);
        assertThat(transactionRepository.findByBankAccountInOrderByTransactionDateDesc(bankAccountRepository.findByUser(user)))
                .hasSize((int) before);
    }

    @Test
    void theDemoIsReadOnly() throws Exception {
        mvc.perform(post("/api/budgets").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"category\":\"Pets\",\"monthlyLimit\":50}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.demo").value(true))
                .andExpect(jsonPath("$.error").isNotEmpty());
        mvc.perform(delete("/api/goals/1").header("Authorization", "Bearer " + token))
                .andExpect(status().isForbidden());
        mvc.perform(put("/api/settings/notifications").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"emailEnabled\":true}"))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/plaid/link-token").header("Authorization", "Bearer " + token))
                .andExpect(status().isForbidden());

        mvc.perform(get("/api/budgets").header("Authorization", "Bearer " + token))
                .andExpect(jsonPath("$.budgets", hasSize(5)));
    }

    @Test
    void nobodyCanSignUpAsOrLogInToTheDemoAccountWithAPassword() throws Exception {
        mvc.perform(post("/api/auth/signup").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("email", DEMO_EMAIL, "password", "password123", "fullName", "Impostor"))))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("email", DEMO_EMAIL, "password", "password123"))))
                .andExpect(status().isBadRequest());
    }

    @Test
    void otherPeopleCanStillChangeTheirOwnData() throws Exception {
        String email = java.util.UUID.randomUUID() + "@example.com";
        String body = mvc.perform(post("/api/auth/signup").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("email", email, "password", "password123", "fullName", "Real Person"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.demo").value(false))
                .andReturn().getResponse().getContentAsString();
        mvc.perform(post("/api/budgets").header("Authorization", "Bearer " + json.readTree(body).get("token").asString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"category\":\"Pets\",\"monthlyLimit\":50}"))
                .andExpect(status().isCreated());
    }
}
