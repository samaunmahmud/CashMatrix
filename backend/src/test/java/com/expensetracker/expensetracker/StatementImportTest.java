package com.expensetracker.expensetracker;

import com.expensetracker.expensetracker.model.BankAccount;
import com.expensetracker.expensetracker.model.Transaction;
import com.expensetracker.expensetracker.model.User;
import com.expensetracker.expensetracker.repository.BankAccountRepository;
import com.expensetracker.expensetracker.repository.TransactionRepository;
import com.expensetracker.expensetracker.repository.UserRepository;
import com.expensetracker.expensetracker.security.JwtService;
import com.expensetracker.expensetracker.security.UserPrincipal;
import com.expensetracker.expensetracker.service.StatementImportService;
import com.expensetracker.expensetracker.service.StatementImportService.Result;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Importing an ISO 20022 camt.053 statement for a bank that is not connected through Plaid.
 * "Today" is Sunday 2026-09-20.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(FixedClockTestConfig.class)
class StatementImportTest {

    @Autowired StatementImportService statements;
    @Autowired BankAccountRepository accounts;
    @Autowired TransactionRepository transactions;
    @Autowired UserRepository users;
    @Autowired JwtService jwt;
    @Autowired MockMvc mvc;

    User user;

    @BeforeEach
    void seed() {
        user = newUser();
    }

    private Result importSample() {
        try (InputStream file = getClass().getResourceAsStream("/camt053-sample.xml")) {
            return statements.importCamt053(user, file).get(0);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private Result importXml(String xml) {
        return statements.importCamt053(user, new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)))
                .get(0);
    }

    private List<Transaction> saved() {
        return transactions.findByBankAccountInOrderByTransactionDateDesc(accounts.findByUser(user));
    }

    @Test
    void aStatementBecomesAnAccountOfItsOwnWithItsTransactionsInIt() {
        Result result = importSample();

        assertThat(result.imported()).isEqualTo(5);
        assertThat(result.alreadyHad()).isZero();
        assertThat(result.pending()).as("the entry the bank had not booked").isEqualTo(1);
        assertThat(result.balanced()).isTrue();
        assertThat(result.iban()).isEqualTo("GB29NWBK60161331926819");
        assertThat(result.from()).isEqualTo(LocalDate.parse("2026-11-01"));
        assertThat(result.to()).isEqualTo(LocalDate.parse("2026-11-30"));

        BankAccount account = accounts.findByUser(user).get(0);
        assertThat(account.getSource()).isEqualTo("STATEMENT");
        assertThat(account.getName()).isEqualTo("Everyday Current Account");
        assertThat(account.getCurrency()).isEqualTo("GBP");
        assertThat(account.getPlaidAccessToken()).as("nothing to ask Plaid for").isNull();
        assertThat(account.getCurrentBalance()).isEqualByComparingTo("2412.82");
    }

    @Test
    void moneyOutIsStoredPositiveBecauseThatIsWhatTheRestOfTheAppMeansBySpending() {
        importSample();

        List<Transaction> all = saved();
        assertThat(all).extracting(Transaction::getName).contains("NETFLIX.COM", "BRUNEL UNIVERSITY LONDON");
        Transaction netflix = all.stream().filter(t -> t.getName().equals("NETFLIX.COM")).findFirst().orElseThrow();
        Transaction salary = all.stream().filter(t -> t.getName().contains("BRUNEL")).findFirst().orElseThrow();

        assertThat(netflix.getAmount()).as("a debit on the statement is spending here").isEqualByComparingTo("12.99");
        assertThat(salary.getAmount()).as("a credit is money in").isEqualByComparingTo("-2100.00");
        assertThat(netflix.getExternalRef()).isEqualTo("NWB-20261103-0001");
        assertThat(netflix.getSource()).isEqualTo("STATEMENT");
        assertThat(netflix.getPending()).isFalse();
    }

    @Test
    void importingTheSameFileAgainAddsNothing() {
        importSample();

        Result again = importSample();

        assertThat(again.imported()).isZero();
        assertThat(again.alreadyHad()).isEqualTo(5);
        assertThat(again.note()).isEqualTo("Every entry in this file was already here.");
        assertThat(saved()).hasSize(5);
        assertThat(accounts.findByUser(user)).as("the same account, not a second one").hasSize(1);
    }

    @Test
    void aSecondMonthForTheSameAccountOverlapsWithoutDoublingAnything() {
        importSample();

        // December's file, which repeats November's last two entries as banks' files do.
        Result december = importXml("""
                <?xml version="1.0" encoding="UTF-8"?>
                <Document xmlns="urn:iso:std:iso:20022:tech:xsd:camt.053.001.08">
                  <BkToCstmrStmt><GrpHdr><MsgId>DEC</MsgId></GrpHdr>
                  <Stmt><Id>GB-CURRENT-2026-12</Id>
                    <Acct><Id><IBAN>GB29NWBK60161331926819</IBAN></Id><Ccy>GBP</Ccy>
                      <Nm>Everyday Current Account</Nm></Acct>
                    <Ntry><AcctSvcrRef>NWB-20261126-0004</AcctSvcrRef><Amt Ccy="GBP">850.00</Amt>
                      <CdtDbtInd>DBIT</CdtDbtInd><BookgDt><Dt>2026-11-26</Dt></BookgDt>
                      <AddtlNtryInf>STANDING ORDER TO LANDLORD</AddtlNtryInf></Ntry>
                    <Ntry><AcctSvcrRef>NWB-20261128-0005</AcctSvcrRef><Amt Ccy="GBP">9.99</Amt>
                      <CdtDbtInd>DBIT</CdtDbtInd><BookgDt><Dt>2026-11-28</Dt></BookgDt>
                      <NtryDtls><TxDtls><RltdPties><Cdtr><Nm>SPOTIFY UK</Nm></Cdtr></RltdPties></TxDtls></NtryDtls></Ntry>
                    <Ntry><AcctSvcrRef>NWB-20261203-0007</AcctSvcrRef><Amt Ccy="GBP">12.99</Amt>
                      <CdtDbtInd>DBIT</CdtDbtInd><BookgDt><Dt>2026-12-03</Dt></BookgDt>
                      <NtryDtls><TxDtls><RltdPties><Cdtr><Nm>NETFLIX.COM</Nm></Cdtr></RltdPties></TxDtls></NtryDtls></Ntry>
                  </Stmt></BkToCstmrStmt>
                </Document>""");

        assertThat(december.imported()).as("only December's own entry").isEqualTo(1);
        assertThat(december.alreadyHad()).isEqualTo(2);
        assertThat(accounts.findByUser(user)).hasSize(1);
        assertThat(saved()).hasSize(6);
    }

