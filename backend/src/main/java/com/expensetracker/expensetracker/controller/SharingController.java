package com.expensetracker.expensetracker.controller;

import com.expensetracker.expensetracker.model.Housemate;
import com.expensetracker.expensetracker.security.UserPrincipal;
import com.expensetracker.expensetracker.service.SharingService;
import com.expensetracker.expensetracker.service.SharingService.Balance;
import com.expensetracker.expensetracker.service.SharingService.Share;
import jakarta.validation.constraints.NotEmpty;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * Splitting a bill with the people you live with, and keeping track of who owes what.
 *
 * <p>Nothing here messages anybody or asks them for money. It keeps a record the user can read out
 * when they next talk, which is how splitting the shopping actually works.
 */
@RestController
@RequestMapping("/api/sharing")
@RequiredArgsConstructor
public class SharingController {

    private final SharingService sharing;

    /** @param shares how much of the bill belongs to each person, by name */
    public record SplitRequest(Map<String, BigDecimal> shares, @NotEmpty List<String> evenlyWith) {
    }

    public record SettleRequest(BigDecimal amount, LocalDate on, String note) {
    }

    /** Who owes what, worst first. */
    @GetMapping("/balances")
    public List<Balance> balances(@AuthenticationPrincipal UserPrincipal principal) {
        return sharing.balances(principal.getUser());
    }

    @GetMapping("/people")
    public List<Map<String, Object>> people(@AuthenticationPrincipal UserPrincipal principal) {
        return sharing.people(principal.getUser()).stream()
                .map(person -> Map.<String, Object>of("id", person.getId(), "name", person.getName()))
                .toList();
    }

    /**
     * Splits a transaction. Give either named amounts, or a list of people to split it evenly
     * between — evenly includes the user, so a £30 bill three ways leaves them £10.
     */
    @PostMapping("/transactions/{id}/split")
    public List<Share> split(@AuthenticationPrincipal UserPrincipal principal,
                             @PathVariable Long id,
                             @RequestBody SplitRequest request) {
        if (request.evenlyWith() != null && !request.evenlyWith().isEmpty()) {
            return sharing.splitEvenly(principal.getUser(), id, request.evenlyWith());
        }
        return sharing.split(principal.getUser(), id,
                request.shares() == null ? Map.of() : request.shares());
    }

    @DeleteMapping("/transactions/{id}/split")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void unsplit(@AuthenticationPrincipal UserPrincipal principal, @PathVariable Long id) {
        sharing.unsplit(principal.getUser(), id);
    }

    /** Records money handed over: positive when they paid you, negative when you paid them. */
    @PostMapping("/people/{id}/settle")
    public Balance settle(@AuthenticationPrincipal UserPrincipal principal,
                          @PathVariable Long id,
                          @RequestBody SettleRequest request) {
        sharing.settle(principal.getUser(), id, request.amount(), request.on(), request.note());
        return sharing.balances(principal.getUser()).stream()
                .filter(balance -> balance.housemateId().equals(id))
                .findFirst()
                .orElseThrow();
    }

    @PostMapping("/people")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Object> addPerson(@AuthenticationPrincipal UserPrincipal principal,
                                         @RequestBody Map<String, String> body) {
        Housemate person = sharing.addPerson(principal.getUser(), body.get("name"));
        return Map.of("id", person.getId(), "name", person.getName());
    }
}
