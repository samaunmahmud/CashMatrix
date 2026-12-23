package com.expensetracker.expensetracker;

import com.expensetracker.expensetracker.dto.MoneyBack;
import com.expensetracker.expensetracker.model.BankAccount;
import com.expensetracker.expensetracker.model.Notification;
import com.expensetracker.expensetracker.model.Transaction;
import com.expensetracker.expensetracker.model.User;
import com.expensetracker.expensetracker.repository.BankAccountRepository;
import com.expensetracker.expensetracker.repository.NotificationRepository;
import com.expensetracker.expensetracker.repository.TransactionRepository;
import com.expensetracker.expensetracker.repository.UserRepository;
import com.expensetracker.expensetracker.security.JwtService;
import com.expensetracker.expensetracker.security.UserPrincipal;
import com.expensetracker.expensetracker.service.MoneyBackService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Refunds the user is waiting for, and charges that look like doubles. "Today" is Sunday 2026-09-20. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(FixedClockTestConfig.class)
class MoneyBackTest {

    @Autowired MoneyBackService moneyBack;
    @Autowired UserRepository users;
    @Autowired BankAccountRepository accounts;
    @Autowired TransactionRepository transactions;
    @Autowired NotificationRepository notifications;
    @Autowired JdbcTemplate jdbc;
    @Autowired JwtService jwt;
    @Autowired MockMvc mvc;

    User user;
    BankAccount account;

    @BeforeEach
    void seed() {
        user = newUser();
        account = newAccount(user);
    }

    // --- refunds -----------------------------------------------------------------

    @Test
    void aRefundThatArrivesIsMatchedOnceAndAnnounced() {
        Transaction coat = tx("ASOS.COM 4471", "45.00", "2026-09-10");
        moneyBack.expect(user, coat.getId(), null);
        assertThat(moneyBack.overview(user).waitingFor()).isEqualByComparingTo("45.00");

        List<Transaction> arrived = List.of(tx("ASOS.COM REFUND", "-45.00", "2026-09-18"));
        assertThat(moneyBack.check(user, arrived, false)).isEqualTo(1);
        assertThat(moneyBack.check(user, arrived, false)).as("the same sync again").isZero();

        MoneyBack result = moneyBack.overview(user);
        assertThat(result.waitingFor()).isZero();
        assertThat(result.refunds()).singleElement().satisfies(item -> {
            assertThat(item.receivedAmount()).isEqualByComparingTo("45.00");
            assertThat(item.receivedOn()).isEqualTo(LocalDate.parse("2026-09-18"));
            assertThat(item.late()).isFalse();
        });
        Notification alert = latestAlert();
        assertThat(alert.getMessage()).isEqualTo("£45.00 came back on Fri 18 Sept.");
        assertThat(alert.getLink()).isEqualTo("/transactions");
        assertThat(alert.isEmailSent()).as("still to be emailed: the user wasn't there").isFalse();
    }

    @Test
    void aSmallerRefundIsMatchedButTheShortfallIsPointedOut() {
        moneyBack.expect(user, tx("ASOS.COM", "45.00", "2026-09-10").getId(), null);
        moneyBack.check(user, List.of(tx("ASOS.COM", "-41.05", "2026-09-18")), true);

        assertThat(latestAlert().getMessage()).isEqualTo("£41.05 came back on Fri 18 Sept. You were expecting £45.00.");
        assertThat(latestAlert().isEmailSent()).isTrue();
    }

    @Test
    void moneyFromAnotherShopTooMuchMoneyOrMoneyFromBeforeThePurchaseIsNotTheRefund() {
        Transaction before = tx("ASOS.COM", "-45.00", "2026-09-09");
        moneyBack.expect(user, tx("ASOS.COM", "45.00", "2026-09-10").getId(), null);

        assertThat(moneyBack.check(user, List.of(before, tx("Zara", "-45.00", "2026-09-18"), tx("ASOS.COM", "-80.00", "2026-09-18"),
                tx("ASOS.COM", "12.00", "2026-09-18")), false)).isZero();
        assertThat(moneyBack.overview(user).waitingFor()).isEqualByComparingTo("45.00");
    }

    @Test
    void onePaymentSettlesOnlyOneOfTwoRefundsFromTheSameShop() {
        moneyBack.expect(user, tx("ASOS.COM", "30.00", "2026-09-01").getId(), null);
        moneyBack.expect(user, tx("ASOS.COM", "30.00", "2026-09-05").getId(), null);

        moneyBack.check(user, List.of(tx("ASOS.COM", "-30.00", "2026-09-18")), false);
        assertThat(moneyBack.overview(user).waitingFor()).isEqualByComparingTo("30.00");

        moneyBack.check(user, List.of(tx("ASOS.COM", "-30.00", "2026-09-19")), false);
        assertThat(moneyBack.overview(user).waitingFor()).isZero();
    }

