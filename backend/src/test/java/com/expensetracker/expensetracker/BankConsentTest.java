package com.expensetracker.expensetracker;

import com.expensetracker.expensetracker.model.BalanceCheck;
import com.expensetracker.expensetracker.model.BankAccount;
import com.expensetracker.expensetracker.model.BankConnection;
import com.expensetracker.expensetracker.model.BankConsent;
import com.expensetracker.expensetracker.model.BankConsentEvent;
import com.expensetracker.expensetracker.model.ClearedCharge;
import com.expensetracker.expensetracker.model.Housemate;
import com.expensetracker.expensetracker.model.Refund;
import com.expensetracker.expensetracker.model.Transaction;
import com.expensetracker.expensetracker.model.TransactionAmendment;
import com.expensetracker.expensetracker.model.TransactionShare;
import com.expensetracker.expensetracker.model.User;
import com.expensetracker.expensetracker.repository.BalanceCheckRepository;
import com.expensetracker.expensetracker.repository.BankAccountRepository;
import com.expensetracker.expensetracker.repository.BankConnectionRepository;
import com.expensetracker.expensetracker.repository.BankConsentRepository;
import com.expensetracker.expensetracker.repository.ClearedChargeRepository;
import com.expensetracker.expensetracker.repository.HousemateRepository;
import com.expensetracker.expensetracker.repository.RefundRepository;
import com.expensetracker.expensetracker.repository.TransactionAmendmentRepository;
import com.expensetracker.expensetracker.repository.TransactionRepository;
import com.expensetracker.expensetracker.repository.TransactionShareRepository;
import com.expensetracker.expensetracker.repository.UserRepository;
import com.expensetracker.expensetracker.scheduler.ConsentScheduler;
import com.expensetracker.expensetracker.security.JwtService;
import com.expensetracker.expensetracker.security.UserPrincipal;
import com.expensetracker.expensetracker.service.BankConsentService;
import com.expensetracker.expensetracker.service.BankReconciliation;
import com.expensetracker.expensetracker.service.ConsentBackfill;
import com.expensetracker.expensetracker.service.PlaidService;
import com.expensetracker.expensetracker.service.TransactionService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The consent rule, end to end: a bank may be read while the user has agreed within the last
 * 90 days, and not otherwise.
 */
@SpringBootTest
@AutoConfigureMockMvc
class BankConsentTest {

    @Autowired MockMvc mvc;
    @Autowired UserRepository userRepository;
    @Autowired BankAccountRepository bankAccountRepository;
    @Autowired TransactionRepository transactionRepository;
    @Autowired BankConsentRepository consentRepository;
    @Autowired BankConsentService consents;
    @Autowired TransactionService transactionService;
    @Autowired ConsentScheduler scheduler;
    @Autowired ConsentBackfill backfill;
    @Autowired JwtService jwtService;
    @Autowired TransactionShareRepository shareRepository;
    @Autowired TransactionAmendmentRepository amendmentRepository;
    @Autowired ClearedChargeRepository clearedChargeRepository;
    @Autowired RefundRepository refundRepository;
    @Autowired BalanceCheckRepository balanceCheckRepository;
    @Autowired BankConnectionRepository connectionRepository;
    @Autowired HousemateRepository housemateRepository;
    @MockitoBean PlaidService plaidService;

    User user;
    BankAccount account;
    String itemId;

    @BeforeEach
    void connectABank() {
        user = newUser();
        itemId = "item-" + UUID.randomUUID();
        account = saveAccount(user, itemId);
        consents.grant(user, itemId, "Monzo", 1);
    }

    // ------------------------------------------------------------------ the rule

    @Test
    void aFreshConsentLastsNinetyDaysAndAllowsSyncing() {
        BankConsent consent = consentRepository.findByUserAndPlaidItemId(user, itemId).orElseThrow();

        assertThat(consent.getStatus()).isEqualTo(BankConsent.Status.ACTIVE);
        assertThat(consent.getExpiresAt()).isEqualTo(consent.getConfirmedAt().plus(BankConsent.CONSENT_WINDOW));
        assertThat(java.time.Duration.between(consent.getConfirmedAt(), consent.getExpiresAt()).toDays())
                .isEqualTo(90);
        assertThat(consents.allowedItemIds(user)).containsExactly(itemId);
    }

