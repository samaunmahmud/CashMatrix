package com.expensetracker.expensetracker.service;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.xml.sax.SAXException;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Reads an ISO 20022 camt.053 bank statement: the file every bank can export, and the one CashMatrix
 * accepts from a bank Plaid does not cover.
 *
 * <p>The shape is the same in every version of the message: a {@code Document} holds one
 * {@code BkToCstmrStmt}, which holds a group header and one or more {@code Stmt}. A statement carries
 * the account, its opening and closing balances in {@code Bal}, and one {@code Ntry} per booked
 * entry. An entry's amount is in {@code Amt} with its currency as an attribute, its direction in
 * {@code CdtDbtInd} (CRDT is money in, DBIT is money out), its date in {@code BookgDt}, and the
 * counterparty and reference text under {@code NtryDtls/TxDtls}.
 *
 * <p>Versions differ only in the namespace (…camt.053.001.02 through .13 are all in the wild) and in
 * details this does not read, so elements are matched by local name and the namespace is ignored.
 *
 * <p>The parser is deliberately strict about two things and forgiving about everything else: an
 * entry with no amount, no direction or no date is an error rather than a guess, and an entry that
 * is not booked is left out, because a pending entry is not money that has moved.
 */
public final class Camt053Parser {

    /** A statement file is a few hundred kilobytes; anything far larger is not one. */
    public static final long MAX_BYTES = 8L * 1024 * 1024;

    /** Thrown when the file is not a camt.053 statement, or is one that cannot be trusted. */
    public static class NotAStatementException extends RuntimeException {
        public NotAStatementException(String message) {
            super(message);
        }

        public NotAStatementException(String message, Throwable cause) {
            super(message, cause);
        }
    }

    /**
     * One booked entry.
     *
     * @param amount    signed: negative for money out (DBIT), positive for money in (CRDT)
     * @param reference the bank's own reference, or null when the file gives none
     */
    public record Entry(BigDecimal amount, String currency, LocalDate bookedOn, LocalDate valuedOn,
                        String description, String reference, String bankTransactionCode) {
    }

    /**
     * One account's statement.
     *
     * @param openingBalance the booked balance before the entries, or null when the file gives none
     * @param closingBalance the booked balance after them, or null
     */
    public record Statement(String identification, String iban, String currency, String accountName,
                            LocalDate from, LocalDate to, BigDecimal openingBalance, BigDecimal closingBalance,
                            List<Entry> entries, int pendingEntries) {

        /** What the entries add up to, which a trustworthy file matches against its own balances. */
        public BigDecimal movement() {
            return entries.stream().map(Entry::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
        }

        /** True when opening + movement = closing, so nothing was missed or double-counted. */
        public boolean balances() {
            return openingBalance != null && closingBalance != null
                    && openingBalance.add(movement()).compareTo(closingBalance) == 0;
        }
    }

    private Camt053Parser() {
    }

    /** Every statement in the file, in the order the file lists them. */
    public static List<Statement> parse(InputStream xml) {
        Document document = read(xml);
        Element root = document.getDocumentElement();
        List<Element> statements = children(root, "BkToCstmrStmt").stream()
                .flatMap(message -> children(message, "Stmt").stream())
                .toList();
        if (statements.isEmpty()) {
            throw new NotAStatementException(
                    "This is not a camt.053 bank statement: it has no BkToCstmrStmt/Stmt in it.");
        }
        return statements.stream().map(Camt053Parser::statement).toList();
    }

    private static Document read(InputStream xml) {
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            // A statement is a file from outside: no external entities, no DTDs, no network.
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
            factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
            factory.setExpandEntityReferences(false);
            factory.setNamespaceAware(true);
            DocumentBuilder builder = factory.newDocumentBuilder();
            builder.setEntityResolver((publicId, systemId) -> new org.xml.sax.InputSource(new java.io.StringReader("")));
            return builder.parse(xml);
        } catch (SAXException | IOException | ParserConfigurationException e) {
            throw new NotAStatementException("This file could not be read as XML: " + e.getMessage(), e);
        }
    }

    private static Statement statement(Element statement) {
        Element account = child(statement, "Acct").orElse(null);
        String iban = account == null ? null
                : child(account, "Id").flatMap(id -> text(id, "IBAN"))
                        .or(() -> child(account, "Id").flatMap(id -> child(id, "Othr")).flatMap(other -> text(other, "Id")))
                        .orElse(null);
        String currency = account == null ? null : text(account, "Ccy").orElse(null);
        String accountName = account == null ? null
                : text(account, "Nm").or(() -> child(account, "Ownr").flatMap(owner -> text(owner, "Nm"))).orElse(null);

        Element period = child(statement, "FrToDt").orElse(null);
        LocalDate from = period == null ? null : date(text(period, "FrDtTm").orElse(null));
        LocalDate to = period == null ? null : date(text(period, "ToDtTm").orElse(null));

        List<Entry> entries = new ArrayList<>();
        int pending = 0;
        for (Element entry : children(statement, "Ntry")) {
            if (!booked(entry)) {
                pending++;
                continue;
            }
            entries.add(entry(entry, currency));
        }

        return new Statement(text(statement, "Id").orElse(null), iban, currency, accountName, from, to,
                balance(statement, "OPBD", "PRCD", "OPAV"), balance(statement, "CLBD", "CLAV"),
                List.copyOf(entries), pending);
    }

    /**
     * Only booked entries are money that has moved. A file that says nothing about an entry's status
     * is taken as booked, which is what the older versions of the message mean by leaving it out.
     */
    private static boolean booked(Element entry) {
        return child(entry, "Sts")
                .map(status -> text(status, "Cd").orElseGet(() -> status.getTextContent().trim()))
                .map(code -> code.isBlank() || code.equals("BOOK"))
                .orElse(true);
    }

