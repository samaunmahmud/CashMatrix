package com.expensetracker.expensetracker;

import com.expensetracker.expensetracker.model.*;
import com.expensetracker.expensetracker.repository.BankAccountRepository;
import com.expensetracker.expensetracker.repository.CalendarEventRepository;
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
import org.springframework.test.web.servlet.ResultActions;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** "Today" is Sunday 2026-09-20. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(FixedClockTestConfig.class)
class BalanceForecastTest {

    @Autowired MockMvc mvc;
    @Autowired JwtService jwtService;
    @Autowired UserRepository userRepository;
    @Autowired BankAccountRepository bankAccountRepository;
    @Autowired TransactionRepository transactionRepository;
    @Autowired CalendarEventRepository eventRepository;

    User user;
    BankAccount current;

    @BeforeEach
    void seed() {
        user = new User();
        user.setEmail(UUID.randomUUID() + "@example.com");
        user.setPasswordHash("x");
        user.setFullName("Balance Test");
        user = userRepository.save(user);
        current = account("depository", "checking", "1000.00");
    }

    @Test
    void safeToSpendIsTheBalanceLessTheBillsBeforePayday() throws Exception {
        monthlySalary();
        everydayOfTenADay();
        bill("Gas and electric", "60.00", "2026-09-24");
        bill("Rent", "500.00", "2026-10-01"); // after payday, so the next wages cover it

        balance().andExpect(status().isOk())
                .andExpect(jsonPath("$.payday.name").value("Northway Digital Salary"))
                .andExpect(jsonPath("$.payday.date").value("2026-09-28"))
                .andExpect(jsonPath("$.payday.amount").value(2000.00))
                .andExpect(jsonPath("$.billCount").value(1))
                .andExpect(jsonPath("$.safeToSpend").value(940.00))
                .andExpect(jsonPath("$.safePerDay").value(117.50))      // over 8 days
                .andExpect(jsonPath("$.everydayPerDay").value(10.00))
                .andExpect(jsonPath("$.days", hasSize(36)))
                .andExpect(jsonPath("$.days[0].balance").value(1000.00))
                .andExpect(jsonPath("$.days[4].balance").value(900.00))  // four days at 10, and the 60 bill
                .andExpect(jsonPath("$.days[7].balance").value(870.00))
                .andExpect(jsonPath("$.days[8].balance").value(2860.00)) // payday
                .andExpect(jsonPath("$.days[11].balance").value(2330.00)) // rent
                .andExpect(jsonPath("$.lowest.date").value("2026-09-27"))
                .andExpect(jsonPath("$.lowest.balance").value(870.00));
    }

    @Test
    void billsThatComeToMoreThanTheBalanceShowAsAShortfall() throws Exception {
        monthlySalary();
        bill("Car insurance", "1200.00", "2026-09-22");
        balance().andExpect(jsonPath("$.safeToSpend").value(-200.00))
                .andExpect(jsonPath("$.safePerDay").value(0.00))
                .andExpect(jsonPath("$.lowest.balance").value(-200.00));
    }

    @Test
    void savingsAndWhatIsChargedToACardDoNotCount() throws Exception {
        monthlySalary();
        account("depository", "savings", "5000.00");
        BankAccount card = account("credit", "credit card", "300.00");
        transaction(card, "NETFLIX.COM", "10.99", "2026-09-08");
        bill("Netflix", "10.99", "2026-09-25");
        balance().andExpect(jsonPath("$.balance").value(1000.00))
                .andExpect(jsonPath("$.billCount").value(0))
                .andExpect(jsonPath("$.safeToSpend").value(1000.00));
    }

    @Test
    void aWeeklyWageIsExpectedEveryWeek() throws Exception {
        for (String day : new String[]{"2026-08-28", "2026-09-04", "2026-09-11", "2026-09-18"}) {
            transaction(current, "Corner Cafe Wages", "-180.00", day);
        }
        balance().andExpect(jsonPath("$.payday.date").value("2026-09-25"))
                .andExpect(jsonPath("$.days[5].balance").value(1180.00))
                .andExpect(jsonPath("$.days[12].balance").value(1360.00));
    }

