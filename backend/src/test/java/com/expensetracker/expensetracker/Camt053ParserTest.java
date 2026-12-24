package com.expensetracker.expensetracker;

import com.expensetracker.expensetracker.service.Camt053Parser;
import com.expensetracker.expensetracker.service.Camt053Parser.Entry;
import com.expensetracker.expensetracker.service.Camt053Parser.NotAStatementException;
import com.expensetracker.expensetracker.service.Camt053Parser.Statement;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Reading an ISO 20022 camt.053 statement. The sample file is a month of a UK current account with
 * the things real files do: a pending entry, a reference of NOTPROVIDED, a counterparty nested one
 * level deeper than usual, a value date later than the booking date, and a timestamp where another
 * entry has a plain date.
 */
class Camt053ParserTest {

    private static Statement sample() {
        try (InputStream file = Camt053ParserTest.class.getResourceAsStream("/camt053-sample.xml")) {
            return Camt053Parser.parse(file).getFirst();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static List<Statement> parse(String xml) {
        return Camt053Parser.parse(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)));
    }

    private static String wrap(String entries, String balances) {
        return """
                <?xml version="1.0" encoding="UTF-8"?>
                <Document xmlns="urn:iso:std:iso:20022:tech:xsd:camt.053.001.08">
                  <BkToCstmrStmt>
                    <GrpHdr><MsgId>X</MsgId></GrpHdr>
                    <Stmt>
                      <Id>X</Id>
                      <Acct><Id><IBAN>GB29NWBK60161331926819</IBAN></Id><Ccy>GBP</Ccy></Acct>
                      %s
                      %s
                    </Stmt>
                  </BkToCstmrStmt>
                </Document>""".formatted(balances, entries);
    }

    private static String entry(String amount, String direction, String date) {
        return """
                <Ntry>
                  <Amt Ccy="GBP">%s</Amt>
                  <CdtDbtInd>%s</CdtDbtInd>
                  <BookgDt><Dt>%s</Dt></BookgDt>
                </Ntry>""".formatted(amount, direction, date);
    }

    @Test
    void readsTheAccountThePeriodAndTheBalances() {
        Statement statement = sample();

        assertThat(statement.identification()).isEqualTo("GB-CURRENT-2026-11");
        assertThat(statement.iban()).isEqualTo("GB29NWBK60161331926819");
        assertThat(statement.currency()).isEqualTo("GBP");
        assertThat(statement.accountName()).isEqualTo("Everyday Current Account");
        assertThat(statement.from()).isEqualTo(LocalDate.parse("2026-11-01"));
        assertThat(statement.to()).isEqualTo(LocalDate.parse("2026-11-30"));
        assertThat(statement.openingBalance()).isEqualByComparingTo("1250.00");
        assertThat(statement.closingBalance()).isEqualByComparingTo("2412.82");
    }

    @Test
    void moneyOutIsNegativeAndMoneyInIsPositive() {
        List<Entry> entries = sample().entries();

        assertThat(entries).hasSize(5);
        assertThat(entries.get(0).amount()).isEqualByComparingTo("-12.99");
        assertThat(entries.get(2).amount()).as("the salary").isEqualByComparingTo("2100.00");
        assertThat(entries).allSatisfy(entry -> assertThat(entry.currency()).isEqualTo("GBP"));
    }

    @Test
    void theStatementAddsUpFromItsOwnOpeningBalanceToItsOwnClosingOne() {
        Statement statement = sample();

        assertThat(statement.movement()).isEqualByComparingTo("1162.82");
        assertThat(statement.balances()).isTrue();
    }

    @Test
    void anEntryTheBankHasNotBookedYetIsNotMoneyThatHasMoved() {
        Statement statement = sample();

        assertThat(statement.pendingEntries()).isEqualTo(1);
        assertThat(statement.entries()).noneSatisfy(entry ->
                assertThat(entry.description()).contains("PENDING"));
    }

