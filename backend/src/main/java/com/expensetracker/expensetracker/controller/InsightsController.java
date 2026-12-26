package com.expensetracker.expensetracker.controller;

import com.expensetracker.expensetracker.dto.BalanceForecast;
import com.expensetracker.expensetracker.dto.MonthlySummary;
import com.expensetracker.expensetracker.dto.SpendingChanges;
import com.expensetracker.expensetracker.dto.SpendingInsights;
import com.expensetracker.expensetracker.security.UserPrincipal;
import com.expensetracker.expensetracker.service.BalanceForecastService;
import com.expensetracker.expensetracker.service.MonthlySummaryService;
import com.expensetracker.expensetracker.service.SpendingChangeService;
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
    private final SpendingChangeService changeService;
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
     * Why spending changed between a month (yyyy-MM, default the one in progress) and the month before it:
     * how much of each category's change was paying more often, and how much was each payment costing more.
     */
    @GetMapping("/changes")
    public SpendingChanges changes(
            @RequestParam(required = false) @DateTimeFormat(pattern = "yyyy-MM") YearMonth month,
            @AuthenticationPrincipal UserPrincipal principal) {
        return changeService.changes(principal.getUser(), month);
    }

    /** A look back at one month (yyyy-MM, default last month). */
    @GetMapping("/summary")
    public MonthlySummary summary(
            @RequestParam(required = false) @DateTimeFormat(pattern = "yyyy-MM") YearMonth month,
            @AuthenticationPrincipal UserPrincipal principal) {
        return summaryService.summary(principal.getUser(), month != null ? month : YearMonth.now(clock).minusMonths(1));
    }
}
