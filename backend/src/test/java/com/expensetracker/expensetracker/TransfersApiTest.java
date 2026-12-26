package com.expensetracker.expensetracker;

import com.expensetracker.expensetracker.model.*;
import com.expensetracker.expensetracker.repository.*;
import com.expensetracker.expensetracker.security.JwtService;
import com.expensetracker.expensetracker.security.UserPrincipal;
import com.expensetracker.expensetracker.service.transfers.TransferService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Moving money between your own accounts, end to end: that the app finds it, that the
 * figures stop counting it, and that the user has the last word.
 *
 * <p>"Today" is 2026-09-20 (see {@link FixedClockTestConfig}).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(FixedClockTestConfig.class)
class TransfersApiTest {

    @Autowired MockMvc mvc;
    @Autowired JwtService jwtService;
    @Autowired UserRepository userRepository;
    @Autowired BankAccountRepository bankAccountRepository;
    @Autowired TransactionRepository transactionRepository;
    @Autowired BudgetRepository budgetRepository;
    @Autowired TransferLinkRepository linkRepository;
    @Autowired TransferService transferService;

    User user;
    BankAccount current;
    BankAccount savings;
    BankAccount card;
    String token;

    @BeforeEach
    void seed() {
        user = newUser();
        current = account("Current Account", "depository", "checking", "1000.00");
        savings = account("Easy Saver", "depository", "savings", "5000.00");
        card = account("Rewards Credit Card", "credit", "credit card", "300.00");
        token = jwtService.generateToken(new UserPrincipal(user));

        // Real spending in September, in one category so a budget can be put against it.
        tx(current, "Tesco", "Groceries", "60.00", "2026-09-02");
        tx(current, "Sainsbury's", "Groceries", "40.00", "2026-09-12");
        // £500 swept into savings: not spending, and not income either.
        tx(current, "Transfer to Easy Saver", "TRANSFER_OUT_SAVINGS", "500.00", "2026-09-05");
        tx(savings, "Transfer from Current", "TRANSFER_IN_SAVINGS", "-500.00", "2026-09-05");
    }