    @Test
    void anExpiredConsentStopsTheBankBeingRead() {
        expire(itemId);

        int saved = transactionService.syncTransactions(user);

        assertThat(saved).isZero();
        // Not "asked Plaid and ignored the answer" — never asked at all.
        verify(plaidService, never()).getTransactions(anyString(), anyString(), anyString(), anyInt());
        verify(plaidService, never()).getAccounts(anyString());
    }

    @Test
    void expiryIsJudgedByTheClockNotByTheStatusColumn() {
        // The nightly job may not have run yet. The moment the 90 days are up, reading stops.
        BankConsent consent = consentRepository.findByUserAndPlaidItemId(user, itemId).orElseThrow();
        consent.setExpiresAt(Instant.now().minusSeconds(1));
        consentRepository.save(consent);

        assertThat(consent.getStatus()).isEqualTo(BankConsent.Status.ACTIVE);  // not yet written down
        assertThat(consents.allowedItemIds(user)).isEmpty();
        assertThat(transactionService.syncTransactions(user)).isZero();
    }

    @Test
    void oneExpiredBankDoesNotStopTheOthersBeingRead() {
        String liveItem = "item-" + UUID.randomUUID();
        BankAccount live = saveAccount(user, liveItem);
        consents.grant(user, liveItem, "Starling", 1);
        expire(itemId);

        String liveToken = live.getPlaidAccessToken();
        when(plaidService.getTransactions(eq(liveToken), anyString(), anyString(), eq(0))).thenReturn(Map.of(
                "total_transactions", 1, "transactions", List.of(tx("ok-" + liveToken, live, 9.99))));
        when(plaidService.getAccounts(liveToken)).thenReturn(Map.of("accounts", List.of()));

        assertThat(transactionService.syncTransactions(user)).isEqualTo(1);
        verify(plaidService, never()).getTransactions(eq(account.getPlaidAccessToken()), anyString(), anyString(), anyInt());
    }

    @Test
    void reconfirmingRestartsTheNinetyDaysAndLetsSyncingResume() {
        expire(itemId);
        assertThat(consents.allowedItemIds(user)).isEmpty();

        BankConsent consent = consentRepository.findByUserAndPlaidItemId(user, itemId).orElseThrow();
        consents.reconfirm(user, consent.getId());

        BankConsent after = consentRepository.findById(consent.getId()).orElseThrow();
        assertThat(after.getStatus()).isEqualTo(BankConsent.Status.ACTIVE);
        assertThat(consents.daysLeft(after)).isEqualTo(89);   // 90 days minus the part-day elapsed
        assertThat(consents.allowedItemIds(user)).containsExactly(itemId);
    }

    @Test
    void reconfirmingDoesNotRewriteWhenTheUserFirstAgreed() {
        BankConsent consent = consentRepository.findByUserAndPlaidItemId(user, itemId).orElseThrow();
        Instant originallyGranted = consent.getGrantedAt();

        consents.reconfirm(user, consent.getId());

        assertThat(consentRepository.findById(consent.getId()).orElseThrow().getGrantedAt())
                .isEqualTo(originallyGranted);
    }

    @Test
    void theNightlyJobMarksLapsedConsentsAndRecordsWhy() {
        expire(itemId);

        assertThat(consents.expireLapsed()).isGreaterThanOrEqualTo(1);

        BankConsent consent = consentRepository.findByUserAndPlaidItemId(user, itemId).orElseThrow();
        assertThat(consent.getStatus()).isEqualTo(BankConsent.Status.EXPIRED);
        assertThat(types(consent)).containsExactly(BankConsentEvent.Type.GRANTED, BankConsentEvent.Type.EXPIRED);
        // Running again must not expire this one twice.
        consents.expireLapsed();
        assertThat(types(consent)).containsExactly(BankConsentEvent.Type.GRANTED, BankConsentEvent.Type.EXPIRED);
    }

    // ------------------------------------------------------------------ withdrawal

    @Test
    void withdrawingDeletesTheAccountsAndTransactionsItCovered() {
        transactionRepository.save(spend(account, "7.40"));
        transactionRepository.save(spend(account, "3.10"));
        BankConsent consent = consentRepository.findByUserAndPlaidItemId(user, itemId).orElseThrow();

        consents.withdraw(user, consent.getId());

        assertThat(bankAccountRepository.findByUserAndPlaidItemId(user, itemId)).isEmpty();
        assertThat(bankAccountRepository.findById(account.getId())).isEmpty();
        assertThat(transactionRepository.findByBankAccountInOrderByTransactionDateDesc(List.of(account))).isEmpty();
        assertThat(consents.allowedItemIds(user)).isEmpty();
    }