    @Test
    void theAmountPromisedIsTheSmallestRecentOneNotTheMonthWithOvertime() throws Exception {
        transaction(current, "Northway Digital Ltd Salary", "-2000.00", "2026-06-26");
        transaction(current, "Northway Digital Ltd Salary", "-2050.00", "2026-07-28");
        transaction(current, "Northway Digital Ltd Salary", "-2600.00", "2026-08-28");
        balance().andExpect(jsonPath("$.payday.amount").value(2000.00));
    }

    @Test
    void withoutAPaydayTheMoneyHasToLastTheWholeForecast() throws Exception {
        transaction(current, "A friend", "-300.00", "2026-09-01"); // once isn't regular
        balance().andExpect(jsonPath("$.payday").value(nullValue()))
                .andExpect(jsonPath("$.safeUntil").value("2026-10-25"))
                .andExpect(jsonPath("$.safeToSpend").value(1000.00));
    }

    @Test
    void incomeThatHasStoppedIsNotPromised() throws Exception {
        transaction(current, "Old Job Ltd Salary", "-1500.00", "2026-06-10");
        transaction(current, "Old Job Ltd Salary", "-1500.00", "2026-07-10");
        balance().andExpect(jsonPath("$.payday").value(nullValue()));
    }

    @Test
    void nothingToStartFromGivesNoForecast() throws Exception {
        current.setCurrentBalance(null);
        bankAccountRepository.save(current);
        balance().andExpect(status().isNoContent());
    }

    @Test
    void theDemoAccountHasAForecastWithAPayday() throws Exception {
        String token = com.jayway.jsonpath.JsonPath.read(
                mvc.perform(post("/api/auth/demo")).andReturn().getResponse().getContentAsString(), "$.token");
        mvc.perform(get("/api/insights/balance").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.payday.date").value("2026-09-28"))
                .andExpect(jsonPath("$.payday.amount").value(2650.00));
    }

    private ResultActions balance() throws Exception {
        return mvc.perform(get("/api/insights/balance")
                .header("Authorization", "Bearer " + jwtService.generateToken(new UserPrincipal(user))));
    }

    // Paid on the 28th; 28 June 2026 was a Sunday, so that one came on the Friday before.
    private void monthlySalary() {
        for (String day : new String[]{"2026-06-26", "2026-07-28", "2026-08-28"}) {
            transaction(current, "Northway Digital Ltd Salary", "-2000.00", day);
        }
    }

    // June to August is 92 days.
    private void everydayOfTenADay() {
        transaction(current, "Tesco", "1.00", "2026-06-01");
        transaction(current, "Tesco", "919.00", "2026-07-15");
    }

    private void bill(String title, String amount, String due) {
        CalendarEvent event = new CalendarEvent();
        event.setUser(user);
        event.setTitle(title);
        event.setType(EventType.PAYMENT);
        event.setAmount(new BigDecimal(amount));
        event.setStartDate(LocalDate.parse(due));
        event.setNextDueDate(LocalDate.parse(due));
        event.setRecurrence(Recurrence.NONE);
        eventRepository.save(event);
    }

    private void transaction(BankAccount account, String name, String amount, String date) {
        Transaction tx = new Transaction();
        tx.setBankAccount(account);
        tx.setPlaidTransactionId(UUID.randomUUID().toString());
        tx.setName(name);
        tx.setAmount(new BigDecimal(amount));
        tx.setTransactionDate(LocalDate.parse(date));
        transactionRepository.save(tx);
    }

    private BankAccount account(String type, String subtype, String balance) {
        BankAccount a = new BankAccount();
        a.setUser(user);
        a.setPlaidAccessToken("t-" + UUID.randomUUID());
        a.setPlaidItemId("i-" + UUID.randomUUID());
        a.setPlaidAccountId("a-" + UUID.randomUUID());
        a.setName(subtype);
        a.setType(type);
        a.setSubtype(subtype);
        a.setCurrentBalance(new BigDecimal(balance));
        a.setCurrency("GBP");
        return bankAccountRepository.save(a);
    }
}
