package com.expensetracker.expensetracker.dto;

import com.expensetracker.expensetracker.plaid.ConnectionHealth;
import com.expensetracker.expensetracker.service.ConnectionHealthService;

/**
 * Whether one bank connection is still telling the truth.
 *
 * @param state       HEALTHY, STALE, EXPIRING, BROKEN or ENDED
 * @param action      NOTHING, RECONNECT or CONNECT_AGAIN
 * @param staleHours  how old the newest data from this bank is, or null if none has arrived
 * @param urgent      worth interrupting for, rather than a line on a settings page
 * @param dateStamp   how a figure drawn from this bank should be labelled, or null when it needs
 *                    no label because the data is current
 */
public record ConnectionStatusResponse(Long id, String institutionName, String state, String action,
                                       Long staleHours, boolean urgent, String title, String detail,
                                       String dateStamp) {

    public static ConnectionStatusResponse from(ConnectionHealthService.Status status) {
        ConnectionHealth.Verdict verdict = status.verdict();
        return new ConnectionStatusResponse(status.id(), status.institutionName(),
                verdict.state().name(), verdict.action().name(), verdict.staleHours(), verdict.urgent(),
                verdict.title(), verdict.detail(), ConnectionHealth.dateStamp(verdict));
    }
}
