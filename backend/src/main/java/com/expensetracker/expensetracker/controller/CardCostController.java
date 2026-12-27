package com.expensetracker.expensetracker.controller;

import com.expensetracker.expensetracker.dto.CardCostReport;
import com.expensetracker.expensetracker.security.UserPrincipal;
import com.expensetracker.expensetracker.service.cards.CardCostService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.List;

/** What each credit card costs to have, and where its payments really go. Reads only; nothing is kept. */
@RestController
@RequestMapping("/api/cards")
@RequiredArgsConstructor
public class CardCostController {

    private final CardCostService cards;

    @GetMapping("/cost")
    public List<CardCostReport> all(@AuthenticationPrincipal UserPrincipal principal) {
        return cards.all(principal.getUser());
    }

    /**
     * One card, with anything the user knows from their statement.
     *
     * @param rate    the yearly interest rate in per cent; worked out from the interest charged when left out
     * @param percent the share of the balance in the minimum payment, on top of the interest
     * @param minimum the least the minimum payment can be, in pounds
     * @param payment a monthly payment to try, in pounds
     */
    @GetMapping("/{accountId}/cost")
    public CardCostReport one(@AuthenticationPrincipal UserPrincipal principal, @PathVariable Long accountId,
                              @RequestParam(required = false) BigDecimal rate,
                              @RequestParam(required = false) BigDecimal percent,
                              @RequestParam(required = false) BigDecimal minimum,
                              @RequestParam(required = false) BigDecimal payment) {
        return cards.one(principal.getUser(), accountId, new CardCostService.Asked(rate, percent, minimum, payment));
    }
}