    @Test
    void anEntryWithNoReferenceIsMatchedOnItsAmountDayAndDescription() {
        String noReferences = """
                <?xml version="1.0" encoding="UTF-8"?>
                <Document xmlns="urn:iso:std:iso:20022:tech:xsd:camt.053.001.08">
                  <BkToCstmrStmt><GrpHdr><MsgId>NOREF</MsgId></GrpHdr>
                  <Stmt><Id>NOREF</Id>
                    <Acct><Id><IBAN>GB44BARC20038012345678</IBAN></Id><Ccy>GBP</Ccy></Acct>
                    <Ntry><Amt Ccy="GBP">3.40</Amt><CdtDbtInd>DBIT</CdtDbtInd>
                      <BookgDt><Dt>2026-11-04</Dt></BookgDt><AddtlNtryInf>GREGGS 241</AddtlNtryInf></Ntry>
                  </Stmt></BkToCstmrStmt>
                </Document>""";

        assertThat(importXml(noReferences).imported()).isEqualTo(1);
        assertThat(importXml(noReferences).alreadyHad()).as("the same entry in the next file").isEqualTo(1);
        assertThat(saved()).hasSize(1);
    }

    @Test
    void aFileWhoseOwnBalancesDoNotAddUpIsImportedAndSaidSo() {
        Result result = importXml("""
                <?xml version="1.0" encoding="UTF-8"?>
                <Document xmlns="urn:iso:std:iso:20022:tech:xsd:camt.053.001.08">
                  <BkToCstmrStmt><GrpHdr><MsgId>ODD</MsgId></GrpHdr>
                  <Stmt><Id>ODD</Id>
                    <Acct><Id><IBAN>GB55HBUK40123412345678</IBAN></Id><Ccy>GBP</Ccy></Acct>
                    <Bal><Tp><CdOrPrtry><Cd>OPBD</Cd></CdOrPrtry></Tp><Amt Ccy="GBP">500.00</Amt>
                      <CdtDbtInd>CRDT</CdtDbtInd></Bal>
                    <Bal><Tp><CdOrPrtry><Cd>CLBD</Cd></CdOrPrtry></Tp><Amt Ccy="GBP">400.00</Amt>
                      <CdtDbtInd>CRDT</CdtDbtInd></Bal>
                    <Ntry><AcctSvcrRef>ODD-1</AcctSvcrRef><Amt Ccy="GBP">10.00</Amt><CdtDbtInd>DBIT</CdtDbtInd>
                      <BookgDt><Dt>2026-11-04</Dt></BookgDt></Ntry>
                  </Stmt></BkToCstmrStmt>
                </Document>""");

        assertThat(result.imported()).as("the entries are still worth having").isEqualTo(1);
        assertThat(result.balanced()).isFalse();
        assertThat(result.note()).contains("does not add up").contains("500.00").contains("400.00");
    }

    @Test
    void uploadingAStatementThroughTheApiAnswersWithWhatItDid() throws Exception {
        byte[] file = getClass().getResourceAsStream("/camt053-sample.xml").readAllBytes();

        mvc.perform(multipart("/api/statements/camt053")
                        .file(new MockMultipartFile("file", "november.xml", "application/xml", file))
                        .header("Authorization", "Bearer " + token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].imported").value(5))
                .andExpect(jsonPath("$[0].pending").value(1))
                .andExpect(jsonPath("$[0].balanced").value(true))
                .andExpect(jsonPath("$[0].iban").value("GB29NWBK60161331926819"));
    }

    @Test
    void aFileThatIsNotAStatementIsRefusedWithAReasonRatherThanAStackTrace() throws Exception {
        mvc.perform(multipart("/api/statements/camt053")
                        .file(new MockMultipartFile("file", "holiday.jpg", "image/jpeg", new byte[]{1, 2, 3}))
                        .header("Authorization", "Bearer " + token()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value(org.hamcrest.Matchers.containsString("could not be read as XML")));

        assertThat(accounts.findByUser(user)).as("nothing half-made is left behind").isEmpty();
    }

    @Test
    void astatementCannotBeUploadedWithoutSigningIn() throws Exception {
        mvc.perform(multipart("/api/statements/camt053")
                        .file(new MockMultipartFile("file", "november.xml", "application/xml", new byte[]{1})))
                .andExpect(status().isUnauthorized());
    }

    private String token() {
        return jwt.generateToken(new UserPrincipal(user));
    }

    private User newUser() {
        User u = new User();
        u.setEmail(UUID.randomUUID() + "@example.com");
        u.setPasswordHash("x");
        u.setFullName("Statement Test");
        return users.save(u);
    }
}
