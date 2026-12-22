package com.expensetracker.expensetracker;

import com.expensetracker.expensetracker.config.StandbyDatabase;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
public class ExpenseTrackerApplication {

    public static void main(String[] args) {
        StandbyDatabase.applyFrom(System.getenv());
        SpringApplication.run(ExpenseTrackerApplication.class, args);
    }

}