    @Test
    void findsTheSweepAndStopsCountingItAsSpending() throws Exception {
        mvc.perform(get("/api/transfers").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].status").value("LINKED"))
                .andExpect(jsonPath("$[0].confidence").value("HIGH"))
                .andExpect(jsonPath("$[0].amount").value(500.00))
                .andExpect(jsonPath("$[0].out.accountName").value("Current Account"))
                .andExpect(jsonPath("$[0].in.accountName").value("Easy Saver"))
                .andExpect(jsonPath("$[0].reason").value(
                        "The same amount left Current Account and arrived in Easy Saver, on the same day."));

        // £100 of shopping, and nothing else: the £500 each way has gone from both totals.
        mvc.perform(get("/api/insights?months=2").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.months[?(@.month == '2026-09')].spent").value(List.of(100.00)))
                .andExpect(jsonPath("$.months[?(@.month == '2026-09')].moneyIn").value(List.of(0)));
    }

    @Test
    void wouldHaveCountedItTwiceWithoutTheLink() throws Exception {
        // Same data, with the user having said it is not a transfer: the old behaviour, on purpose.
        transferService.refresh(user);
        TransferLink link = linkRepository.findByUser(user).get(0);
        mvc.perform(post("/api/transfers/" + link.getId() + "/reject").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REJECTED"));

        mvc.perform(get("/api/insights?months=2").header("Authorization", "Bearer " + token))
                .andExpect(jsonPath("$.months[?(@.month == '2026-09')].spent").value(List.of(600.00)))
                .andExpect(jsonPath("$.months[?(@.month == '2026-09')].moneyIn").value(List.of(500.00)));

        // And it stays rejected when the matcher runs again.
        transferService.refresh(user);
        assertThat(linkRepository.findByUser(user))
                .singleElement()
                .extracting(TransferLink::getStatus)
                .isEqualTo(TransferLink.Status.REJECTED);
    }

    @Test
    void keepsTheSweepOutOfABudget() throws Exception {
        Budget budget = new Budget();
        budget.setUser(user);
        budget.setCategory("Groceries");
        budget.setMonthlyLimit(new BigDecimal("200.00"));
        budgetRepository.save(budget);

        transferService.refresh(user);

        // The sweep is uncategorised as far as a budget is concerned, so what it must not do
        // is show up in the month's total spending.
        mvc.perform(get("/api/budgets").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalSpent").value(100.00));
    }

    @Test
    void asksAboutAMoveTheBankDidNotLabel() throws Exception {
        tx(current, "FPS TO EASY SAVER", null, "100.00", "2026-09-10");
        tx(savings, "FPS FROM CURRENT", null, "-100.00", "2026-09-12");

        mvc.perform(get("/api/transfers").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.amount == 100.00)].status").value(List.of("SUGGESTED")));

        // Until the user says yes, it is still counted: £100 shopping + £100 moved.
        mvc.perform(get("/api/insights?months=2").header("Authorization", "Bearer " + token))
                .andExpect(jsonPath("$.months[?(@.month == '2026-09')].spent").value(List.of(200.00)));

        TransferLink suggested = linkRepository.findByUser(user).stream()
                .filter(l -> l.getStatus() == TransferLink.Status.SUGGESTED)
                .findFirst().orElseThrow();
        mvc.perform(post("/api/transfers/" + suggested.getId() + "/confirm").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("LINKED"))
                .andExpect(jsonPath("$.decidedByUser").value(true));

        mvc.perform(get("/api/insights?months=2").header("Authorization", "Bearer " + token))
                .andExpect(jsonPath("$.months[?(@.month == '2026-09')].spent").value(List.of(100.00)));
    }

    @Test
    void pairsACardBillWithThePaymentTheCardReceived() throws Exception {
        tx(current, "Rewards Credit Card payment", "LOAN_PAYMENTS_CREDIT_CARD_PAYMENT", "180.00", "2026-09-04");
        tx(card, "PAYMENT RECEIVED THANK YOU", null, "-180.00", "2026-09-05");

        mvc.perform(get("/api/transfers").header("Authorization", "Bearer " + token))
                .andExpect(jsonPath("$[?(@.amount == 180.00)].status").value(List.of("LINKED")))
                .andExpect(jsonPath("$[?(@.amount == 180.00)].reason").value(List.of(
                        "The same amount left Current Account and arrived in Rewards Credit Card, a day apart.")));
    }

    @Test
    void stillTakesTheSweepOffTheCurrentAccountBalanceForecast() throws Exception {
        transferService.refresh(user);

        // The balance forecast is about current accounts only. The £500 really did leave
        // the current account, so it must not be ignored there, even though it is ignored
        // in a total that covers both accounts.
        assertThat(transferService.excludedTransactionIds(user, List.of(current.getId(), savings.getId())))
                .as("a total covering both ends of the move ignores both legs")
                .hasSize(2);
        assertThat(transferService.excludedTransactionIds(user, List.of(current.getId())))
                .as("a total covering only the current account still counts the money leaving it")
                .isEmpty();
    }

    @Test
    void leavesOtherPeoplesTransfersAlone() throws Exception {
        transferService.refresh(user);
        TransferLink link = linkRepository.findByUser(user).get(0);

        User stranger = newUser();
        String strangerToken = jwtService.generateToken(new UserPrincipal(stranger));
        mvc.perform(post("/api/transfers/" + link.getId() + "/confirm")
                        .header("Authorization", "Bearer " + strangerToken))
                .andExpect(status().isBadRequest());

        assertThat(linkRepository.findById(link.getId()).orElseThrow().isDecidedByUser()).isFalse();
    }

    @Test
    void needsSomeoneLoggedIn() throws Exception {
        mvc.perform(get("/api/transfers")).andExpect(status().isUnauthorized());
    }

    @Test
    void findsNothingForSomeoneWithOneAccount() {
        User loner = newUser();
        BankAccount only = new BankAccount();
        only.setUser(loner);
        only.setPlaidAccessToken("t-" + UUID.randomUUID());
        only.setPlaidItemId("i-" + UUID.randomUUID());
        only.setPlaidAccountId("a-" + UUID.randomUUID());
        only.setName("Current");
        only.setType("depository");
        only.setCurrency("GBP");
        bankAccountRepository.save(only);

        assertThat(transferService.refresh(loner)).isZero();
        assertThat(linkRepository.findByUser(loner)).isEmpty();
    }

    // ---- helpers ----

    private User newUser() {
        User created = new User();
        created.setEmail(UUID.randomUUID() + "@example.com");
        created.setFullName("Transfer Tester");
        created.setPasswordHash("x");
        return userRepository.save(created);
    }

    private BankAccount account(String name, String type, String subtype, String balance) {
        BankAccount created = new BankAccount();
        created.setUser(user);
        created.setPlaidAccessToken("t-" + UUID.randomUUID());
        created.setPlaidItemId("i-" + UUID.randomUUID());
        created.setPlaidAccountId("a-" + UUID.randomUUID());
        created.setName(name);
        created.setType(type);
        created.setSubtype(subtype);
        created.setCurrency("GBP");
        created.setCurrentBalance(new BigDecimal(balance));
        created.setAvailableBalance(new BigDecimal(balance));
        return bankAccountRepository.save(created);
    }

    private Transaction tx(BankAccount account, String name, String category, String amount, String date) {
        Transaction transaction = new Transaction();
        transaction.setBankAccount(account);
        transaction.setPlaidTransactionId("t-" + UUID.randomUUID());
        transaction.setName(name);
        transaction.setPlaidCategory(category);
        transaction.setAmount(new BigDecimal(amount));
        transaction.setTransactionDate(LocalDate.parse(date));
        return transactionRepository.save(transaction);
    }
}
