package com.expensetracker.expensetracker;

import com.expensetracker.expensetracker.model.BankAccount;
import com.expensetracker.expensetracker.model.Transaction;
import com.expensetracker.expensetracker.model.User;
import com.expensetracker.expensetracker.repository.BankAccountRepository;
import com.expensetracker.expensetracker.repository.TransactionRepository;
import com.expensetracker.expensetracker.repository.UserRepository;
import com.expensetracker.expensetracker.security.JwtService;
import com.expensetracker.expensetracker.security.UserPrincipal;
import com.expensetracker.expensetracker.service.transfers.TransferService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Where a card's payments went, through the API and the real tables. "Today" is 2026-09-20. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(FixedClockTestConfig.class)
class CardCostApiTest {

    @Autowired MockMvc mvc;
    @Autowired JwtService jwtService;
    @Autowired UserRepository userRepository;
    @Autowired BankAccountRepository bankAccountRepository;
    @Autowired TransactionRepository transactionRepository;
    @Autowired TransferService transferService;

    User user;
    BankAccount current;
    BankAccount card;

    @BeforeEach
    void aCardThatNeverGoesDown() {
        user = newUser();
        current = account(user, "Current Account", "depository", "GBP", "900.00");
        card = account(user, "Old Card", "credit", "GBP", "2340.00");
        // Twenty months: £48 interest, £75 paid and £27 spent, so the balance ends where it began.
        for (int back = 0; back < 20; back++) {
            LocalDate month = LocalDate.of(2026, 9, 1).minusMonths(back);
            tx(card, "Shell", "27.00", month.withDayOfMonth(4));
            tx(card, "INTEREST CHARGED", "48.00", month.withDayOfMonth(12));
            tx(card, "PAYMENT RECEIVED THANK YOU", "-75.00", month.withDayOfMonth(18));
        }
    }

