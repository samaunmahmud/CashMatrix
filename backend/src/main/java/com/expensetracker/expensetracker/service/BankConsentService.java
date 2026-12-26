package com.expensetracker.expensetracker.service;

import com.expensetracker.expensetracker.model.BankAccount;
import com.expensetracker.expensetracker.model.BankConsent;
import com.expensetracker.expensetracker.model.BankConsentEvent;
import com.expensetracker.expensetracker.model.User;
import com.expensetracker.expensetracker.repository.BalanceCheckRepository;
import com.expensetracker.expensetracker.repository.BankAccountRepository;
import com.expensetracker.expensetracker.repository.BankConnectionRepository;
import com.expensetracker.expensetracker.repository.BankConsentEventRepository;
import com.expensetracker.expensetracker.repository.BankConsentRepository;
import com.expensetracker.expensetracker.repository.ClearedChargeRepository;
import com.expensetracker.expensetracker.repository.RefundRepository;
import com.expensetracker.expensetracker.repository.TransactionAmendmentRepository;
import com.expensetracker.expensetracker.repository.TransactionRepository;
import com.expensetracker.expensetracker.repository.TransactionShareRepository;
import com.expensetracker.expensetracker.repository.TransferLinkRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Owns the life of a bank connection's consent: granted, reconfirmed every 90 days, expired
 * if nobody reconfirms, withdrawn if the user says so.
 *
 * The rule this exists to keep is a short one: do not read someone's bank account unless they
 * have said, within the last 90 days, that you may. Everything here serves that.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class BankConsentService {

    private final BankConsentRepository consents;
    private final BankConsentEventRepository events;
    private final BankAccountRepository bankAccounts;
    private final TransactionRepository transactions;
    private final TransactionShareRepository shares;
    private final TransactionAmendmentRepository amendments;
    private final ClearedChargeRepository clearedCharges;
    private final RefundRepository refunds;
    private final TransferLinkRepository transferLinks;
    private final BalanceCheckRepository balanceChecks;
    private final BankConnectionRepository connections;
    private final Clock clock;

    /**
     * Records that the user has connected a bank and agreed to it being read.
     *
     * Reconnecting a bank already connected counts as agreeing again rather than as a new
     * consent, so the history stays in one place and {@code grantedAt} keeps saying when this
     * really started.
     */
    @Transactional
    public BankConsent grant(User user, String plaidItemId, String institutionName, int accountCount) {
        return grant(user, plaidItemId, institutionName, accountCount, null, null);
    }

    /**
     * As {@link #grant}, but says when the bank was really connected and why this is being
     * recorded now. Used by the backfill, which is writing down a consent for a connection
     * that predates consents: dating it today would claim the user agreed today.
     *
     * @param connectedAt when the bank was linked, or null for now
     * @param note        extra wording for the history entry, or null
     */
    @Transactional
    public BankConsent grant(User user, String plaidItemId, String institutionName, int accountCount,
                             Instant connectedAt, String note) {
        Instant now = clock.instant();
        Optional<BankConsent> existing = consents.findByUserAndPlaidItemId(user, plaidItemId);

        if (existing.isPresent()) {
            BankConsent consent = existing.get();
            boolean firstTimeAgain = consent.getStatus() != BankConsent.Status.ACTIVE;
            consent.confirm(now);
            if (institutionName != null) consent.setInstitutionName(institutionName);
            consents.save(consent);
            record(consent, firstTimeAgain ? BankConsentEvent.Type.GRANTED : BankConsentEvent.Type.RECONFIRMED,
                    now, detail(accountCount, note));
            return consent;
        }

        BankConsent consent = new BankConsent();
        consent.setUser(user);
        consent.setPlaidItemId(plaidItemId);
        consent.setInstitutionName(institutionName);
        // grantedAt is not updatable once written, so the real connection date goes in here.
        consent.setGrantedAt(connectedAt == null ? now : connectedAt);
        consent.confirm(now);
        consents.save(consent);
        record(consent, BankConsentEvent.Type.GRANTED, now, detail(accountCount, note));
        return consent;
    }

    /**
     * The user, asked again, has said yes. Restarts the 90 days.
     *
     * A withdrawn consent is not reconfirmable: the data behind it has been deleted, so the
     * user has to connect the bank again rather than quietly resume.
     */
    @Transactional
    public BankConsent reconfirm(User user, Long consentId) {
        BankConsent consent = ownedBy(user, consentId);
        if (consent.getStatus() == BankConsent.Status.WITHDRAWN) {
            throw new IllegalStateException("This bank was disconnected; connect it again to share it.");
        }
        Instant now = clock.instant();
        consent.confirm(now);
        consents.save(consent);
        record(consent, BankConsentEvent.Type.RECONFIRMED, now,
                detail(bankAccounts.findByUserAndPlaidItemId(user, consent.getPlaidItemId()).size(), null));
        return consent;
    }

    /**
     * The user has withdrawn consent: stop reading the bank and delete what was read.
     *
     * The consent row and its history stay. They are the record that permission was given and
     * then taken away, which is the one thing worth keeping once the financial data is gone.
     */
    @Transactional
    public BankConsent withdraw(User user, Long consentId) {
        BankConsent consent = ownedBy(user, consentId);
        Instant now = clock.instant();

        List<BankAccount> covered = bankAccounts.findByUserAndPlaidItemId(user, consent.getPlaidItemId());
        int deletedTransactions = 0;
        for (BankAccount account : covered) {
            deleteWhatPointsAt(account);
            deletedTransactions += transactions.deleteByBankAccount(account);
        }
        bankAccounts.deleteAll(covered);
        // Its health record would otherwise ask the user to reconnect a bank they chose to disconnect.
        connections.deleteByUserAndPlaidItemId(user, consent.getPlaidItemId());

        consent.setStatus(BankConsent.Status.WITHDRAWN);
        consent.setWithdrawnAt(now);
        consents.save(consent);
        record(consent, BankConsentEvent.Type.WITHDRAWN, now,
                covered.size() + " account(s) and " + deletedTransactions + " transaction(s) deleted");
        log.info("Consent {} withdrawn: deleted {} account(s), {} transaction(s)",
                consent.getId(), covered.size(), deletedTransactions);
        return consent;
    }

    /**
     * Everything derived from the account's transactions. The database refuses to delete a
     * transaction something still points at, so missing one here would leave the user unable to
     * withdraw at all.
     */
    private void deleteWhatPointsAt(BankAccount account) {
        shares.deleteByAccount(account);
        amendments.deleteByAccount(account);
        clearedCharges.deleteByAccount(account);
        refunds.deleteByAccount(account);
        refunds.forgetMoneyReceivedIn(account);
        transferLinks.deleteByAccount(account);
        balanceChecks.deleteByBankAccount(account);
    }

    /**
     * Marks every consent whose 90 days have run out, so syncing stops.
     *
     * Access is already blocked by {@link #allowedItemIds} the moment the clock passes the
     * expiry; this only writes that down, so the user sees why and the history records it.
     *
     * @return how many were newly expired
     */
    @Transactional
    public int expireLapsed() {
        Instant now = clock.instant();
        List<BankConsent> lapsed = consents.findByStatusAndExpiresAtLessThanEqual(BankConsent.Status.ACTIVE, now);
        for (BankConsent consent : lapsed) {
            consent.setStatus(BankConsent.Status.EXPIRED);
            consents.save(consent);
            record(consent, BankConsentEvent.Type.EXPIRED, now, "90 days passed without a reconfirmation");
        }
        if (!lapsed.isEmpty()) {
            log.info("{} bank consent(s) expired; those banks will not be synced again until reconfirmed", lapsed.size());
        }
        return lapsed.size();
    }

    /**
     * The Plaid logins this user may currently be read from.
     *
     * Checked against the clock rather than against {@code status}, so an expiry takes effect
     * the moment it falls due even if the job that writes it down has not run yet. The sync
     * path calls this; it is the single gate.
     */
    public Set<String> allowedItemIds(User user) {
        Instant now = clock.instant();
        return consents.findByUserOrderByGrantedAtAsc(user).stream()
                .filter(c -> c.allowsAccess(now))
                .map(BankConsent::getPlaidItemId)
                .collect(Collectors.toSet());
    }

    /** Consents running out within the warning window, soonest first. */
    public List<BankConsent> expiringSoon() {
        Instant now = clock.instant();
        return consents.findByStatusAndExpiresAtGreaterThanAndExpiresAtLessThanEqualOrderByExpiresAtAsc(
                BankConsent.Status.ACTIVE, now, now.plus(BankConsent.WARN_WINDOW));
    }

    public List<BankConsent> forUser(User user) {
        return consents.findByUserOrderByGrantedAtAsc(user);
    }

    public List<BankConsentEvent> historyOf(User user, Long consentId) {
        return events.findByConsentOrderByOccurredAtAscIdAsc(ownedBy(user, consentId));
    }

    /** How many accounts this consent currently covers. Zero once it has been withdrawn. */
    public int accountCount(BankConsent consent) {
        return bankAccounts.findByUserAndPlaidItemId(consent.getUser(), consent.getPlaidItemId()).size();
    }

    /** Whole days left before this consent lapses; 0 once it has. */
    public long daysLeft(BankConsent consent) {
        Duration left = Duration.between(clock.instant(), consent.getExpiresAt());
        return left.isNegative() ? 0 : left.toDays();
    }

    private BankConsent ownedBy(User user, Long consentId) {
        // Looked up by id and owner together: asking for someone else's consent must look
        // exactly like asking for one that does not exist.
        return consents.findById(consentId)
                .filter(c -> c.getUser().getId().equals(user.getId()))
                .orElseThrow(() -> new IllegalArgumentException("No such bank connection"));
    }

    private void record(BankConsent consent, BankConsentEvent.Type type, Instant at, String detail) {
        events.save(new BankConsentEvent(consent, type, at, detail));
    }

    private static String detail(int accountCount, String note) {
        String base = accountCount + " account(s) covered";
        return note == null ? base : base + " — " + note;
    }
}
