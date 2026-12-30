package com.expensetracker.expensetracker;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The claim check over HTTP: who may call it, and what it refuses. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(FixedClockTestConfig.class)
class ScamClaimApiTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;

    String token;

    @BeforeEach
    void signUpFreshUser() throws Exception {
        token = signUp();
    }

    @Test
    void checkAnswersWithTheDeadlineAndWhatTheBankOwes() throws Exception {
        JsonNode answer = check(request("2026-09-01", "4200", "UK_BANK_TRANSFER"));

        assertThat(answer.get("covered").asBoolean()).isTrue();
        assertThat(answer.get("blockers")).isEmpty();
        assertThat(answer.get("claimDeadline").asText()).isEqualTo("2027-10-01");
        assertThat(answer.get("inTime").asBoolean()).isTrue();
        assertThat(answer.get("maximumPayout").decimalValue()).isEqualByComparingTo("4100");
        // Today is Sunday 20 September 2026, so five working days lands on the Friday.
        assertThat(answer.get("reimburseBy").asText()).isEqualTo("2026-09-25");
        assertThat(answer.get("checkedOn").asText()).isEqualTo(FixedClockTestConfig.TODAY);
    }

    @Test
    void aCardPaymentIsTurnedAwayWithSomewhereElseToGo() throws Exception {
        JsonNode answer = check(request("2026-09-01", "300", "CARD"));

        assertThat(answer.get("covered").asBoolean()).isFalse();
        assertThat(answer.get("blockers").get(0).get("code").asText()).isEqualTo("rail-card");
        assertThat(answer.get("blockers").get(0).get("reason").asText()).contains("chargeback");
        assertThat(answer.get("blockers").get(0).get("source").asText()).isNotBlank();
    }

    @Test
    void aPaymentOutOfTimeSaysSoRatherThanGoingQuiet() throws Exception {
        JsonNode answer = check(request("2025-01-01", "900", "UK_BANK_TRANSFER"));

        assertThat(answer.get("inTime").asBoolean()).isFalse();
        assertThat(answer.get("daysLeftToClaim").asLong()).isNegative();
        assertThat(codes(answer)).contains("out-of-time");
    }

    @Test
    void checkRefusesAnAmountThatIsNotMoney() throws Exception {
        mvc.perform(auth(post("/api/scam-claim/check"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(request("2026-09-01", "0", "UK_BANK_TRANSFER"))))
                .andExpect(status().isBadRequest());
    }

    @Test
    void checkRefusesAPaymentWithNoDate() throws Exception {
        Map<String, Object> body = request("2026-09-01", "100", "UK_BANK_TRANSFER");
        body.put("paymentDates", List.of());
        mvc.perform(auth(post("/api/scam-claim/check"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(body)))
                .andExpect(status().isBadRequest());
    }

    @Test
    void checkRefusesARailItDoesNotRecognise() throws Exception {
        Map<String, Object> body = request("2026-09-01", "100", "CARRIER_PIGEON");
        mvc.perform(auth(post("/api/scam-claim/check"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(body)))
                .andExpect(status().isBadRequest());
    }

    @Test
    void bothEndpointsNeedSigningIn() throws Exception {
        mvc.perform(get("/api/scam-claim/candidates")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/scam-claim/check")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(request("2026-09-01", "100", "UK_BANK_TRANSFER"))))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void aFreshAccountHasNothingToReview() throws Exception {
        JsonNode candidates = read(mvc.perform(auth(get("/api/scam-claim/candidates")))
                .andExpect(status().isOk()).andReturn());
        assertThat(candidates).isEmpty();
    }

    @Test
    void theDemoAccountCanRunACheckBecauseItChangesNothing() throws Exception {
        MvcResult demo = mvc.perform(post("/api/auth/demo")).andExpect(status().isOk()).andReturn();
        String demoToken = read(demo).get("token").asText();

        JsonNode answer = read(mvc.perform(post("/api/scam-claim/check")
                        .header("Authorization", "Bearer " + demoToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(request("2026-09-01", "4200", "UK_BANK_TRANSFER"))))
                .andExpect(status().isOk()).andReturn());

        assertThat(answer.get("covered").asBoolean()).isTrue();
    }

    @Test
    void theDemoAccountSeesItsOwnTransfersToReview() throws Exception {
        MvcResult demo = mvc.perform(post("/api/auth/demo")).andExpect(status().isOk()).andReturn();
        String demoToken = read(demo).get("token").asText();

        JsonNode candidates = read(mvc.perform(get("/api/scam-claim/candidates")
                        .header("Authorization", "Bearer " + demoToken))
                .andExpect(status().isOk()).andReturn());

        assertThat(candidates).isNotEmpty();
        // Soonest deadline first, so whatever is about to run out is at the top.
        for (int i = 1; i < candidates.size(); i++) {
            assertThat(candidates.get(i).get("daysLeftToClaim").asLong())
                    .isGreaterThanOrEqualTo(candidates.get(i - 1).get("daysLeftToClaim").asLong());
        }
        JsonNode first = candidates.get(0);
        assertThat(first.get("reason").asText()).isNotBlank();
        assertThat(first.get("amount").decimalValue()).isPositive();
        assertThat(first.get("claimDeadline").asText()).isNotBlank();
    }

    private List<String> codes(JsonNode answer) {
        return java.util.stream.StreamSupport.stream(answer.get("blockers").spliterator(), false)
                .map(blocker -> blocker.get("code").asText())
                .toList();
    }

    private Map<String, Object> request(String date, String amount, String rail) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("paymentDates", List.of(date));
        body.put("amount", amount);
        body.put("rail", rail);
        body.put("claimant", "INDIVIDUAL");
        body.put("nature", "SCAM");
        body.put("destination", "SOMEONE_ELSE");
        body.put("vulnerable", false);
        body.put("sendingFirmCovered", true);
        return body;
    }

    private JsonNode check(Map<String, Object> body) throws Exception {
        return read(mvc.perform(auth(post("/api/scam-claim/check"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(body)))
                .andExpect(status().isOk()).andReturn());
    }

    private String signUp() throws Exception {
        Map<String, Object> body = Map.of(
                "email", UUID.randomUUID() + "@example.com",
                "password", "password123",
                "fullName", "Test User");
        MvcResult result = mvc.perform(post("/api/auth/signup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(body)))
                .andExpect(status().isOk())
                .andReturn();
        return json.readTree(result.getResponse().getContentAsString()).get("token").asText();
    }

    private MockHttpServletRequestBuilder auth(MockHttpServletRequestBuilder request) {
        return request.header("Authorization", "Bearer " + token);
    }

    private JsonNode read(MvcResult result) throws Exception {
        return json.readTree(result.getResponse().getContentAsString());
    }
}
