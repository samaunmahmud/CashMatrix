package com.expensetracker.expensetracker;

import com.expensetracker.expensetracker.model.BankAccount;
import com.expensetracker.expensetracker.model.Transaction;
import com.expensetracker.expensetracker.model.User;
import com.expensetracker.expensetracker.repository.BankAccountRepository;
import com.expensetracker.expensetracker.repository.TransactionRepository;
import com.expensetracker.expensetracker.repository.UserRepository;
import com.expensetracker.expensetracker.security.JwtService;
import com.expensetracker.expensetracker.security.UserPrincipal;
import com.expensetracker.expensetracker.service.BudgetService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Splitting a bill with the people you live with.
 *
 * <p>The figure that matters is not the balance between flatmates — it is what the split does to
 * the user's own spending. A flatshare's groceries on one card are not one person's spending, and
 * a budget that says otherwise is wrong in a direction that matters.
 */
@SpringBootTest
@AutoConfigureMockMvc
class SharingTest {

    @Autowired MockMvc mvc;
    @Autowired UserRepository users;
    @Autowired BankAccountRepository accounts;
    @Autowired TransactionRepository transactions;
    @Autowired BudgetService budgets;
    @Autowired JwtService jwt;

    User user;
    BankAccount account;
    String auth;

    @BeforeEach
    void anAccountWithSomeShopping() {
        user = new User();
        user.setEmail(UUID.randomUUID() + "@example.com");
        user.setPasswordHash("x");
        user.setFullName("Sharing Test");
        user = users.save(user);
        auth = "Bearer " + jwt.generateToken(new UserPrincipal(user));

        account = new BankAccount();
        account.setUser(user);
        account.setName("Current account");
        account.setType("depository");
        account = accounts.save(account);
    }

    private Transaction spend(String name, String amount, String category) {
        Transaction tx = new Transaction();
        tx.setBankAccount(account);
        tx.setName(name);
        tx.setAmount(new BigDecimal(amount));
        tx.setTransactionDate(LocalDate.now());
        tx.setPlaidCategory(category);
        tx.setPending(false);
        return transactions.save(tx);
    }

    private BigDecimal spentThisMonth() {
        return transactions.findByBankAccountInAndWithdrawnAtIsNullOrderByTransactionDateDesc(java.util.List.of(account))
                .stream()
                .filter(tx -> tx.getAmount().signum() > 0)
                .map(Transaction::getYourShare)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    @Test
    void splittingABillEvenlyLeavesTheUserTheirOwnShareAndKeepsTheOddPennies() throws Exception {
        Transaction shopping = spend("Tesco", "90.00", "Groceries");

        mvc.perform(post("/api/sharing/transactions/{id}/split", shopping.getId())
                        .header("Authorization", auth).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"evenlyWith\":[\"Priya\",\"Sam\"]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].amount").value(30.00));

        // Three ways: £30 each, and the user's own share is what is left.
        assertThat(transactions.findById(shopping.getId()).orElseThrow().getYourShare())
                .isEqualByComparingTo("30.00");
        assertThat(spentThisMonth()).as("the budget counts a third, not the lot")
                .isEqualByComparingTo("30.00");
    }

    @Test
    void anOddAmountLeavesTheSparePenniesWithTheUserRatherThanChargingThemOut() throws Exception {
        Transaction shopping = spend("Tesco", "10.00", "Groceries");

        mvc.perform(post("/api/sharing/transactions/{id}/split", shopping.getId())
                        .header("Authorization", auth).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"evenlyWith\":[\"Priya\",\"Sam\"]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].amount").value(3.33));

