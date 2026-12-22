package com.expensetracker.expensetracker.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** Turns away sign-ups and logins while the app runs on its standby database, where a new account would be lost. */
@Component
public class AccountsGate {

    public static final String MESSAGE = "Accounts are unavailable right now, but you can still try the demo.";

    private final boolean standby;

    public AccountsGate(@Value("${" + StandbyDatabase.ACTIVE + ":false}") boolean standby) {
        this.standby = standby;
    }

    public void check() {
        if (standby) throw new AccountsUnavailableException();
    }

    public static class AccountsUnavailableException extends RuntimeException {
        public AccountsUnavailableException() {
            super(MESSAGE);
        }
    }
}
