package com.expensetracker.expensetracker.plaid;

import com.expensetracker.expensetracker.plaid.PlaidError.Kind;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Telling the provider's failures apart.
 *
 * <p>Before this, every failure became one exception, so a changed password and a dropped packet
 * were the same event. The first needs the user and the second needs a retry and silence.
 */
class PlaidErrorTest {

    @ParameterizedTest(name = "{0} is {1}")
    @CsvSource({
            "ITEM_LOGIN_REQUIRED,      NEEDS_REAUTH",
            "ITEM_LOCKED,              NEEDS_REAUTH",
            "INVALID_CREDENTIALS,      NEEDS_REAUTH",
            "PENDING_EXPIRATION,       EXPIRING_SOON",
            "PENDING_DISCONNECT,       EXPIRING_SOON",
            "USER_PERMISSION_REVOKED,  ENDED",
            "NO_ACCOUNTS,              ENDED",
            "INSTITUTION_DOWN,         TRANSIENT",
            "RATE_LIMIT,               TRANSIENT",
            "INVALID_ACCESS_TOKEN,     OURS",
            "MISSING_FIELDS,           OURS",
    })
    void eachCodeIsReadForWhatItAsksOfUs(String code, Kind kind) {
        assertThat(PlaidError.classify(code)).isEqualTo(kind);
    }

    @Test
    void aCodeThisAppHasNeverSeenIsRetriedAndRecordedRatherThanShownToTheUser() {
        // Guessing that an unknown code means "tell the user to sign in again" would send people
        // through a flow that cannot fix whatever it was.
        assertThat(PlaidError.classify("SOME_NEW_CODE_2027")).isEqualTo(Kind.UNKNOWN);
        assertThat(PlaidError.worthRetrying("SOME_NEW_CODE_2027")).isTrue();
    }

    @Test
    void noCodeAtAllMeansNothingIsWrong() {
        assertThat(PlaidError.classify(null)).isEqualTo(Kind.NONE);
        assertThat(PlaidError.classify("  ")).isEqualTo(Kind.NONE);
    }

    @ParameterizedTest
    @ValueSource(strings = {"ITEM_LOGIN_REQUIRED", "USER_PERMISSION_REVOKED", "INVALID_ACCESS_TOKEN"})
    void nothingThatNeedsAPersonIsRetried(String code) {
        assertThat(PlaidError.worthRetrying(code)).isFalse();
    }

    @Test
    void codesAreReadWhateverCaseTheyArriveIn() {
        assertThat(PlaidError.classify("item_login_required")).isEqualTo(Kind.NEEDS_REAUTH);
        assertThat(PlaidError.classify(" ITEM_LOGIN_REQUIRED ")).isEqualTo(Kind.NEEDS_REAUTH);
    }

    @Test
    void aBankThatCannotBeUsedIsToldApartFromOneWhoseAccessWasWithdrawn() {
        assertThat(PlaidError.unsupported("NO_ACCOUNTS")).isTrue();
        assertThat(PlaidError.unsupported("USER_PERMISSION_REVOKED")).isFalse();
    }

    @Test
    void theErrorCodeIsFoundInAResponseBodyAndNeverThrowsOnAStrangeOne() {
        assertThat(PlaidError.codeOf(Map.of("error_code", "ITEM_LOGIN_REQUIRED"))).isEqualTo("ITEM_LOGIN_REQUIRED");
        assertThat(PlaidError.codeOf(Map.of("error_code", ""))).isNull();
        assertThat(PlaidError.codeOf(Map.of("something_else", 1))).isNull();
        assertThat(PlaidError.codeOf("not a map")).isNull();
        assertThat(PlaidError.codeOf(null)).isNull();
    }

    @Test
    void theHealedWebhookClearsTheStoredErrorRatherThanSettingOne() {
        // The item recovered without the user doing anything, so the prompt has to go. An empty
        // string means clear; null means leave alone. They are not the same instruction.
        assertThat(PlaidError.fromWebhook("ITEM", "LOGIN_REPAIRED", null)).isEmpty();
        assertThat(PlaidError.fromWebhook("ITEM", "ERROR", "ITEM_LOGIN_REQUIRED")).isEqualTo("ITEM_LOGIN_REQUIRED");
        assertThat(PlaidError.fromWebhook("ITEM", "PENDING_EXPIRATION", null)).isEqualTo("PENDING_EXPIRATION");
    }

    @Test
    void anErrorWebhookWithNoCodeFallsBackToTheOneItAlmostAlwaysMeans() {
        assertThat(PlaidError.fromWebhook("ITEM", "ERROR", null)).isEqualTo("ITEM_LOGIN_REQUIRED");
    }

    @Test
    void webhooksAboutAnythingButTheItemLeaveTheConnectionAlone() {
        assertThat(PlaidError.fromWebhook("TRANSACTIONS", "SYNC_UPDATES_AVAILABLE", null)).isNull();
        assertThat(PlaidError.fromWebhook("ITEM", "WEBHOOK_UPDATE_ACKNOWLEDGED", null)).isNull();
        assertThat(PlaidError.fromWebhook(null, "ERROR", null)).isNull();
    }
}
