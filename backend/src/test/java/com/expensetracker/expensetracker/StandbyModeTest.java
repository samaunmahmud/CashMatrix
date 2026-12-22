package com.expensetracker.expensetracker;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Running without the real database: the demo opens, and nobody can make an account that would be lost. */
@SpringBootTest(properties = {"app.standby=true", "spring.datasource.url=jdbc:h2:mem:standby-test;MODE=PostgreSQL;DB_CLOSE_DELAY=-1",
        "spring.datasource.driver-class-name=org.h2.Driver", "spring.datasource.username=sa", "spring.datasource.password=",
        "spring.flyway.enabled=false", "spring.jpa.hibernate.ddl-auto=create-drop"})
@AutoConfigureMockMvc
class StandbyModeTest {

    private static final String LOGIN = "{\"email\":\"user@example.com\",\"password\":\"long-enough-1\",\"fullName\":\"Test User\"}";

    @Autowired MockMvc mvc;

    @Test
    void theDemoStillOpens() throws Exception {
        mvc.perform(post("/api/auth/demo")).andExpect(status().isOk()).andExpect(jsonPath("$.demo").value(true));
    }

    @Test
    void signUpsAndLoginsAreTurnedAwayWithAReason() throws Exception {
        for (String path : new String[]{"/api/auth/signup", "/api/auth/login"}) {
            mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(LOGIN))
                    .andExpect(status().isServiceUnavailable())
                    .andExpect(jsonPath("$.error").value(containsString("try the demo")));
        }
        mvc.perform(post("/api/auth/passkey/start")).andExpect(status().isServiceUnavailable());
    }
}
