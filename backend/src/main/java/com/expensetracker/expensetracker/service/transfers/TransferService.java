package com.expensetracker.expensetracker.service.transfers;

import com.expensetracker.expensetracker.model.BankAccount;
import com.expensetracker.expensetracker.model.Transaction;
import com.expensetracker.expensetracker.model.TransferLink;
import com.expensetracker.expensetracker.model.TransferLink.Status;
import com.expensetracker.expensetracker.model.User;
import com.expensetracker.expensetracker.repository.BankAccountRepository;
import com.expensetracker.expensetracker.repository.TransactionRepository;
import com.expensetracker.expensetracker.repository.TransferLinkRepository;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Keeps the record of which transactions are money the user moved between their own
 * accounts, so the rest of the app can stop counting it as spending and income.
 *
 * <p>The matching itself is {@link TransferMatcher}, which knows nothing about the
 * database. This class decides what to do with its answers:
 * <ul>
 *   <li>a pair the user has already judged is left exactly as they left it;</li>
 *   <li>a pair the matcher is confident about is linked straight away;</li>
 *   <li>anything weaker is recorded as a suggestion and still counted as ordinary
 *       money until the user says otherwise.</li>
 * </ul>
 */
@Service
@RequiredArgsConstructor
public class TransferService {

    private static final Logger log = LoggerFactory.getLogger(TransferService.class);

    /** How far back a refresh looks. Long enough to cover the charts, short enough
     *  that an old decision is not revisited every sync. */
    static final int LOOK_BACK_DAYS = 420;

    private final TransferLinkRepository linkRepository;
    private final TransactionRepository transactionRepository;
    private final BankAccountRepository bankAccountRepository;
    private final Clock clock;

    /**
     * Works out the transfers again from the transactions as they stand now.
     *
     * <p>Safe to run as often as you like: the same transactions give the same pairs,
     * and anything the user has decided is left alone.
     *
     * @return how many links are now counted as transfers
     */
    @Transactional
    public int refresh(User user) {
        List<BankAccount> accounts = bankAccountRepository.findByUser(user);
        if (accounts.size() < 2) {
            // Money cannot move between the user's own accounts if they only have one.
            return 0;
        }

        LocalDate today = LocalDate.now(clock);
        List<Transaction> transactions = transactionRepository.findByBankAccountInAndTransactionDateBetweenAndWithdrawnAtIsNull(
                accounts, today.minusDays(LOOK_BACK_DAYS), today.plusDays(1));

        Map<Long, Transaction> byId = new HashMap<>();
        Map<Long, BankAccount> accountsById = new HashMap<>();
        for (BankAccount account : accounts) {
            accountsById.put(account.getId(), account);
        }
        List<TransferMatcher.Leg> legs = new ArrayList<>();
        for (Transaction tx : transactions) {
            if (tx.getAmount() == null || tx.getAmount().signum() == 0) continue;
            BankAccount account = tx.getBankAccount();
            byId.put(tx.getId(), tx);
            legs.add(new TransferMatcher.Leg(
                    tx.getId(),
                    account.getId(),
                    account.getType() == null ? "" : account.getType(),
                    account.getCurrency() == null ? "" : account.getCurrency(),
                    tx.getAmount(),
                    tx.getTransactionDate(),
                    tx.getPlaidCategory()));
        }

        List<TransferLink> existing = linkRepository.findByUser(user);
        Map<String, TransferLink> existingByLegs = new HashMap<>();
        for (TransferLink link : existing) {
            existingByLegs.put(key(link.getOutgoing().getId(), link.getIncoming().getId()), link);
        }

        List<TransferMatcher.Pair> pairs = TransferMatcher.match(legs);
        Set<String> found = new HashSet<>();
        List<TransferLink> toSave = new ArrayList<>();
        // A leg the user has already tied to something else is not offered again.
        Set<Long> spokenFor = new HashSet<>();
        for (TransferLink link : existing) {
            if (link.isDecidedByUser() && link.getStatus() == Status.LINKED) {
                spokenFor.add(link.getOutgoing().getId());
                spokenFor.add(link.getIncoming().getId());
            }
        }

        for (TransferMatcher.Pair pair : pairs) {
            String key = key(pair.outgoingId(), pair.incomingId());
            found.add(key);
            TransferLink link = existingByLegs.get(key);
            if (link != null && link.isDecidedByUser()) {
                continue; // the user has spoken; leave it exactly as it is
            }
            if (link == null && (spokenFor.contains(pair.outgoingId()) || spokenFor.contains(pair.incomingId()))) {
                continue;
            }
            if (link == null) {
                link = new TransferLink();
                link.setUser(user);
                link.setOutgoing(byId.get(pair.outgoingId()));
                link.setIncoming(byId.get(pair.incomingId()));
            }
            link.setOutgoingAccountId(byId.get(pair.outgoingId()).getBankAccount().getId());
            link.setIncomingAccountId(byId.get(pair.incomingId()).getBankAccount().getId());
            link.setGapDays(pair.gapDays());
            link.setPoints(pair.points());
            link.setConfidence(pair.confidence().name());
            link.setAmbiguous(pair.ambiguous());
            link.setStatus(pair.linked() ? Status.LINKED : Status.SUGGESTED);
            link.setUpdatedAt(Instant.now(clock));
            toSave.add(link);
        }

        // A pair the matcher no longer sees — a transaction was edited or removed —
        // goes, unless the user put it there.
        List<TransferLink> toDelete = existing.stream()
                .filter(link -> !link.isDecidedByUser())
                .filter(link -> !found.contains(key(link.getOutgoing().getId(), link.getIncoming().getId())))
                .toList();

        if (!toDelete.isEmpty()) linkRepository.deleteAll(toDelete);
        if (!toSave.isEmpty()) linkRepository.saveAll(toSave);

        int linked = (int) linkRepository.findByUser(user).stream()
                .filter(link -> link.getStatus() == Status.LINKED).count();
        log.debug("Transfer refresh for user {}: {} legs, {} pairs, {} counted as transfers, {} dropped",
                user.getId(), legs.size(), pairs.size(), linked, toDelete.size());
        return linked;
    }

