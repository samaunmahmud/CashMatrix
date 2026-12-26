package com.expensetracker.expensetracker;

import com.expensetracker.expensetracker.model.BankAccount;
import com.expensetracker.expensetracker.model.Transaction;
import com.expensetracker.expensetracker.model.User;
import com.expensetracker.expensetracker.repository.BalanceCheckRepository;
import com.expensetracker.expensetracker.repository.BankAccountRepository;
import com.expensetracker.expensetracker.repository.NotificationRepository;
import com.expensetracker.expensetracker.repository.TransactionRepository;
import com.expensetracker.expensetracker.repository.UserRepository;
import com.expensetracker.expensetracker.security.JwtService;
import com.expensetracker.expensetracker.security.UserPrincipal;
import com.expensetracker.expensetracker.service.BankConsentService;
import com.expensetracker.expensetracker.service.PlaidService;
import com.expensetracker.expensetracker.service.TransactionService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * A bank's first word on a transaction is not its last: a £1 card hold settles at £62.40, a name is
 * tidied up, a charge is withdrawn. What the app does about that, end to end.
 */
@SpringBootTest
@AutoConfigureMockMvc
class WhenTheBankChangesItsMindTest {

    @Autowired MockMvc mvc;
    @Autowired UserRepository users;
    @Autowired BankAccountRepository accounts;
    @Autowired TransactionRepository transactions;
    @Autowired BalanceCheckRepository balanceChecks;
    @Autowired NotificationRepository notifications;
    @Autowired TransactionService sync;
    @Autowired BankConsentService consents;
    @Autowired JwtService jwt;
    @MockitoBean PlaidService plaid;

    User user;
    BankAccount account;
    String token;

    @BeforeEach
    void linkABank() {
        user = new User();
        user.setEmail(UUID.randomUUID() + "@example.com");
        user.setPasswordHash("x");
        user.setFullName("Bank Changes Test");
        user = users.save(user);

        token = "access-" + UUID.randomUUID();
        account = new BankAccount();
        account.setUser(user);
        account.setPlaidAccessToken(token);
        account.setPlaidItemId("item-" + token);
        account.setPlaidAccountId("acc-" + UUID.randomUUID());
        account.setName("Current account");
        account.setType("depository");
        account.setSubtype("checking");
        account = accounts.save(account);
        // A bank is only read while the user's consent to it is live.
        consents.grant(user, account.getPlaidItemId(), "Test Bank", 1);
    }

    /**
     * What Plaid returns for this login on the next sync.
     *
     * <p>Plaid's {@code /transactions/get} hands back the <i>whole</i> window every time, not just
     * what is new since last time, so a test that passes only the new rows is not describing a bank:
     * it is describing a bank that withdrew everything else. Each call here is the complete window.
     */
    private void plaidReturns(List<Map<String, Object>> page, String balance) {
        when(plaid.getTransactions(eq(token), anyString(), anyString(), anyInt()))
                .thenReturn(Map.of("total_transactions", page.size(), "transactions", page));
        when(plaid.getAccounts(token)).thenReturn(Map.of("accounts", List.of(
                Map.of("account_id", account.getPlaidAccountId(), "mask", "4821",
                        "balances", Map.of("current", new BigDecimal(balance), "iso_currency_code", "GBP")))));
    }

    private Map<String, Object> charge(String id, String amount, boolean pending, String name) {
        return Map.of("transaction_id", id, "account_id", account.getPlaidAccountId(), "name", name,
                "amount", new BigDecimal(amount), "date", LocalDate.now().minusDays(2).toString(),
                "pending", pending, "category", List.of("Travel", "Gas Stations"));
    }

    private Transaction stored(String plaidId) {
        return transactions.findByPlaidTransactionId(plaidId).orElseThrow();
    }

    private String auth() {
        return "Bearer " + jwt.generateToken(new UserPrincipal(user));
    }

