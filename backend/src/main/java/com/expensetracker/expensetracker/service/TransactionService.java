package com.expensetracker.expensetracker.service;

import com.expensetracker.expensetracker.config.ResourceNotFoundException;
import com.expensetracker.expensetracker.model.BankAccount;
import com.expensetracker.expensetracker.model.Transaction;
import com.expensetracker.expensetracker.model.TransactionAmendment;
import com.expensetracker.expensetracker.model.User;
import com.expensetracker.expensetracker.repository.BankAccountRepository;
import com.expensetracker.expensetracker.repository.TransactionRepository;
import com.expensetracker.expensetracker.service.transfers.TransferService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class TransactionService {

    /** How far back an account's first import reaches (Plaid's maximum). */
    public static final int FULL_HISTORY_DAYS = 730;
    /** How far back later syncs look: far enough to pick up anything that was pending or posted late. */
    static final int RECENT_DAYS = 90;

    private final TransactionRepository transactionRepository;
    private final BankAccountRepository bankAccountRepository;
    private final BankAccountService bankAccountService;
    private final PlaidService plaidService;
    private final TransactionAlertService alertService;
    private final CategoryRuleService categoryRuleService;
    private final DemoAccountService demoAccountService;
    private final PriceChangeService priceChangeService;
    private final MoneyBackService moneyBackService;
    private final BankChangeService bankChangeService;
    private final BankConsentService consentService;
    private final TransferService transferService;
    private final Clock clock;

    /** A sync the user asked for: they are in the app, so any alerts it raises are shown there. */
    public int syncTransactions(User user) {
        return syncTransactions(user, true);
    }

    /**
     * Pulls transactions from Plaid, saving what is new, refreshes account balances, and raises
     * money in / money out alerts for new transactions (except on an account's first import).
     * A login with a newly connected account gets up to two years of history, the rest the last 90 days.
     */
    @SuppressWarnings("unchecked")
    public int syncTransactions(User user, boolean userIsPresent) {
        // The demo account's banks aren't real, so there is nothing to ask Plaid for.
        if (demoAccountService.isDemo(user)) {
            int added = demoAccountService.topUp();
            findTransfers(user);
            return added;
        }

        // An account whose transactions came from a statement file has no Plaid login to ask.
        List<BankAccount> all = bankAccountRepository.findByUser(user).stream()
                .filter(account -> account.getPlaidAccessToken() != null && account.getPlaidAccountId() != null)
                .toList();
        if (all.isEmpty()) return 0;

        // The gate. A bank whose consent has lapsed or been withdrawn is not read at all:
        // under the SCA-RTS the 90-day reconfirmation is what buys the right to keep reading
        // without sending the user back to their bank, so when it runs out, reading stops.
        // Checked here rather than in the scheduler so a user-triggered sync obeys it too.
        Set<String> allowed = consentService.allowedItemIds(user);
        List<BankAccount> accounts = all.stream()
                .filter(a -> allowed.contains(a.getPlaidItemId()))
                .toList();
        if (accounts.size() < all.size()) {
            log.info("Skipping {} of {} account(s) for user {}: consent expired or withdrawn",
                    all.size() - accounts.size(), all.size(), user.getId());
        }
        if (accounts.isEmpty()) return 0;

        LocalDate today = LocalDate.now(clock);
        String endDate = today.toString();

        Map<String, BankAccount> byPlaidId = accounts.stream()
                .collect(Collectors.toMap(BankAccount::getPlaidAccountId, Function.identity(), (a, b) -> a));

        // Several accounts at one bank share a login, so ask Plaid once per login.
        Set<String> accessTokens = accounts.stream()
                .map(BankAccount::getPlaidAccessToken)
                .collect(Collectors.toCollection(LinkedHashSet::new));

        Map<String, String> rules = categoryRuleService.rulesFor(user);
        int savedCount = 0;
        List<Transaction> alertable = new ArrayList<>();
        List<TransactionAmendment> amended = new ArrayList<>();
        List<Transaction> withdrawn = new ArrayList<>();

        for (String accessToken : accessTokens) {
            boolean firstImport = accounts.stream()
                    .anyMatch(a -> a.getPlaidAccessToken().equals(accessToken) && a.getTransactionsSyncedAt() == null);
            String startDate = today.minusDays(firstImport ? FULL_HISTORY_DAYS : RECENT_DAYS).toString();
            int offset = 0;
            int total;
            // Which of our own transactions this login's pages mentioned, per account. Anything of
            // ours inside the window they did not mention has been withdrawn — but only if every
            // page came back, since a sync that failed halfway looks exactly the same.
            Map<String, Set<String>> seenByAccount = new HashMap<>();
            boolean everyPageRead = false;
            do {
                Map result = plaidService.getTransactions(accessToken, startDate, endDate, offset);
                List<Map<String, Object>> transactions = (List<Map<String, Object>>) result.get("transactions");
                Object totalValue = result.get("total_transactions");
                total = totalValue instanceof Number number ? number.intValue() : transactions.size();

                for (Map<String, Object> tx : transactions) {
                    String plaidTxId = (String) tx.get("transaction_id");
                    seenByAccount.computeIfAbsent((String) tx.get("account_id"), id -> new HashSet<>())
                            .add(plaidTxId);

                    Transaction stored = plaidTxId == null ? null
                            : transactionRepository.findByPlaidTransactionId(plaidTxId).orElse(null);
                    if (stored != null) {
                        // Already ours: the bank may have changed its mind about it since.
                        amended.addAll(bankChangeService.amend(stored, tx));
                        continue;
                    }
                    Transaction saved = saveIfNew(tx, byPlaidId, rules);
                    if (saved == null) continue;
                    savedCount++;
                    if (saved.getBankAccount().getTransactionsSyncedAt() != null) alertable.add(saved);
                }

                if (transactions.isEmpty()) {
                    // Nothing more to fetch, whatever the total says — but a feed that stops short
                    // of its own total has not given us everything, and only a complete window can
                    // tell us what the bank has withdrawn.
                    everyPageRead = offset >= total;
                    break;
                }
                offset += transactions.size();
                everyPageRead = offset >= total;
            } while (offset < total);

            if (everyPageRead && !firstImport) {
                LocalDate windowStart = LocalDate.parse(startDate);
                for (BankAccount account : accounts) {
                    if (!accessToken.equals(account.getPlaidAccessToken())) continue;
                    withdrawn.addAll(bankChangeService.markWithdrawn(account, windowStart, today,
                            seenByAccount.getOrDefault(account.getPlaidAccountId(), Set.of())));
                }
            }

            refreshBalances(accessToken);
        }

        // An update query rather than saving the accounts: they were loaded before the balances were
        // refreshed, so saving them would put the old balances back.
        bankAccountRepository.markSynced(user, clock.instant());

        try {
            alertService.alert(user, alertable, userIsPresent);
        } catch (RuntimeException ex) {
            log.warn("Could not raise transaction alerts for user {}: {}", user.getId(), ex.getMessage());
        }
        try {
            priceChangeService.check(user, alertable, userIsPresent);
        } catch (RuntimeException ex) {
            log.warn("Could not check for price changes for user {}: {}", user.getId(), ex.getMessage());
        }
        try {
            moneyBackService.check(user, alertable, userIsPresent);
        } catch (RuntimeException ex) {
            log.warn("Could not check for refunds and double charges for user {}: {}", user.getId(), ex.getMessage());
        }
        try {
            bankChangeService.tell(user, new BankChangeService.Changes(amended, withdrawn));
            // The balances were refreshed above, so re-read the accounts to check against them.
            for (BankAccount account : bankAccountRepository.findByUser(user)) {
                if (!reconcilable(account)) continue;
                bankChangeService.tell(user, account, bankChangeService.reconcile(account));
            }
        } catch (RuntimeException ex) {
            log.warn("Could not check what the bank changed for user {}: {}", user.getId(), ex.getMessage());
        }
        findTransfers(user);
        return savedCount;
    }

    /**
     * Only current and savings accounts are reconciled. A credit card's balance counts the other
     * way — a payment out of the current account makes the card's balance smaller — so the same
     * arithmetic would report a difference on every bill, and getting that wrong would be worse
     * than not checking.
     */
    static boolean reconcilable(BankAccount account) {
        return "depository".equalsIgnoreCase(account.getType()) && account.getCurrentBalance() != null;
    }

    /** One of this user's own transactions, or a 404. */
    public Transaction ownedBy(User user, Long id) {
        return transactionRepository.findByIdAndBankAccountUser(id, user)
                .orElseThrow(() -> new ResourceNotFoundException("Transaction not found"));
    }

    /** New transactions can complete a transfer, so the pairs are worked out again after a sync.
     *  Like the alerts above, a failure here must not lose the transactions just saved. */
    private void findTransfers(User user) {
        try {
            transferService.refresh(user);
        } catch (RuntimeException ex) {
            log.warn("Could not look for transfers for user {}: {}", user.getId(), ex.getMessage());
        }
    }

    public List<Transaction> getTransactionsForUser(User user) {
        List<BankAccount> accounts = bankAccountRepository.findByUser(user);
        return transactionRepository.findByBankAccountInOrderByTransactionDateDesc(accounts);
    }

    /** @return the saved transaction, or null if it was already stored or isn't for one of the user's accounts */
    @SuppressWarnings("unchecked")
    private Transaction saveIfNew(Map<String, Object> tx, Map<String, BankAccount> byPlaidId, Map<String, String> rules) {
        String plaidTxId = (String) tx.get("transaction_id");
        if (transactionRepository.findByPlaidTransactionId(plaidTxId).isPresent()) {
            return null;
        }

        BankAccount account = byPlaidId.get((String) tx.get("account_id"));
        if (account == null) {
            return null; // belongs to an account this user has not saved
        }

        Transaction transaction = new Transaction();
        transaction.setBankAccount(account);
        transaction.setPlaidTransactionId(plaidTxId);
        transaction.setName((String) tx.get("name"));
        transaction.setAmount(new BigDecimal(tx.get("amount").toString()));
        transaction.setTransactionDate(LocalDate.parse((String) tx.get("date")));
        transaction.setPending(Boolean.TRUE.equals(tx.get("pending")));

        List<String> categories = (List<String>) tx.get("category");
        if (categories != null && !categories.isEmpty()) {
            transaction.setPlaidCategory(categories.get(categories.size() - 1));
        }
        // The user's "always file this retailer under..." rule wins over the bank's category.
        transaction.setUserCategory(rules.get(CategoryRuleService.keyOf(transaction.getName())));

        return transactionRepository.save(transaction);
    }

    // Balances are a bonus on top of the sync: if Plaid can't supply them right now,
    // the transactions that were just saved are still good.
    private void refreshBalances(String accessToken) {
        try {
            bankAccountService.updateBalances(plaidService.getAccounts(accessToken));
        } catch (RuntimeException ex) {
            log.warn("Could not refresh account balances: {}", ex.getMessage());
        }
    }
}