        // £10 three ways is £3.33 each and a penny over; the user keeps the penny.
        assertThat(transactions.findById(shopping.getId()).orElseThrow().getYourShare())
                .isEqualByComparingTo("3.34");
    }

    @Test
    void unevenSharesAreAllowedBecauseBillsAreNotAlwaysEven() throws Exception {
        Transaction bill = spend("Thames Water", "120.00", "Bills");

        mvc.perform(post("/api/sharing/transactions/{id}/split", bill.getId())
                        .header("Authorization", auth).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"shares\":{\"Priya\":70.00}}"))
                .andExpect(status().isOk());

        assertThat(transactions.findById(bill.getId()).orElseThrow().getYourShare())
                .isEqualByComparingTo("50.00");
    }

    @Test
    void moreThanTheBillCannotBeSplitOffIt() throws Exception {
        Transaction bill = spend("Thames Water", "40.00", "Bills");

        mvc.perform(post("/api/sharing/transactions/{id}/split", bill.getId())
                        .header("Authorization", auth).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"shares\":{\"Priya\":30.00,\"Sam\":30.00}}"))
                .andExpect(status().isBadRequest());

        assertThat(transactions.findById(bill.getId()).orElseThrow().getYourShare())
                .isEqualByComparingTo("40.00");
    }

    @Test
    void theWholeBillCanBelongToSomebodyElse() throws Exception {
        Transaction theirs = spend("Argos", "25.00", "Shopping");

        mvc.perform(post("/api/sharing/transactions/{id}/split", theirs.getId())
                        .header("Authorization", auth).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"shares\":{\"Sam\":25.00}}"))
                .andExpect(status().isOk());

        assertThat(transactions.findById(theirs.getId()).orElseThrow().getYourShare())
                .as("somebody else's shopping on your card is not your spending")
                .isEqualByComparingTo("0.00");
        assertThat(spentThisMonth()).isEqualByComparingTo("0.00");
    }

    @Test
    void theRunningBalanceAddsUpTheirSharesAndTakesOffWhatTheyHavePaid() throws Exception {
        mvc.perform(post("/api/sharing/transactions/{id}/split", spend("Tesco", "60.00", "Groceries").getId())
                .header("Authorization", auth).contentType(MediaType.APPLICATION_JSON)
                .content("{\"shares\":{\"Priya\":30.00}}")).andExpect(status().isOk());
        mvc.perform(post("/api/sharing/transactions/{id}/split", spend("Pizza", "24.00", "Eating out").getId())
                .header("Authorization", auth).contentType(MediaType.APPLICATION_JSON)
                .content("{\"shares\":{\"Priya\":12.00}}")).andExpect(status().isOk());

        mvc.perform(get("/api/sharing/balances").header("Authorization", auth))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].name").value("Priya"))
                .andExpect(jsonPath("$[0].theirShareOfBills").value(42.00))
                .andExpect(jsonPath("$[0].owed").value(42.00))
                .andExpect(jsonPath("$[0].billsShared").value(2))
                .andExpect(jsonPath("$[0].summary").value("Priya owes you £42.00."));

        Long priya = Long.valueOf(
                com.jayway.jsonpath.JsonPath.read(mvc.perform(get("/api/sharing/people").header("Authorization", auth))
                        .andReturn().getResponse().getContentAsString(), "$[0].id").toString());

        mvc.perform(post("/api/sharing/people/{id}/settle", priya)
                        .header("Authorization", auth).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":40.00,\"note\":\"bank transfer\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.settled").value(40.00))
                .andExpect(jsonPath("$.owed").value(2.00))
                .andExpect(jsonPath("$.summary").value("Priya owes you £2.00."));
    }

    @Test
    void payingSomebodyBackPutsTheBalanceTheOtherWayAndSaysSo() throws Exception {
        mvc.perform(post("/api/sharing/people").header("Authorization", auth)
                .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Sam\"}"))
                .andExpect(status().isCreated());
        Long sam = Long.valueOf(
                com.jayway.jsonpath.JsonPath.read(mvc.perform(get("/api/sharing/people").header("Authorization", auth))
                        .andReturn().getResponse().getContentAsString(), "$[0].id").toString());

        mvc.perform(post("/api/sharing/people/{id}/settle", sam)
                        .header("Authorization", auth).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":15.00}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.owed").value(-15.00))
                .andExpect(jsonPath("$.summary").value("You owe Sam £15.00."));
    }

    @Test
    void splittingAgainReplacesTheSplitRatherThanAddingToIt() throws Exception {
        Transaction bill = spend("Tesco", "60.00", "Groceries");
        String url = "/api/sharing/transactions/" + bill.getId() + "/split";

        mvc.perform(post(url).header("Authorization", auth).contentType(MediaType.APPLICATION_JSON)
                .content("{\"shares\":{\"Priya\":30.00}}")).andExpect(status().isOk());
        mvc.perform(post(url).header("Authorization", auth).contentType(MediaType.APPLICATION_JSON)
                .content("{\"shares\":{\"Priya\":20.00}}")).andExpect(status().isOk());

        assertThat(transactions.findById(bill.getId()).orElseThrow().getYourShare()).isEqualByComparingTo("40.00");

        mvc.perform(delete(url).header("Authorization", auth)).andExpect(status().isNoContent());
        assertThat(transactions.findById(bill.getId()).orElseThrow().getYourShare()).isEqualByComparingTo("60.00");
    }

    @Test
    void theTransactionListCarriesTheUsersOwnShare() throws Exception {
        Transaction bill = spend("Tesco", "90.00", "Groceries");
        mvc.perform(post("/api/sharing/transactions/{id}/split", bill.getId())
                .header("Authorization", auth).contentType(MediaType.APPLICATION_JSON)
                .content("{\"shares\":{\"Priya\":60.00}}")).andExpect(status().isOk());

        mvc.perform(get("/api/transactions").header("Authorization", auth))
                .andExpect(jsonPath("$[0].amount").value(90.00))
                .andExpect(jsonPath("$[0].yourShare").value(30.00))
                .andExpect(jsonPath("$[0].sharedWith[0].name").value("Priya"))
                .andExpect(jsonPath("$[0].sharedWith[0].amount").value(60.00));
    }

    @Test
    void oneUserCannotSplitAnothersBillOrSeeTheirPeople() throws Exception {
        Transaction mine = spend("Tesco", "20.00", "Groceries");
        User other = new User();
        other.setEmail(UUID.randomUUID() + "@example.com");
        other.setPasswordHash("x");
        other.setFullName("Someone else");
        other = users.save(other);
        String theirs = "Bearer " + jwt.generateToken(new UserPrincipal(other));

        mvc.perform(post("/api/sharing/transactions/{id}/split", mine.getId())
                        .header("Authorization", theirs).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"shares\":{\"Sam\":5.00}}"))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/sharing/balances").header("Authorization", theirs))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isEmpty());
    }
}