    /** The database refuses to delete a transaction something points at, so each of these could block a withdrawal. */
    @Test
    void withdrawingWorksWhenOtherRecordsPointAtTheBanksTransactions() {
        Transaction coffee = transactionRepository.save(spend(account, "7.40"));
        Transaction returned = transactionRepository.save(spend(account, "30.00"));
        Transaction moneyBack = transactionRepository.save(spend(account, "-55.00"));
        BankAccount otherBank = saveAccount(user, "other-" + UUID.randomUUID());
        Transaction boughtElsewhere = transactionRepository.save(spend(otherBank, "55.00"));

        Housemate sam = new Housemate();
        sam.setUser(user);
        sam.setName("Sam");
        TransactionShare share = new TransactionShare();
        share.setTransaction(coffee);
        share.setHousemate(housemateRepository.save(sam));
        share.setAmount(new BigDecimal("3.70"));
        shareRepository.save(share);
        amendmentRepository.save(new TransactionAmendment(coffee, TransactionAmendment.Field.NAME, "COFFEE 01", "Coffee",
                null, Instant.now()));
        ClearedCharge cleared = new ClearedCharge();
        cleared.setTransaction(coffee);
        clearedChargeRepository.save(cleared);
        refundRepository.save(refund(returned, null, "30.00"));
        Refund fromElsewhere = refundRepository.save(refund(boughtElsewhere, moneyBack, "55.00"));
        balanceCheckRepository.save(balanceCheck(account));
        BankConnection connection = new BankConnection();
        connection.setUser(user);
        connection.setPlaidItemId(itemId);
        connectionRepository.save(connection);

        consents.withdraw(user, consentRepository.findByUserAndPlaidItemId(user, itemId).orElseThrow().getId());

        assertThat(bankAccountRepository.findByUser(user)).extracting(BankAccount::getId).containsExactly(otherBank.getId());
        assertThat(connectionRepository.findByPlaidItemId(itemId)).as("nothing left asking to reconnect it").isEmpty();
        // The purchase on the other bank is still theirs, and is waiting for its money again.
        assertThat(refundRepository.findByUserWithPayments(user)).singleElement().satisfies(refund -> {
            assertThat(refund.getId()).isEqualTo(fromElsewhere.getId());
            assertThat(refund.getReceived()).isNull();
        });
    }

    @Test
    void withdrawingKeepsTheConsentRecordAsProofAccessStopped() {
        BankConsent consent = consentRepository.findByUserAndPlaidItemId(user, itemId).orElseThrow();

        consents.withdraw(user, consent.getId());

        BankConsent after = consentRepository.findById(consent.getId()).orElseThrow();
        assertThat(after.getStatus()).isEqualTo(BankConsent.Status.WITHDRAWN);
        assertThat(after.getWithdrawnAt()).isNotNull();
        assertThat(types(after)).containsExactly(BankConsentEvent.Type.GRANTED, BankConsentEvent.Type.WITHDRAWN);
    }

