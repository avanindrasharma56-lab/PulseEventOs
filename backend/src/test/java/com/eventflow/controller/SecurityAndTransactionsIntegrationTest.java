package com.eventflow.controller;

import com.eventflow.entity.User;
import com.eventflow.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class SecurityAndTransactionsIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Test
    void corsShouldAllowConfiguredOriginAndRejectDisallowedOrigin() throws Exception {
        mockMvc.perform(options("/api/events")
                        .header("Origin", "http://localhost:5173")
                        .header("Access-Control-Request-Method", "GET"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", "http://localhost:5173"));

        mockMvc.perform(options("/api/events")
                        .header("Origin", "https://evil-untrusted-site.example")
                        .header("Access-Control-Request-Method", "GET"))
                .andExpect(status().isForbidden());
    }

    @Test
    void unauthenticatedUserShouldReceive401OnProtectedEndpoints() throws Exception {
        mockMvc.perform(get("/api/events/my-events"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @WithMockUser(username = "attendee@example.com", roles = {"ATTENDEE"})
    void attendeeShouldBeForbiddenFromAdminAnalytics() throws Exception {
        mockMvc.perform(get("/api/analytics/admin"))
                .andExpect(status().isForbidden());
    }

    @Test
    void webhookWithMissingOrInvalidSignatureShouldBeRejected() throws Exception {
        mockMvc.perform(post("/api/payments/webhook/stripe")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"payment_intent.succeeded\"}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void transactionShouldRollbackWhenRuntimeExceptionOccurs() {
        String email = "tx-rollback-" + UUID.randomUUID() + "@example.com";
        TransactionTemplate txTemplate = new TransactionTemplate(transactionManager);

        assertThatThrownBy(() -> txTemplate.executeWithoutResult(status -> {
            User user = new User();
            user.setEmail(email);
            user.setPasswordHash("hashed");
            user.setFullName("Rollback User");
            userRepository.save(user);
            throw new IllegalStateException("Simulated transaction failure");
        })).isInstanceOf(IllegalStateException.class);

        assertThat(userRepository.findByEmail(email)).isEmpty();
    }
}