    private static Entry entry(Element entry, String statementCurrency) {
        Element amount = child(entry, "Amt")
                .orElseThrow(() -> new NotAStatementException("An entry in this statement has no amount."));
        String direction = text(entry, "CdtDbtInd")
                .orElseThrow(() -> new NotAStatementException("An entry in this statement has no CdtDbtInd."));
        BigDecimal value = decimal(amount.getTextContent());
        if (!direction.equals("CRDT") && !direction.equals("DBIT")) {
            throw new NotAStatementException("An entry in this statement is neither CRDT nor DBIT: " + direction);
        }
        BigDecimal signed = direction.equals("DBIT") ? value.negate() : value;

        LocalDate booked = child(entry, "BookgDt").map(Camt053Parser::dateOf)
                .orElseThrow(() -> new NotAStatementException("An entry in this statement has no booking date."));
        LocalDate valued = child(entry, "ValDt").map(Camt053Parser::dateOf).orElse(booked);

        Element transaction = child(entry, "NtryDtls").flatMap(details -> child(details, "TxDtls")).orElse(null);
        String currency = amount.getAttribute("Ccy");

        return new Entry(signed, currency.isBlank() ? statementCurrency : currency, booked, valued,
                description(entry, transaction, signed), reference(entry, transaction), code(entry));
    }

    /**
     * What the user will recognise: the other party's name where the file names them, else the
     * remittance text, else whatever the bank wrote in AddtlNtryInf.
     */
    private static String description(Element entry, Element transaction, BigDecimal signed) {
        String counterparty = transaction == null ? null
                : child(transaction, "RltdPties")
                        .flatMap(parties -> child(parties, signed.signum() < 0 ? "Cdtr" : "Dbtr"))
                        .flatMap(party -> text(party, "Nm").or(() -> child(party, "Pty").flatMap(p -> text(p, "Nm"))))
                        .orElse(null);
        String remittance = transaction == null ? null
                : child(transaction, "RmtInf").flatMap(info -> text(info, "Ustrd")).orElse(null);
        String additional = text(entry, "AddtlNtryInf").orElse(null);
        return first(counterparty, remittance, additional, "Statement entry");
    }

    private static String reference(Element entry, Element transaction) {
        String servicer = text(entry, "AcctSvcrRef").orElse(null);
        Element references = transaction == null ? null : child(transaction, "Refs").orElse(null);
        String endToEnd = references == null ? null : text(references, "EndToEndId").orElse(null);
        String servicerInDetails = references == null ? null : text(references, "AcctSvcrRef").orElse(null);
        String reference = first(servicer, servicerInDetails, endToEnd, null);
        // "NOTPROVIDED" is what a payment says when it has no reference, so it is not one.
        return reference == null || reference.equalsIgnoreCase("NOTPROVIDED") ? null : reference;
    }

    private static String code(Element entry) {
        return child(entry, "BkTxCd")
                .flatMap(bank -> child(bank, "Domn").flatMap(domain -> text(domain, "Cd"))
                        .or(() -> child(bank, "Prtry").flatMap(proprietary -> text(proprietary, "Cd"))))
                .orElse(null);
    }

    /** The first balance of any of these types, which differ between banks and versions. */
    private static BigDecimal balance(Element statement, String... codes) {
        for (String wanted : codes) {
            for (Element balance : children(statement, "Bal")) {
                String code = child(balance, "Tp")
                        .flatMap(type -> child(type, "CdOrPrtry"))
                        .flatMap(either -> text(either, "Cd").or(() -> text(either, "Prtry")))
                        .orElse(null);
                if (!wanted.equals(code)) {
                    continue;
                }
                BigDecimal amount = child(balance, "Amt").map(a -> decimal(a.getTextContent())).orElse(null);
                if (amount == null) {
                    continue;
                }
                return text(balance, "CdtDbtInd").filter("DBIT"::equals).isPresent() ? amount.negate() : amount;
            }
        }
        return null;
    }

    private static LocalDate dateOf(Element element) {
        return date(text(element, "Dt").or(() -> text(element, "DtTm")).orElse(null));
    }

    private static LocalDate date(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String value = raw.trim();
        try {
            return value.length() > 10 ? OffsetDateTime.parse(value).toLocalDate() : LocalDate.parse(value);
        } catch (DateTimeParseException e) {
            try {
                return LocalDate.parse(value.substring(0, 10));
            } catch (RuntimeException stillNot) {
                throw new NotAStatementException("This statement has a date in it that is not a date: " + raw, e);
            }
        }
    }

    private static BigDecimal decimal(String raw) {
        try {
            return new BigDecimal(raw.trim());
        } catch (RuntimeException e) {
            throw new NotAStatementException("This statement has an amount in it that is not a number: " + raw, e);
        }
    }

    private static String first(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value.trim();
            }
        }
        return null;
    }

    // --- walking the document by local name, so every namespace version reads the same ------------

    private static List<Element> children(Element parent, String name) {
        List<Element> found = new ArrayList<>();
        NodeList nodes = parent.getChildNodes();
        for (int i = 0; i < nodes.getLength(); i++) {
            Node node = nodes.item(i);
            if (node instanceof Element element && name.equals(local(element))) {
                found.add(element);
            }
        }
        return found;
    }

    private static Optional<Element> child(Element parent, String name) {
        return children(parent, name).stream().findFirst();
    }

    private static Optional<String> text(Element parent, String name) {
        return child(parent, name).map(element -> element.getTextContent().trim()).filter(value -> !value.isBlank());
    }

    private static String local(Element element) {
        return element.getLocalName() == null ? element.getTagName() : element.getLocalName();
    }
}