    @Test
    void namesTheOtherPartyWhereTheFileDoesAndFallsBackWhereItDoesNot() {
        List<Entry> entries = sample().entries();

        assertThat(entries.get(0).description()).as("creditor of a payment out").isEqualTo("NETFLIX.COM");
        assertThat(entries.get(1).description()).as("no party, so the remittance text")
                .isEqualTo("TESCO STORES 3411 LONDON");
        assertThat(entries.get(2).description()).as("debtor of a payment in")
                .isEqualTo("BRUNEL UNIVERSITY LONDON");
        assertThat(entries.get(3).description()).as("no details at all, so what the bank wrote")
                .isEqualTo("STANDING ORDER TO LANDLORD");
        assertThat(entries.get(4).description()).as("a party nested under Pty").isEqualTo("SPOTIFY UK");
    }

    @Test
    void takesTheBanksOwnReferenceAndIgnoresTheOneThatIsNotOne() {
        List<Entry> entries = sample().entries();

        assertThat(entries.get(0).reference()).isEqualTo("NWB-20261103-0001");
        assertThat(entries.get(1).reference()).as("NOTPROVIDED is not a reference")
                .isEqualTo("NWB-20261107-0002");
        assertThat(entries.get(2).reference()).as("in the transaction details, not on the entry")
                .isEqualTo("NWB-20261125-0003");
    }

    @Test
    void readsBothADateAndATimestampAndKeepsTheValueDateApart() {
        List<Entry> entries = sample().entries();

        assertThat(entries.get(1).bookedOn()).isEqualTo(LocalDate.parse("2026-11-07"));
        assertThat(entries.get(1).valuedOn()).isEqualTo(LocalDate.parse("2026-11-08"));
        assertThat(entries.get(4).bookedOn()).as("booked with a timestamp").isEqualTo(LocalDate.parse("2026-11-28"));
        assertThat(entries.get(4).valuedOn()).as("no value date, so the booking date")
                .isEqualTo(LocalDate.parse("2026-11-28"));
    }

    @Test
    void keepsTheBankTransactionCodeWhereThereIsOne() {
        assertThat(sample().entries().get(0).bankTransactionCode()).isEqualTo("PMNT");
        assertThat(sample().entries().get(1).bankTransactionCode()).isNull();
    }

    @Test
    void readsEveryVersionOfTheMessageBecauseOnlyTheNamespaceChanges() {
        String entry = entry("10.00", "DBIT", "2026-11-03");
        for (String version : List.of("02", "04", "08", "13")) {
            String xml = wrap(entry, "").replace("camt.053.001.08", "camt.053.001." + version);

            assertThat(parse(xml).getFirst().entries()).as("version %s", version).hasSize(1);
        }
    }

    @Test
    void aBalanceGivenAsADebitIsANegativeBalance() {
        String overdrawn = """
                <Bal><Tp><CdOrPrtry><Cd>CLBD</Cd></CdOrPrtry></Tp>
                  <Amt Ccy="GBP">120.00</Amt><CdtDbtInd>DBIT</CdtDbtInd></Bal>""";

        assertThat(parse(wrap("", overdrawn)).getFirst().closingBalance()).isEqualByComparingTo("-120.00");
    }

    @Test
    void aFileThatIsNotAStatementIsRefusedWithAReason() {
        assertThatThrownBy(() -> parse("<html><body>not a statement</body></html>"))
                .isInstanceOf(NotAStatementException.class)
                .hasMessageContaining("no BkToCstmrStmt");
        assertThatThrownBy(() -> parse("this is not xml at all"))
                .isInstanceOf(NotAStatementException.class)
                .hasMessageContaining("could not be read as XML");
    }