    @Test
    void aRefundThatHadAlreadyArrivedIsFoundWhenItIsAskedAbout() {
        Transaction coat = tx("ASOS.COM", "45.00", "2026-09-10");
        tx("ASOS.COM", "-45.00", "2026-09-15");
        assertThat(moneyBack.expect(user, coat.getId(), null).receivedOn()).isEqualTo(LocalDate.parse("2026-09-15"));
    }

    @Test
    void afterTwoWeeksOneReminderSaysToChaseIt() {
        Long id = moneyBack.expect(user, tx("ASOS.COM", "45.00", "2026-08-20").getId(), new BigDecimal("20.00")).id();
        jdbc.update("update refunds set asked_on = date '2026-09-06' where id = ?", id); // exactly 14 days ago
        assertThat(moneyBack.check(user, List.of(), false)).isZero();

        jdbc.update("update refunds set asked_on = date '2026-09-05' where id = ?", id);
        assertThat(moneyBack.check(user, List.of(), false)).isEqualTo(1);
        assertThat(moneyBack.check(user, List.of(), false)).isZero();
        assertThat(latestAlert().getMessage()).startsWith("You've been waiting for £20.00 since Sat 5 Sept");
        assertThat(moneyBack.overview(user).refunds().get(0).late()).isTrue();
    }

    @Test
    void impossibleRefundsAreRefused() {
        Transaction coat = tx("ASOS.COM", "45.00", "2026-09-10");
        Transaction wages = tx("Northway Salary", "-2650.00", "2026-09-10");
        assertThatThrownBy(() -> moneyBack.expect(user, coat.getId(), new BigDecimal("45.01"))).hasMessage("That's more than you paid.");
        assertThatThrownBy(() -> moneyBack.expect(user, wages.getId(), null)).hasMessageContaining("Only money you paid out");
        moneyBack.expect(user, coat.getId(), null);
        assertThatThrownBy(() -> moneyBack.expect(user, coat.getId(), null)).hasMessageContaining("already waiting");
    }

    // --- double charges ------------------------------------------------------------

    @Test
    void theSameShopAndAmountTwiceInADayIsAskedAboutOnce() {
        tx("DELIVEROO 1", "23.40", "2026-09-17");
        Transaction second = tx("DELIVEROO 2", "23.40", "2026-09-18");

        assertThat(moneyBack.check(user, List.of(second), false)).isEqualTo(1);
        assertThat(moneyBack.check(user, List.of(second), false)).isZero();
        assertThat(latestAlert().getTitle()).isEqualTo("Did Deliveroo charge you twice?");
        assertThat(latestAlert().getMessage()).isEqualTo("£23.40 was taken twice, on Thu 17 Sept and Fri 18 Sept.");
        assertThat(moneyBack.overview(user).doubleCharges()).singleElement()
                .satisfies(d -> assertThat(d.transactionId()).isEqualTo(second.getId()));
    }

    @Test
    void ordinaryRepeatsAreLeftAlone() {
        tx("Pret A Manger", "4.20", "2026-09-17");          // small
        tx("Pret A Manger", "4.20", "2026-09-17");
        tx("Nando's", "18.00", "2026-09-10");               // days apart
        tx("Nando's", "18.00", "2026-09-12");
        tx("Boots", "9.00", "2026-09-10");                  // different amounts
        tx("Boots", "9.50", "2026-09-10");
        for (String day : new String[]{"2026-09-03", "2026-09-10", "2026-09-17"}) { // there and back, every week
            tx("Trainline", "12.50", day);
            tx("Trainline", "12.50", day);
        }
        Transaction pending = tx("Uniqlo", "30.00", "2026-09-19");
        pending.setPending(true);
        transactions.save(pending);
        tx("Uniqlo", "30.00", "2026-09-19");
        tx("Zara", "25.00", "2026-09-10");                  // already given back
        tx("Zara", "25.00", "2026-09-10");
        tx("Zara", "-25.00", "2026-09-14");
        tx("Argos", "40.00", "2026-07-01");                 // long ago
        tx("Argos", "40.00", "2026-07-01");

        assertThat(moneyBack.overview(user).doubleCharges()).isEmpty();
    }

    @Test
    void theSameAmountOnTwoAccountsIsNotADouble() {
        tx("Deliveroo", "23.40", "2026-09-17");
        account = newAccount(user);
        tx("Deliveroo", "23.40", "2026-09-17");
        assertThat(moneyBack.overview(user).doubleCharges()).isEmpty();
    }

