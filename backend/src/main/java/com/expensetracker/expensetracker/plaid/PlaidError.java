package com.expensetracker.expensetracker.plaid;

import java.util.Map;
import java.util.Set;

/**
 * What the provider's error and webhook codes actually mean for a connection.
 *
 * <p>Collapsing every failure into one exception, which is what this app did before, makes a
 * changed password indistinguishable from a dropped packet. The first needs the user; the second
 * needs a retry and no mention. Telling them apart is the whole job of this class.
 *
 * <p>Pure: no Spring, no network.
 */
public final class PlaidError {

    private PlaidError() {
    }

    /** What the app should do about a code. */
    public enum Kind {
        /** Nothing is wrong with the connection. */
        NONE,
        /** The user has to sign in again. Nothing retries its way out of this. */
        NEEDS_REAUTH,
        /**
         * Still working, but on a timer: the bank has warned that permission is about to lapse.
         * The same fix as {@link #NEEDS_REAUTH}, asked while it is still a chore rather than a
         * failure — which is the one chance the app gets to avoid the gap entirely.
         */
        EXPIRING_SOON,
        /** The connection is over. Re-authenticating will not bring it back. */
        ENDED,
        /** The provider's fault or the network's. Retry later and say nothing. */
        TRANSIENT,
        /** Our fault: a bad token, a missing field. Log it loudly; never show the user. */
        OURS,
        /** A code this app has not seen. Treated as transient, and recorded so it can be looked at. */
        UNKNOWN
    }

    /** Codes that mean the connection has already stopped and the user must re-authorise. */
    private static final Set<String> REAUTH = Set.of(
            "ITEM_LOGIN_REQUIRED",
            "ITEM_LOCKED",
            "INVALID_CREDENTIALS",
            "INVALID_MFA",
            "INSUFFICIENT_CREDENTIALS",
            "ITEM_CONCURRENTLY_DELETED");

    /**
     * Codes that warn the connection is about to stop, but have not stopped it.
     *
     * <p>The provider calls these warnings rather than errors, and the distinction is the point:
     * a user asked to renew a connection that still works is doing a small chore, while a user
     * asked to fix one that already broke is being told the app failed them. Folding these in with
     * the hard errors would throw away the only warning anybody gets.
     */
    private static final Set<String> EXPIRING_SOON = Set.of(
            "PENDING_EXPIRATION",
            "PENDING_DISCONNECT");

    /** Codes that mean the connection is over for good because access was taken away. */
    private static final Set<String> ENDED = Set.of(
            "ACCESS_NOT_GRANTED",
            "USER_PERMISSION_REVOKED",
            "USER_ACCOUNT_REVOKED");

    /**
     * Codes that mean this bank was never going to work here, which is a different sentence from
     * "access was withdrawn" and must not be told to the user as one.
     */
    private static final Set<String> UNSUPPORTED = Set.of(
            "ITEM_NOT_SUPPORTED",
            "NO_ACCOUNTS",
            "PRODUCTS_NOT_SUPPORTED");

    /** Codes worth retrying, quietly. */
    private static final Set<String> TRANSIENT = Set.of(
            "INTERNAL_SERVER_ERROR",
            "PLANNED_MAINTENANCE",
            "INSTITUTION_DOWN",
            "INSTITUTION_NOT_RESPONDING",
            "INSTITUTION_NO_LONGER_SUPPORTED",
            "RATE_LIMIT",
            "RATE_LIMIT_EXCEEDED",
            "PRODUCT_NOT_READY",
            "ITEM_PRODUCT_NOT_READY");

    /** Codes that mean this app got something wrong. The user should never hear about these. */
    private static final Set<String> OURS = Set.of(
            "INVALID_ACCESS_TOKEN",
            "INVALID_PUBLIC_TOKEN",
            "INVALID_API_KEYS",
            "MISSING_FIELDS",
            "UNKNOWN_FIELDS",
            "INVALID_FIELD",
            "INVALID_BODY",
            "INVALID_HEADERS",
            "NOT_FOUND",
            "SANDBOX_PRODUCT_NOT_ENABLED");

    /** Reads a code. A null or blank code means nothing is wrong. */
    public static Kind classify(String errorCode) {
        if (errorCode == null || errorCode.isBlank()) {
            return Kind.NONE;
        }
        String code = errorCode.trim().toUpperCase(java.util.Locale.ROOT);
        if (REAUTH.contains(code)) {
            return Kind.NEEDS_REAUTH;
        }
        if (EXPIRING_SOON.contains(code)) {
            return Kind.EXPIRING_SOON;
        }
        if (ENDED.contains(code) || UNSUPPORTED.contains(code)) {
            return Kind.ENDED;
        }
        if (TRANSIENT.contains(code)) {
            return Kind.TRANSIENT;
        }
        if (OURS.contains(code)) {
            return Kind.OURS;
        }
        return Kind.UNKNOWN;
    }

    /** True when the bank simply cannot be used here, rather than access having been withdrawn. */
    public static boolean unsupported(String errorCode) {
        return errorCode != null && UNSUPPORTED.contains(errorCode.trim().toUpperCase(java.util.Locale.ROOT));
    }

    /** True when the app should keep trying on its own rather than asking the user for anything. */
    public static boolean worthRetrying(String errorCode) {
        Kind kind = classify(errorCode);
        return kind == Kind.TRANSIENT || kind == Kind.UNKNOWN;
    }

    /**
     * The error code inside a provider response body, or null if there is not one.
     *
     * <p>The body is whatever the HTTP client parsed, so everything here is defensive: a failure
     * to read an error must not become a second, more confusing failure.
     */
    public static String codeOf(Object body) {
        if (!(body instanceof Map<?, ?> map)) {
            return null;
        }
        Object code = map.get("error_code");
        return code instanceof String text && !text.isBlank() ? text : null;
    }

    /**
     * What a webhook means for the stored error code.
     *
     * @return the code to store, an empty string to clear the stored error, or null to leave it alone
     */
    public static String fromWebhook(String webhookType, String webhookCode, String errorCode) {
        if (!"ITEM".equalsIgnoreCase(webhookType)) {
            return null;
        }
        return switch (webhookCode == null ? "" : webhookCode.toUpperCase(java.util.Locale.ROOT)) {
            // The item healed on its own, without the user doing anything.
            case "LOGIN_REPAIRED" -> "";
            case "ERROR" -> errorCode == null || errorCode.isBlank() ? "ITEM_LOGIN_REQUIRED" : errorCode;
            case "PENDING_EXPIRATION" -> "PENDING_EXPIRATION";
            case "PENDING_DISCONNECT" -> "PENDING_DISCONNECT";
            case "USER_PERMISSION_REVOKED", "USER_ACCOUNT_REVOKED" -> "USER_PERMISSION_REVOKED";
            default -> null;
        };
    }
}
