package com.expensetracker.expensetracker.controller;

import com.expensetracker.expensetracker.dto.BalanceForecast;
import com.expensetracker.expensetracker.dto.TroughForecast;
import com.expensetracker.expensetracker.dto.MonthlySummary;
import com.expensetracker.expensetracker.dto.SpendingInsights;
import com.expensetracker.expensetracker.security.UserPrincipal;
import com.expensetracker.expensetracker.service.BalanceForecastService;
import com.expensetracker.expensetracker.service.trough.TroughService;
import com.expensetracker.expensetracker.service.MonthlySummaryService;
import com.expensetracker.expensetracker.service.SpendingInsightsService;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Clock;
import java.time.YearMonth;

@RestController
@RequestMapping("/api/insights")
@RequiredArgsConstructor
public class InsightsController {

    private final SpendingInsightsService insightsService;
    private final MonthlySummaryService summaryService;
    private final BalanceForecastService balanceService;
    private final TroughService troughService;
    private final Clock clock;

    /** Spending for the last few months (1 to 12, default 6) and this month against last. */
    @GetMapping
    public SpendingInsights insights(
            @RequestParam(defaultValue = "6") int months,
            @AuthenticationPrincipal UserPrincipal principal) {
        return insightsService.insights(principal.getUser(), months);
    }

    /** The current account's balance over the next few weeks and what is safe to spend; 204 without a balance to start from. */
    @GetMapping("/balance")
    public ResponseEntity<BalanceForecast> balance(@AuthenticationPrincipal UserPrincipal principal) {
        return balanceService.forecast(principal.getUser()).map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.noContent().build());
    }

    /**
     * How likely the balance is to go under before payday, and what moving one bill would do;
     * 204 without a balance to start from.
     *
     * <p>The balance forecast draws one line through the average day's spending, which lands near
     * the middle of what might happen. This runs it several thousand times on spending drawn from
     * your own record, so it can say how often the line is beaten rather than only where it lands.
     */
    @GetMapping("/trough")
    public ResponseEntity<TroughForecast> trough(@AuthenticationPrincipal UserPrincipal principal) {
        return troughService.forecast(principal.getUser()).map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.noContent().build());
    }

    /** A look back at one month (yyyy-MM, default last month). */
    @GetMapping("/summary")
    public MonthlySummary summary(
            @RequestParam(required = false) @DateTimeFormat(pattern = "yyyy-MM") YearMonth month,
            @AuthenticationPrincipal UserPrincipal principal) {
        return summaryService.summary(principal.getUser(), month != null ? month : YearMonth.now(clock).minusMonths(1));
    }
}
