package com.expensetracker.expensetracker.plaid;

import com.expensetracker.expensetracker.plaid.ConnectionHealth.Action;
import com.expensetracker.expensetracker.plaid.ConnectionHealth.Connection;
import com.expensetracker.expensetracker.plaid.ConnectionHealth.State;
import com.expensetracker.expensetracker.plaid.ConnectionHealth.Verdict;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Duration;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

/** Whether a bank connection is still telling the truth, and what the user is told about it. */
class ConnectionHealthTest {

    private static final Instant NOW = Instant.parse("2026-12-24T12:00:00Z");

    private static Verdict read(Connection connection) {
        return ConnectionHealth.read(connection, "Monzo", NOW);
    }

    private static Instant hoursAgo(long hours) {
        return NOW.minus(Duration.ofHours(hours));
    }

    private static Instant daysAway(long days) {
        return NOW.plus(Duration.ofDays(days));
    }

    @Test
    void aConnectionThatSyncedThisMorningNeedsNothingSayingAboutIt() {
        Verdict verdict = read(new Connection(null, null, hoursAgo(2), null));

        assertThat(verdict.state()).isEqualTo(State.HEALTHY);
        assertThat(verdict.action()).isEqualTo(Action.NOTHING);
        assertThat(verdict.figuresAreDated()).isFalse();
        assertThat(ConnectionHealth.dateStamp(verdict)).isNull();
    }

    @Test
    void aWarningThatConsentIsRunningOutIsNotAFailureAndMustNotReadAsOne() {
        // This is the whole design. A user asked to renew a working connection is doing a chore;
        // a user asked to fix a broken one is being told the app failed them. Collapsing the two
        // throws away the only warning anybody gets.
        Verdict verdict = read(new Connection("PENDING_EXPIRATION", daysAway(5), hoursAgo(3), null));

        assertThat(verdict.state()).isEqualTo(State.EXPIRING);
        assertThat(verdict.action()).isEqualTo(Action.RECONNECT);
        assertThat(verdict.urgent()).isFalse();
        assertThat(verdict.detail()).contains("still working now").doesNotContain("stopped");
    }

    @Test
    void theSameWarningAfterTheConsentHasActuallyLapsedIsAFailure() {
        Verdict verdict = read(new Connection("PENDING_EXPIRATION", NOW.minus(Duration.ofDays(1)), hoursAgo(30), null));

        assertThat(verdict.state()).isEqualTo(State.BROKEN);
        assertThat(verdict.urgent()).isTrue();
    }

    @Test
    void consentRunningOutWithinTheWarningWindowIsFlaggedEvenWithNoErrorCode() {
        // The provider's warning webhook can be missed. The expiry date alone is enough.
        Verdict verdict = read(new Connection(null, daysAway(3), hoursAgo(2), null));

        assertThat(verdict.state()).isEqualTo(State.EXPIRING);
        assertThat(verdict.title()).contains("in 3 days");
    }

    @Test
    void consentFurtherOutThanTheWindowIsNotMentionedAtAll() {
        assertThat(read(new Connection(null, daysAway(40), hoursAgo(2), null)).state()).isEqualTo(State.HEALTHY);
    }

    @Test
    void aBrokenConnectionSaysNothingIsLostAndHowOldTheFiguresAre() {
        Verdict verdict = read(new Connection("ITEM_LOGIN_REQUIRED", null, hoursAgo(72), null));

        assertThat(verdict.state()).isEqualTo(State.BROKEN);
        assertThat(verdict.action()).isEqualTo(Action.RECONNECT);
        assertThat(verdict.urgent()).isTrue();
        assertThat(verdict.detail()).contains("Nothing has been lost", "3 days ago");
        assertThat(ConnectionHealth.dateStamp(verdict)).isEqualTo("as of 3 days ago");
    }

