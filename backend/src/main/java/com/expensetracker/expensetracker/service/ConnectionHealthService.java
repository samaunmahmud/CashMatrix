package com.expensetracker.expensetracker.service;

import com.expensetracker.expensetracker.model.BankConnection;
import com.expensetracker.expensetracker.model.User;
import com.expensetracker.expensetracker.plaid.ConnectionHealth;
import com.expensetracker.expensetracker.plaid.PlaidError;
import com.expensetracker.expensetracker.repository.BankConnectionRepository;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Keeps the record of whether each bank connection is still working.
 *
 * <p>The arithmetic and the wording are in {@link ConnectionHealth}, which has no database in it.
 * This part is the bookkeeping: what a webhook changes, what a failed sync changes, and what a
 * successful one clears.
 *
 * <p>One thing here is easy to get wrong and expensive to leave wrong. The provider sends no
 * webhook when a reconnection succeeds, so an error recorded once would otherwise sit there for
 * ever, telling the user to fix something they have already fixed. Every successful sync clears
 * it, and so does the reconnect flow explicitly.
 */
@Service
@RequiredArgsConstructor
public class ConnectionHealthService {

    private static final Logger log = LoggerFactory.getLogger(ConnectionHealthService.class);

    private final BankConnectionRepository connections;
    private final Clock clock;

    /** A connection and what the app should say about it. */
    public record Status(Long id, String institutionName, ConnectionHealth.Verdict verdict) {
    }

    @Transactional
    public BankConnection register(User user, String itemId, String institutionName) {
        return connections.findByPlaidItemId(itemId).orElseGet(() -> {
            BankConnection connection = new BankConnection();
            connection.setUser(user);
            connection.setPlaidItemId(itemId);
            connection.setInstitutionName(institutionName);
            connection.setCreatedAt(clock.instant());
            return connections.save(connection);
        });
    }

    /** Everything the user's connections need saying about, worst first. */
    @Transactional(readOnly = true)
    public List<Status> statuses(User user) {
        Instant now = clock.instant();
        return connections.findByUserOrderByInstitutionNameAsc(user).stream()
                .map(connection -> new Status(connection.getId(), connection.getInstitutionName(),
                        ConnectionHealth.read(snapshot(connection), connection.getInstitutionName(), now)))
                .sorted((a, b) -> Integer.compare(severity(b.verdict()), severity(a.verdict())))
                .toList();
    }

    /** One of this user's connections, or a refusal. Never another user's, whatever id is sent. */
    @Transactional(readOnly = true)
    public BankConnection owned(User user, Long id) {
        return connections.findByIdAndUser(id, user)
                .orElseThrow(() -> new com.expensetracker.expensetracker.config.ResourceNotFoundException(
                        "Bank connection not found"));
    }

    /** The one thing worth interrupting the user about, if there is one. */
    @Transactional(readOnly = true)
    public Optional<Status> mostUrgent(User user) {
        return statuses(user).stream()
                .filter(status -> status.verdict().action() != ConnectionHealth.Action.NOTHING)
                .findFirst();
    }

    /**
     * Applies an item webhook.
     *
     * @return true when something changed, which is only used for logging
     */
    @Transactional
    public boolean onWebhook(String itemId, String webhookType, String webhookCode, Map<String, Object> error) {
        Optional<BankConnection> found = connections.findByPlaidItemId(itemId);
        if (found.isEmpty()) {
            // A webhook for an item this app does not know about. Not an error worth shouting
            // over: items are removed, and the provider may still have one in flight.
            log.info("Webhook for an unknown item, ignored: type={} code={}", webhookType, webhookCode);
            return false;
        }
        BankConnection connection = found.get();
        Instant now = clock.instant();
        connection.setLastWebhookAt(now);

        String code = PlaidError.fromWebhook(webhookType, webhookCode, PlaidError.codeOf(error));
        if (code == null) {
            connections.save(connection);
            return false;
        }
        if (code.isEmpty()) {
            // LOGIN_REPAIRED: the item healed with no help from the user, so the prompt must go.
            connection.recover();
        } else {
            connection.fail(code, now);
            if (PlaidError.classify(code) == PlaidError.Kind.ENDED) {
                connection.setEndedAt(now);
            }
        }
        connections.save(connection);
        log.info("Connection {} is now {} after {}/{}", connection.getPlaidItemId(),
                code.isEmpty() ? "healthy" : code, webhookType, webhookCode);
        return true;
    }

    /** Records that a sync reached the bank and brought something back. */
    @Transactional
    public void syncSucceeded(String itemId) {
        connections.findByPlaidItemId(itemId).ifPresent(connection -> {
            connection.setLastSyncedAt(clock.instant());
            // The provider sends nothing when a reconnection works, so this is where most
            // recoveries are actually noticed.
            connection.recover();
            connections.save(connection);
        });
    }

    /**
     * Records that a sync failed.
     *
     * <p>A transient failure is not written down. A bank being briefly unreachable is not a state
     * the user needs to know about, and recording it would turn every blip into a banner.
     */
    @Transactional
    public void syncFailed(String itemId, String errorCode) {
        if (errorCode == null || PlaidError.worthRetrying(errorCode)) {
            return;
        }
        connections.findByPlaidItemId(itemId).ifPresent(connection -> {
            connection.fail(errorCode, clock.instant());
            if (PlaidError.classify(errorCode) == PlaidError.Kind.ENDED) {
                connection.setEndedAt(clock.instant());
            }
            connections.save(connection);
        });
    }

    /** Records that the user went through the reconnect flow and it worked. */
    @Transactional
    public void reconnected(String itemId, Instant consentExpiresAt) {
        connections.findByPlaidItemId(itemId).ifPresent(connection -> {
            connection.recover();
            connection.setEndedAt(null);
            connection.setConsentExpiresAt(consentExpiresAt);
            connection.setReconnectCount(connection.getReconnectCount() + 1);
            connections.save(connection);
        });
    }

    private static ConnectionHealth.Connection snapshot(BankConnection connection) {
        return new ConnectionHealth.Connection(connection.getErrorCode(), connection.getConsentExpiresAt(),
                connection.getLastSyncedAt(), connection.getEndedAt());
    }

    /** Worst first: broken before expiring, expiring before stale. */
    private static int severity(ConnectionHealth.Verdict verdict) {
        return switch (verdict.state()) {
            case BROKEN -> 4;
            case ENDED -> 3;
            case EXPIRING -> 2;
            case STALE -> 1;
            case HEALTHY -> 0;
        };
    }
}