    @Test
    void saysMoreWentOnInterestThanOnTheDebt() throws Exception {
        ask("/api/cards/cost")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].accountId").value(card.getId()))
                .andExpect(jsonPath("$[0].verdict").value("PERSISTENT"))
                .andExpect(jsonPath("$[0].monthsSeen").value(18))
                .andExpect(jsonPath("$[0].paid").value(1350.00))
                .andExpect(jsonPath("$[0].interest").value(864.00))
                .andExpect(jsonPath("$[0].offTheDebt").value(486.00))
                .andExpect(jsonPath("$[0].lowestBalance").value(2340.00))
                .andExpect(jsonPath("$[0].months", hasSize(18)))
                .andExpect(jsonPath("$[0].rate.yours").value(false))
                .andExpect(jsonPath("$[0].terms.minimumPercent").value(1))
                .andExpect(jsonPath("$[0].plans[0].kind").value("MINIMUM"));
    }

    @Test
    void usesTheTermsTypedInFromAStatement() throws Exception {
        ask("/api/cards/" + card.getId() + "/cost?rate=24.9&percent=2.5&minimum=5&payment=120")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.rate.low").value(24.9))
                .andExpect(jsonPath("$.rate.high").value(24.9))
                .andExpect(jsonPath("$.rate.yours").value(true))
                .andExpect(jsonPath("$.terms.minimumPercent").value(2.5))
                .andExpect(jsonPath("$.plans[5].kind").value("YOURS"))
                .andExpect(jsonPath("$.plans[5].payment").value(120.00))
                .andExpect(jsonPath("$.plans[5].high.months").value(25));
    }

    @Test
    void refusesTermsThatCannotBeRight() throws Exception {
        for (String bad : new String[]{"rate=-1", "rate=900", "percent=101", "minimum=-5", "payment=0"}) {
            ask("/api/cards/" + card.getId() + "/cost?" + bad)
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.error", containsString("between")));
        }
        ask("/api/cards/" + card.getId() + "/cost?rate=lots").andExpect(status().isBadRequest());
    }

    @Test
    void anUnlabelledCreditTheSizeOfTheGapMeansNoVerdict() throws Exception {
        tx(card, "CREDIT", "-400.00", LocalDate.of(2026, 7, 7));

        ask("/api/cards/" + card.getId() + "/cost")
                .andExpect(jsonPath("$.verdict").value("CANNOT_TELL"))
                .andExpect(jsonPath("$.credits").value(400.00));
    }

    @Test
    void butNotOnceItIsMatchedToMoneyLeavingAnotherAccount() throws Exception {
        tx(card, "CREDIT", "-400.00", LocalDate.of(2026, 7, 7));
        Transaction left = tx(current, "Old Card", "400.00", LocalDate.of(2026, 7, 6));
        transferService.refresh(user);
        transferService.links(user).stream().filter(link -> link.getOutgoing().getId().equals(left.getId()))
                .forEach(link -> transferService.confirm(user, link.getId()));

        ask("/api/cards/" + card.getId() + "/cost")
                .andExpect(jsonPath("$.verdict").value("NOT_PERSISTENT"))
                .andExpect(jsonPath("$.paid").value(1750.00))
                .andExpect(jsonPath("$.credits").value(0.00));
    }

    @Test
    void leavesOutWhatTheBankTookBackAndWhatIsStillPending() throws Exception {
        Transaction takenBack = tx(card, "INTEREST CHARGED", "300.00", LocalDate.of(2026, 8, 20));
        takenBack.setWithdrawnAt(Instant.parse("2026-08-22T09:00:00Z"));
        transactionRepository.save(takenBack);
        Transaction pending = tx(card, "PAYMENT RECEIVED THANK YOU", "-1000.00", LocalDate.of(2026, 9, 19));
        pending.setPending(true);
        transactionRepository.save(pending);

        ask("/api/cards/" + card.getId() + "/cost")
                .andExpect(jsonPath("$.interest").value(864.00))
                .andExpect(jsonPath("$.paid").value(1350.00));
    }

    @Test
    void onlyAnswersForTheUsersOwnUkCards() throws Exception {
        BankAccount dollars = account(user, "US Card", "credit", "USD", "500.00");
        BankAccount strangers = account(newUser(), "Theirs", "credit", "GBP", "500.00");

        ask("/api/cards/cost").andExpect(jsonPath("$", hasSize(1)));
        for (BankAccount other : new BankAccount[]{dollars, strangers, current}) {
            ask("/api/cards/" + other.getId() + "/cost").andExpect(status().isNotFound());
        }
        mvc.perform(get("/api/cards/cost")).andExpect(status().isUnauthorized());
    }

    private ResultActions ask(String url) throws Exception {
        return mvc.perform(get(url).header("Authorization", "Bearer " + jwtService.generateToken(new UserPrincipal(user))));
    }

    private User newUser() {
        User created = new User();
        created.setEmail(UUID.randomUUID() + "@example.com");
        created.setFullName("Card Tester");
        created.setPasswordHash("x");
        return userRepository.save(created);
    }

    private BankAccount account(User owner, String name, String type, String currency, String balance) {
        BankAccount created = new BankAccount();
        created.setUser(owner);
        created.setPlaidAccessToken("t-" + UUID.randomUUID());
        created.setPlaidItemId("i-" + UUID.randomUUID());
        created.setPlaidAccountId("a-" + UUID.randomUUID());
        created.setName(name);
        created.setType(type);
        created.setCurrency(currency);
        created.setCurrentBalance(new BigDecimal(balance));
        return bankAccountRepository.save(created);
    }

    private Transaction tx(BankAccount account, String name, String amount, LocalDate on) {
        Transaction transaction = new Transaction();
        transaction.setBankAccount(account);
        transaction.setPlaidTransactionId("t-" + UUID.randomUUID());
        transaction.setName(name);
        transaction.setAmount(new BigDecimal(amount));
        transaction.setTransactionDate(on);
        return transactionRepository.save(transaction);
    }
}