    @Test
    void aWithdrawnConsentCannotBeQuietlyResumed() {
        BankConsent consent = consentRepository.findByUserAndPlaidItemId(user, itemId).orElseThrow();
        consents.withdraw(user, consent.getId());

        // The data is gone; the user has to connect the bank again rather than reconfirm.
        assertThatThrownBy(() -> consents.reconfirm(user, consent.getId()))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void reconnectingAWithdrawnBankStartsItAgainWithoutASecondConsentRow() {
        BankConsent consent = consentRepository.findByUserAndPlaidItemId(user, itemId).orElseThrow();
        consents.withdraw(user, consent.getId());

        consents.grant(user, itemId, "Monzo", 2);

        assertThat(consentRepository.findByUserOrderByGrantedAtAsc(user)).hasSize(1);
        BankConsent after = consentRepository.findByUserAndPlaidItemId(user, itemId).orElseThrow();
        assertThat(after.getStatus()).isEqualTo(BankConsent.Status.ACTIVE);
        assertThat(types(after)).containsExactly(BankConsentEvent.Type.GRANTED,
                BankConsentEvent.Type.WITHDRAWN, BankConsentEvent.Type.GRANTED);
    }

    // ------------------------------------------------------------------ other people's consents

    @Test
    void oneUserCannotTouchAnothersConsent() {
        User stranger = newUser();
        BankConsent mine = consentRepository.findByUserAndPlaidItemId(user, itemId).orElseThrow();

        assertThatThrownBy(() -> consents.reconfirm(stranger, mine.getId()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> consents.withdraw(stranger, mine.getId()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(consentRepository.findById(mine.getId()).orElseThrow().getStatus())
                .isEqualTo(BankConsent.Status.ACTIVE);
    }

    // ------------------------------------------------------------------ the API

    @Test
    void theApiShowsWhatWasAgreedToAndWhenItRunsOut() throws Exception {
        mvc.perform(get("/api/bank-consents").header("Authorization", "Bearer " + tokenFor(user)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].institutionName").value("Monzo"))
                .andExpect(jsonPath("$[0].status").value("ACTIVE"))
                .andExpect(jsonPath("$[0].accountCount").value(1))
                .andExpect(jsonPath("$[0].daysLeft").value(89))
                .andExpect(jsonPath("$[0].expiringSoon").value(false))
                .andExpect(jsonPath("$[0].dataRead.length()").value(3));
    }

    @Test
    void theApiNeverLeaksThePlaidTokenOrItemId() throws Exception {
        mvc.perform(get("/api/bank-consents").header("Authorization", "Bearer " + tokenFor(user)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].plaidItemId").doesNotExist())
                .andExpect(jsonPath("$[0].plaidAccessToken").doesNotExist());
    }

    @Test
    void aUserOnlySeesTheirOwnConsents() throws Exception {
        User stranger = newUser();
        mvc.perform(get("/api/bank-consents").header("Authorization", "Bearer " + tokenFor(stranger)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isEmpty());
    }

    @Test
    void someoneElsesConsentLooksExactlyLikeOneThatDoesNotExist() throws Exception {
        User stranger = newUser();
        Long mine = consentRepository.findByUserAndPlaidItemId(user, itemId).orElseThrow().getId();

        mvc.perform(post("/api/bank-consents/" + mine + "/reconfirm")
                        .header("Authorization", "Bearer " + tokenFor(stranger)))
                .andExpect(status().isNotFound());
        mvc.perform(delete("/api/bank-consents/" + mine)
                        .header("Authorization", "Bearer " + tokenFor(stranger)))
                .andExpect(status().isNotFound());
        mvc.perform(post("/api/bank-consents/999999/reconfirm")
                        .header("Authorization", "Bearer " + tokenFor(user)))
                .andExpect(status().isNotFound());
    }

    @Test
    void theApiNeedsSigningIn() throws Exception {
        mvc.perform(get("/api/bank-consents")).andExpect(status().isUnauthorized());
    }

    @Test
    void theHistoryEndpointTellsTheStoryOfTheConnection() throws Exception {
        Long id = consentRepository.findByUserAndPlaidItemId(user, itemId).orElseThrow().getId();
        consents.reconfirm(user, id);

        mvc.perform(get("/api/bank-consents/" + id + "/history")
                        .header("Authorization", "Bearer " + tokenFor(user)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].type").value("GRANTED"))
                .andExpect(jsonPath("$[1].type").value("RECONFIRMED"));
    }

    // ------------------------------------------------------------------ warnings

    @Test
    void theUserIsWarnedAtFourteenSevenAndOneDaysAndNotInBetween() {
        assertThat(ConsentScheduler.shouldWarnAt(14)).isTrue();
        assertThat(ConsentScheduler.shouldWarnAt(7)).isTrue();
        assertThat(ConsentScheduler.shouldWarnAt(1)).isTrue();
        assertThat(ConsentScheduler.shouldWarnAt(13)).isFalse();
        assertThat(ConsentScheduler.shouldWarnAt(30)).isFalse();
        assertThat(ConsentScheduler.shouldWarnAt(0)).isFalse();
    }

    @Test
    void aConsentAboutToRunOutRaisesOneWarningNoMatterHowOftenTheJobRuns() {
        expiresIn(itemId, 7);

        assertThat(scheduler.warnAboutExpiring()).isGreaterThanOrEqualTo(1);
        assertThat(scheduler.warnAboutExpiring()).as("the job is idempotent within a day").isZero();
    }

    @Test
    void aConsentWithPlentyOfTimeLeftRaisesNoWarning() {
        // Scoped to this test's own user: the suite shares a database, and other tests
        // deliberately leave consents close to expiry.
        assertThat(consents.expiringSoon().stream().map(c -> c.getUser().getId()))
                .doesNotContain(user.getId());
    }

    // ------------------------------------------------------------------ existing connections

    @Test
    void aBankLinkedBeforeConsentsExistedIsGivenOneRatherThanCutOff() {
        String legacyItem = "legacy-" + UUID.randomUUID();
        BankAccount legacy = saveAccount(user, legacyItem);
        assertThat(consents.allowedItemIds(user)).doesNotContain(legacyItem);

        // At least this one: the suite shares a database, so other tests' accounts may be
        // swept up in the same pass. What matters is that this connection was rescued.
        assertThat(backfill.backfill()).isGreaterThanOrEqualTo(1);

        BankConsent consent = consentRepository.findByUserAndPlaidItemId(user, legacyItem).orElseThrow();
        assertThat(consent.getStatus()).isEqualTo(BankConsent.Status.ACTIVE);
        // Honest about when they actually connected it, but with a fresh 90 days to reconfirm.
        Instant linkedAt = bankAccountRepository.findById(legacy.getId()).orElseThrow().getCreatedAt();
        assertThat(consent.getGrantedAt()).isEqualTo(linkedAt);
        assertThat(consents.daysLeft(consent)).isEqualTo(89);
        assertThat(consents.allowedItemIds(user)).contains(legacyItem);

        assertThat(backfill.backfill()).as("running it again changes nothing").isZero();
    }

    // ------------------------------------------------------------------ helpers

    private void expire(String item) {
        expiresIn(item, -1);
    }

    private void expiresIn(String item, long days) {
        BankConsent consent = consentRepository.findByUserAndPlaidItemId(user, item).orElseThrow();
        consent.setExpiresAt(Instant.now().plus(java.time.Duration.ofDays(days)).plusSeconds(60));
        consentRepository.save(consent);
    }

    private List<BankConsentEvent.Type> types(BankConsent consent) {
        return consents.historyOf(consent.getUser(), consent.getId()).stream()
                .map(BankConsentEvent::getType).toList();
    }

    private User newUser() {
        User u = new User();
        u.setEmail(UUID.randomUUID() + "@example.com");
        u.setPasswordHash("x");
        u.setFullName("Consent Test");
        return userRepository.save(u);
    }

    private BankAccount saveAccount(User owner, String item) {
        BankAccount a = new BankAccount();
        a.setUser(owner);
        a.setPlaidAccessToken("access-" + UUID.randomUUID());
        a.setPlaidItemId(item);
        a.setPlaidAccountId("acc-" + UUID.randomUUID());
        a.setName("Current Account");
        a.setCurrency("GBP");
        return bankAccountRepository.save(a);
    }

    private Transaction spend(BankAccount on, String amount) {
        Transaction t = new Transaction();
        t.setBankAccount(on);
        t.setPlaidTransactionId("tx-" + UUID.randomUUID());
        t.setAmount(new BigDecimal(amount));
        t.setTransactionDate(LocalDate.now());
        t.setName("Coffee");
        return t;
    }

    private Refund refund(Transaction purchase, Transaction received, String amount) {
        Refund r = new Refund();
        r.setUser(user);
        r.setPurchase(purchase);
        r.setReceived(received);
        r.setAmount(new BigDecimal(amount));
        r.setAskedOn(LocalDate.now());
        return r;
    }

    private BalanceCheck balanceCheck(BankAccount on) {
        BalanceCheck c = new BalanceCheck();
        c.setBankAccount(on);
        c.setVerdict(BankReconciliation.Verdict.FIRST_CHECK);
        c.setReportedBalance(new BigDecimal("100.00"));
        c.setExpectedBalance(new BigDecimal("100.00"));
        c.setDifference(BigDecimal.ZERO);
        c.setExplanation("First check");
        c.setCheckedAt(Instant.now());
        return c;
    }

    private Map<String, Object> tx(String id, BankAccount on, double amount) {
        return Map.of("transaction_id", id, "account_id", on.getPlaidAccountId(),
                "name", "Shop", "amount", amount, "date", LocalDate.now().toString());
    }

    private String tokenFor(User u) {
        return jwtService.generateToken(new UserPrincipal(u));
    }
}