    @Test
    void aPoundHoldThatSettlesAtSixtyPoundsIsCorrectedRatherThanKeptAtAPound() throws Exception {
        String id = "fuel-" + UUID.randomUUID();
        plaidReturns(List.of(charge(id, "1.00", true, "SHELL 0123")), "500.00");
        sync.syncTransactions(user);                       // first import: history, no alerts

        plaidReturns(List.of(charge(id, "62.40", false, "Shell")), "437.60");
        sync.syncTransactions(user);

        Transaction after = stored(id);
        assertThat(after.getAmount()).isEqualByComparingTo("62.40");
        assertThat(after.getPending()).isFalse();
        assertThat(after.getName()).isEqualTo("Shell");

        mvc.perform(get("/api/transactions/{id}/history", after.getId()).header("Authorization", auth()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.what=='AMOUNT')].was").value("1.00"))
                .andExpect(jsonPath("$[?(@.what=='AMOUNT')].now").value("62.40"))
                .andExpect(jsonPath("$[?(@.what=='AMOUNT')].moneyChange").value(61.40))
                .andExpect(jsonPath("$[?(@.what=='PENDING')]").exists())
                .andExpect(jsonPath("$[?(@.what=='NAME')]").exists());

        // The list carries what it started at, so the user can see the app was not simply wrong.
        mvc.perform(get("/api/transactions").header("Authorization", auth()))
                .andExpect(jsonPath("$[0].amount").value(62.40))
                .andExpect(jsonPath("$[0].amendedFrom").value(1.00))
                .andExpect(jsonPath("$[0].withdrawn").value(false));

        assertThat(notifications.findTop50ByUserOrderByCreatedAtDescIdDesc(user))
                .anySatisfy(alert -> {
                    assertThat(alert.getTitle()).isEqualTo("A charge settled for more");
                    assertThat(alert.getMessage()).contains("was £1.00").contains("now £62.40");
                });
    }

    @Test
    void aChargeTheBankTakesBackIsKeptOnTheScreenAndOutOfTheTotals() throws Exception {
        String id = "reversed-" + UUID.randomUUID();
        plaidReturns(List.of(charge(id, "30.00", false, "Hotel")), "470.00");
        sync.syncTransactions(user);

        plaidReturns(List.of(), "500.00");                 // the bank no longer mentions it
        sync.syncTransactions(user);

        Transaction after = stored(id);
        assertThat(after.getWithdrawnAt()).as("kept, not deleted").isNotNull();
        assertThat(transactions.findByBankAccountInAndWithdrawnAtIsNullOrderByTransactionDateDesc(List.of(account)))
                .as("left out of anything that totals money").isEmpty();

        mvc.perform(get("/api/transactions").header("Authorization", auth()))
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].withdrawn").value(true));