    @Test
    void anEntryMissingWhatMakesItAnEntryIsAnErrorRatherThanAGuess() {
        assertThatThrownBy(() -> parse(wrap("<Ntry><CdtDbtInd>DBIT</CdtDbtInd></Ntry>", "")))
                .isInstanceOf(NotAStatementException.class).hasMessageContaining("no amount");
        assertThatThrownBy(() -> parse(wrap("<Ntry><Amt Ccy=\"GBP\">1.00</Amt></Ntry>", "")))
                .isInstanceOf(NotAStatementException.class).hasMessageContaining("no CdtDbtInd");
        assertThatThrownBy(() -> parse(wrap(
                "<Ntry><Amt Ccy=\"GBP\">1.00</Amt><CdtDbtInd>DBIT</CdtDbtInd></Ntry>", "")))
                .isInstanceOf(NotAStatementException.class).hasMessageContaining("no booking date");
        assertThatThrownBy(() -> parse(wrap(
                "<Ntry><Amt Ccy=\"GBP\">1.00</Amt><CdtDbtInd>SIDEWAYS</CdtDbtInd>"
                        + "<BookgDt><Dt>2026-11-03</Dt></BookgDt></Ntry>", "")))
                .isInstanceOf(NotAStatementException.class).hasMessageContaining("neither CRDT nor DBIT");
        assertThatThrownBy(() -> parse(wrap(
                "<Ntry><Amt Ccy=\"GBP\">a lot</Amt><CdtDbtInd>DBIT</CdtDbtInd>"
                        + "<BookgDt><Dt>2026-11-03</Dt></BookgDt></Ntry>", "")))
                .isInstanceOf(NotAStatementException.class).hasMessageContaining("not a number");
    }

    @Test
    void aFileThatTriesToReadTheServersOwnFilesIsRefused() {
        // The oldest XML trick there is: an entity that points at a file on disk.
        String attack = """
                <?xml version="1.0"?>
                <!DOCTYPE Document [<!ENTITY secret SYSTEM "file:///etc/passwd">]>
                <Document xmlns="urn:iso:std:iso:20022:tech:xsd:camt.053.001.08">
                  <BkToCstmrStmt><Stmt><Id>&secret;</Id></Stmt></BkToCstmrStmt>
                </Document>""";

        assertThatThrownBy(() -> parse(attack)).isInstanceOf(NotAStatementException.class);
    }

    @Test
    void aStatementWhoseOwnBalancesDisagreeWithItsEntriesSaysSo() {
        String balances = """
                <Bal><Tp><CdOrPrtry><Cd>OPBD</Cd></CdOrPrtry></Tp><Amt Ccy="GBP">100.00</Amt>
                  <CdtDbtInd>CRDT</CdtDbtInd></Bal>
                <Bal><Tp><CdOrPrtry><Cd>CLBD</Cd></CdOrPrtry></Tp><Amt Ccy="GBP">90.00</Amt>
                  <CdtDbtInd>CRDT</CdtDbtInd></Bal>""";

        Statement missingAnEntry = parse(wrap(entry("4.00", "DBIT", "2026-11-03"), balances)).getFirst();
        Statement complete = parse(wrap(entry("10.00", "DBIT", "2026-11-03"), balances)).getFirst();

        assertThat(missingAnEntry.balances()).isFalse();
        assertThat(complete.balances()).isTrue();
    }

    @Test
    void aFileCanCarryMoreThanOneAccount() {
        String two = """
                <?xml version="1.0" encoding="UTF-8"?>
                <Document xmlns="urn:iso:std:iso:20022:tech:xsd:camt.053.001.08">
                  <BkToCstmrStmt>
                    <GrpHdr><MsgId>TWO</MsgId></GrpHdr>
                    <Stmt><Id>A</Id><Acct><Id><IBAN>GB11AAAA11111111111111</IBAN></Id><Ccy>GBP</Ccy></Acct>
                      %s</Stmt>
                    <Stmt><Id>B</Id><Acct><Id><Othr><Id>12345678</Id></Othr></Id><Ccy>EUR</Ccy></Acct>
                      %s</Stmt>
                  </BkToCstmrStmt>
                </Document>""".formatted(entry("5.00", "DBIT", "2026-11-03"), entry("7.00", "CRDT", "2026-11-04"));

        List<Statement> statements = parse(two);

        assertThat(statements).hasSize(2);
        assertThat(statements.get(0).iban()).isEqualTo("GB11AAAA11111111111111");
        assertThat(statements.get(1).iban()).as("an account number that is not an IBAN").isEqualTo("12345678");
        assertThat(statements.get(1).entries().getFirst().amount()).isEqualByComparingTo("7.00");
    }
}