    @Test
    void sayingItIsRightOrAskingForItBackSettlesTheQuestion() {
        tx("Deliveroo", "23.40", "2026-09-17");
        Transaction right = tx("Deliveroo", "23.40", "2026-09-17");
        tx("Uniqlo", "30.00", "2026-09-17");
        Transaction wrong = tx("Uniqlo", "30.00", "2026-09-17");
        assertThat(moneyBack.overview(user).doubleCharges()).hasSize(2);

        moneyBack.clearDouble(user, right.getId());
        moneyBack.clearDouble(user, right.getId()); // twice is harmless
        moneyBack.expect(user, wrong.getId(), null);

        MoneyBack after = moneyBack.overview(user);
        assertThat(after.doubleCharges()).isEmpty();
        assertThat(after.waitingFor()).isEqualByComparingTo("30.00");
    }

    // --- the API ---------------------------------------------------------------------

    @Test
    void nobodyCanSeeOrChangeSomeoneElsesRefunds() throws Exception {
        Transaction coat = tx("ASOS.COM", "45.00", "2026-09-10");
        Long refund = moneyBack.expect(user, coat.getId(), null).id();
        Transaction other = tx("Zara", "20.00", "2026-09-10");
        String stranger = "Bearer " + jwt.generateToken(new UserPrincipal(newUser()));

        mvc.perform(get("/api/money-back").header("Authorization", stranger)).andExpect(status().isOk()).andExpect(jsonPath("$.refunds").isEmpty());
        mvc.perform(delete("/api/money-back/refunds/" + refund).header("Authorization", stranger)).andExpect(status().isNotFound());
        mvc.perform(post("/api/money-back/doubles/" + other.getId() + "/clear").header("Authorization", stranger)).andExpect(status().isNotFound());
        mvc.perform(post("/api/money-back/refunds").header("Authorization", stranger).contentType(MediaType.APPLICATION_JSON)
                .content("{\"transactionId\": " + other.getId() + "}")).andExpect(status().isNotFound());
        mvc.perform(get("/api/money-back")).andExpect(status().is4xxClientError());
        assertThat(moneyBack.overview(user).refunds()).hasSize(1);
    }

    @Test
    void theApiStartsAndStopsWaitingAndChecksTheAmount() throws Exception {
        Transaction coat = tx("ASOS.COM", "45.00", "2026-09-10");
        String token = "Bearer " + jwt.generateToken(new UserPrincipal(user));

        for (String bad : new String[]{"-5", "0", "1.999"}) {
            mvc.perform(post("/api/money-back/refunds").header("Authorization", token).contentType(MediaType.APPLICATION_JSON)
                    .content("{\"transactionId\": " + coat.getId() + ", \"amount\": " + bad + "}")).andExpect(status().isBadRequest());
        }
        mvc.perform(post("/api/money-back/refunds").header("Authorization", token).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"transactionId\": " + coat.getId() + ", \"amount\": 20}"))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.amount").value(20)).andExpect(jsonPath("$.merchant").value("ASOS"));
        Long id = moneyBack.overview(user).refunds().get(0).id();
        mvc.perform(delete("/api/money-back/refunds/" + id).header("Authorization", token)).andExpect(status().isNoContent());
        assertThat(moneyBack.overview(user).refunds()).isEmpty();
    }

    // --- helpers -----------------------------------------------------------------------

    private Notification latestAlert() {
        return notifications.findTop50ByUserOrderByCreatedAtDescIdDesc(user).get(0);
    }

    private Transaction tx(String name, String amount, String date) {
        Transaction tx = new Transaction();
        tx.setBankAccount(account);
        tx.setPlaidTransactionId(UUID.randomUUID().toString());
        tx.setName(name);
        tx.setAmount(new BigDecimal(amount));
        tx.setTransactionDate(LocalDate.parse(date));
        return transactions.save(tx);
    }

    private BankAccount newAccount(User owner) {
        BankAccount a = new BankAccount();
        a.setUser(owner);
        a.setPlaidAccessToken("t-" + UUID.randomUUID());
        a.setPlaidItemId("i-" + UUID.randomUUID());
        a.setPlaidAccountId("a-" + UUID.randomUUID());
        a.setName("Current");
        a.setCurrency("GBP");
        return accounts.save(a);
    }

    private User newUser() {
        User u = new User();
        u.setEmail(UUID.randomUUID() + "@example.com");
        u.setPasswordHash("x");
        u.setFullName("Refund Test");
        return users.save(u);
    }
}