        assertThat(notifications.findTop50ByUserOrderByCreatedAtDescIdDesc(user))
                .anySatisfy(alert -> assertThat(alert.getTitle()).isEqualTo("A charge was taken back"));
    }

    @Test
    void aBalanceTheTransactionsExplainIsReportedAsAddingUp() throws Exception {
        Map<String, Object> first = charge("a-" + UUID.randomUUID(), "20.00", false, "Tesco");
        plaidReturns(List.of(first), "500.00");
        sync.syncTransactions(user);

        Map<String, Object> second = charge("b-" + UUID.randomUUID(), "35.50", false, "Boots");
        plaidReturns(List.of(first, second), "464.50");
        sync.syncTransactions(user);

        mvc.perform(get("/api/accounts/checks").header("Authorization", auth()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].verdict").value("ACCOUNTED_FOR"))
                .andExpect(jsonPath("$[0].expected").value(464.50))
                .andExpect(jsonPath("$[0].difference").value(0.00));
    }

    @Test
    void moneyThatLeavesWithNoTransactionToExplainItIsSaidOutLoud() throws Exception {
        Map<String, Object> only = charge("c-" + UUID.randomUUID(), "10.00", false, "Tesco");
        plaidReturns(List.of(only), "500.00");
        sync.syncTransactions(user);

        plaidReturns(List.of(only), "420.00");             // £80 gone, nothing to show for it
        sync.syncTransactions(user);

        mvc.perform(get("/api/accounts/checks").header("Authorization", auth()))
                .andExpect(jsonPath("$[0].verdict").value("UNEXPLAINED"))
                .andExpect(jsonPath("$[0].difference").value(-80.00))
                .andExpect(jsonPath("$[0].explanation")
                        .value(org.hamcrest.Matchers.containsString("£80.00 has left the account")));

        assertThat(notifications.findTop50ByUserOrderByCreatedAtDescIdDesc(user))
                .anySatisfy(alert -> assertThat(alert.getTitle())
                        .isEqualTo("The figures on Current account don't add up"));
    }

    /**
     * The case a naive reconciliation gets wrong. The hold was counted when it arrived; when it
     * settles, £61.40 more leaves the account with no new transaction to show for it, and only the
     * amendment explains where it went.
     */
    @Test
    void aHoldThatSettlesForMoreIsWhatAccountsForTheMissingMoney() {
        String id = "hold-" + UUID.randomUUID();
        plaidReturns(List.of(charge(id, "1.00", true, "SHELL 0123")), "499.00");
        sync.syncTransactions(user);                       // the pound is already off the balance

        plaidReturns(List.of(charge(id, "62.40", false, "Shell")), "437.60");
        sync.syncTransactions(user);

        assertThat(balanceChecks.findFirstByBankAccountOrderByCheckedAtDesc(account).orElseThrow())
                .satisfies(check -> {
                    assertThat(check.getVerdict().name()).as("the amendment accounts for it")
                            .isEqualTo("ACCOUNTED_FOR");
                    assertThat(check.getExpectedBalance()).isEqualByComparingTo("437.60");
                    assertThat(check.getMovementsCounted()).isEqualTo(1);
                });
    }

    @Test
    void aSyncThatOnlyGotHalfItsPagesNeverCallsTheRestWithdrawn() {
        String kept = "kept-" + UUID.randomUUID();
        plaidReturns(List.of(charge(kept, "12.00", false, "Tesco")), "500.00");
        sync.syncTransactions(user);

        // The bank says there are 40 transactions but hands over one page and then nothing: a sync
        // that fell over halfway looks exactly like a bank withdrawing a month of charges.
        when(plaid.getTransactions(eq(token), anyString(), anyString(), eq(0)))
                .thenReturn(Map.of("total_transactions", 40, "transactions",
                        List.of(charge("other-" + UUID.randomUUID(), "5.00", false, "Greggs"))));
        when(plaid.getTransactions(eq(token), anyString(), anyString(), eq(1)))
                .thenReturn(Map.of("total_transactions", 40, "transactions", List.of()));
        when(plaid.getAccounts(token)).thenReturn(Map.of("accounts", List.of()));
        sync.syncTransactions(user);

        assertThat(stored(kept).getWithdrawnAt()).isNull();
    }

    @Test
    void aCreditCardIsLeftAloneBecauseItsBalanceCountsTheOtherWay() throws Exception {
        account.setType("credit");
        account.setSubtype("credit card");
        accounts.save(account);
        Map<String, Object> onTheCard = charge("card-" + UUID.randomUUID(), "25.00", false, "Amazon");
        plaidReturns(List.of(onTheCard), "300.00");
        sync.syncTransactions(user);
        plaidReturns(List.of(onTheCard), "275.00");
        sync.syncTransactions(user);

        mvc.perform(get("/api/accounts/checks").header("Authorization", auth()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isEmpty());
    }

    @Test
    void oneUserNeverSeesAnothersChecksOrHistory() throws Exception {
        plaidReturns(List.of(charge("mine-" + UUID.randomUUID(), "10.00", false, "Tesco")), "500.00");
        sync.syncTransactions(user);
        Long mine = transactions.findByBankAccountInOrderByTransactionDateDesc(List.of(account)).get(0).getId();

        User other = new User();
        other.setEmail(UUID.randomUUID() + "@example.com");
        other.setPasswordHash("x");
        other.setFullName("Someone else");
        other = users.save(other);
        String theirs = "Bearer " + jwt.generateToken(new UserPrincipal(other));

        mvc.perform(get("/api/transactions/{id}/history", mine).header("Authorization", theirs))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/accounts/checks").header("Authorization", theirs))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isEmpty());
    }
}
