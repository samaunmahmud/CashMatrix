package com.expensetracker.expensetracker.controller;

import com.expensetracker.expensetracker.model.User;
import com.expensetracker.expensetracker.security.UserPrincipal;
import com.expensetracker.expensetracker.service.Camt053Parser;
import com.expensetracker.expensetracker.service.StatementImportService;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.util.List;

/** Importing a bank statement for an account that is not connected through Plaid. */
@RestController
@RequestMapping("/api/statements")
public class StatementController {

    private final StatementImportService statements;

    public StatementController(StatementImportService statements) {
        this.statements = statements;
    }

    /** One camt.053 file: every statement in it is imported into its own account. */
    @PostMapping(value = "/camt053", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public List<StatementImportService.Result> importCamt053(@AuthenticationPrincipal UserPrincipal principal,
                                                             @RequestParam("file") MultipartFile file) {
        User user = principal.getUser();
        if (file.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose a statement file to import.");
        }
        if (file.getSize() > Camt053Parser.MAX_BYTES) {
            throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE,
                    "That file is larger than a bank statement should be (the limit is 8 MB).");
        }
        try (var xml = file.getInputStream()) {
            return statements.importCamt053(user, xml);
        } catch (Camt053Parser.NotAStatementException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage());
        } catch (IOException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "That file could not be read.");
        }
    }
}