    private static String key(Long outgoing, Long incoming) {
        return outgoing + ":" + incoming;
    }

    /**
     * The transactions to leave out of a total covering exactly these accounts.
     *
     * <p>Both legs must be inside that set. Money swept out of a current account into
     * savings really did leave the current account, so it still counts when only the
     * current account is being added up — it is only not spending when the figure
     * covers both ends of the move.
     */
    @Transactional(readOnly = true)
    public Set<Long> excludedTransactionIds(User user, Collection<Long> accountIdsInScope) {
        Set<Long> scope = Set.copyOf(accountIdsInScope);
        Set<Long> excluded = new HashSet<>();
        for (TransferLink link : linkRepository.findByUserWithLegs(user)) {
            if (link.getStatus() != Status.LINKED) continue;
            // If the bank took one side back, the money did not move, so the other side counts again.
            // The matcher drops its own pairs when that happens; this is for ones the user confirmed.
            if (link.getOutgoing().getWithdrawnAt() != null || link.getIncoming().getWithdrawnAt() != null) continue;
            if (scope.contains(link.getOutgoingAccountId()) && scope.contains(link.getIncomingAccountId())) {
                excluded.add(link.getOutgoing().getId());
                excluded.add(link.getIncoming().getId());
            }
        }
        return excluded;
    }

    /** The same list with the given transactions taken out. */
    public static List<Transaction> without(List<Transaction> transactions, Set<Long> excluded) {
        if (excluded.isEmpty()) return transactions;
        return transactions.stream().filter(tx -> !excluded.contains(tx.getId())).toList();
    }

    /** Every link the user has, newest first, with both legs loaded. */
    @Transactional(readOnly = true)
    public List<TransferLink> links(User user) {
        return linkRepository.findByUserWithLegs(user).stream()
                .sorted((a, b) -> {
                    int byDate = b.getOutgoing().getTransactionDate().compareTo(a.getOutgoing().getTransactionDate());
                    return byDate != 0 ? byDate : Long.compare(b.getId(), a.getId());
                })
                .toList();
    }

    /** The user agrees this is money moved between their own accounts. */
    @Transactional
    public TransferLink confirm(User user, Long linkId) {
        return decide(user, linkId, Status.LINKED);
    }

    /** The user says these two are not the same money. */
    @Transactional
    public TransferLink reject(User user, Long linkId) {
        return decide(user, linkId, Status.REJECTED);
    }

    private TransferLink decide(User user, Long linkId, Status status) {
        TransferLink link = linkRepository.findByIdAndUser(linkId, user)
                .orElseThrow(() -> new IllegalArgumentException("No such transfer"));
        link.setStatus(status);
        link.setDecidedByUser(true);
        link.setUpdatedAt(Instant.now(clock));
        return linkRepository.save(link);
    }
}