    @Test
    void silenceIsItsOwnSignalEvenWhenNothingHasReportedAProblem() {
        // Not every failure announces itself. A connection can sit delivering nothing while
        // claiming to be fine, and the figures are old either way.
        Verdict verdict = read(new Connection(null, null, hoursAgo(40), null));

        assertThat(verdict.state()).isEqualTo(State.STALE);
        assertThat(verdict.action()).isEqualTo(Action.NOTHING);
        assertThat(verdict.figuresAreDated()).isTrue();
        assertThat(verdict.detail()).contains("has not reported a problem");
    }

    @Test
    void justUnderTheStaleLineIsStillHealthy() {
        assertThat(read(new Connection(null, null, hoursAgo(ConnectionHealth.STALE_AFTER_HOURS - 1), null)).state())
                .isEqualTo(State.HEALTHY);
        assertThat(read(new Connection(null, null, hoursAgo(ConnectionHealth.STALE_AFTER_HOURS), null)).state())
                .isEqualTo(State.STALE);
    }

    @Test
    void aBankThatWasNeverGoingToWorkIsNotToldTheUserTheyWithdrewAccess() {
        // "We cannot read accounts from this bank" and "you took access away" are different
        // sentences, and telling someone the second when the first is true is simply wrong.
        Verdict verdict = read(new Connection("NO_ACCOUNTS", null, null, null));

        assertThat(verdict.state()).isEqualTo(State.ENDED);
        assertThat(verdict.title()).contains("cannot be connected");
        assertThat(verdict.detail()).contains("Nothing you did caused it").doesNotContain("withdrawn");
    }

    @Test
    void accessActuallyWithdrawnSaysSo() {
        Verdict verdict = read(new Connection("USER_PERMISSION_REVOKED", null, hoursAgo(24), null));

        assertThat(verdict.state()).isEqualTo(State.ENDED);
        assertThat(verdict.action()).isEqualTo(Action.CONNECT_AGAIN);
        assertThat(verdict.detail()).contains("withdrawn", "already imported stays");
    }

    @Test
    void aTransientProviderProblemIsNotShownToTheUserAsABrokenConnection() {
        // A bank being briefly unreachable is not a state anybody needs a banner for.
        assertThat(read(new Connection("INSTITUTION_DOWN", null, hoursAgo(2), null)).state())
                .isEqualTo(State.HEALTHY);
    }

    @Test
    void aConnectionThatHasNeverDeliveredSaysSoRatherThanClaimingToBeUpToDate() {
        Verdict verdict = read(new Connection(null, null, null, null));

        assertThat(verdict.state()).isEqualTo(State.STALE);
        assertThat(verdict.staleHours()).isNull();
        assertThat(ConnectionHealth.dateStamp(verdict)).isNull();
        assertThat(verdict.detail()).contains("nothing has arrived");
    }

    @Test
    void anEndedConnectionIsNotUrgentBecauseThereIsNothingToDoInAHurry() {
        Verdict verdict = read(new Connection(null, null, hoursAgo(216), NOW.minus(Duration.ofDays(1))));

        assertThat(verdict.state()).isEqualTo(State.ENDED);
        assertThat(verdict.urgent()).isFalse();
        assertThat(verdict.action()).isEqualTo(Action.CONNECT_AGAIN);
    }

    @ParameterizedTest
    @ValueSource(strings = {"ITEM_LOGIN_REQUIRED", "ITEM_LOCKED", "INVALID_CREDENTIALS"})
    void everyWayACredentialCanBreakAsksForTheSameThing(String code) {
        Verdict verdict = read(new Connection(code, null, hoursAgo(10), null));

        assertThat(verdict.state()).isEqualTo(State.BROKEN);
        assertThat(verdict.action()).isEqualTo(Action.RECONNECT);
    }

    @Test
    void aBankWithNoNameStillGetsAReadableSentence() {
        Verdict verdict = ConnectionHealth.read(new Connection("ITEM_LOGIN_REQUIRED", null, hoursAgo(5), null), null, NOW);

        assertThat(verdict.title()).isEqualTo("Your bank needs you to sign in again");
    }
}
