package com.processing.service;

import com.processing.common.dto.authorization.AuthorizationResponse;
import com.processing.common.dto.authorization.RollbackResponse;
import com.processing.config.CircuitBreakerFactory;
import com.processing.config.RetryFactory;
import com.processing.config.SwitchProperties;
import com.processing.exception.AuthorizationException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.ExpectedCount;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.io.IOException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class AuthorizationClientTest {

    private static final String AUTHORIZE_URL = "http://authorization/api/internal/authorize";
    private static final String ROLLBACK_URL = "http://authorization/api/internal/rollback";
    private static final String HEALTH_URL = "http://authorization/health";

    private static final String APPROVED_JSON =
            "{\"mti\":\"0110\",\"stan\":\"000001\",\"rrn\":\"123456789012\",\"authCode\":\"AUTH01\","
                    + "\"responseCode\":\"00\",\"status\":\"APPROVED\",\"processingTimeMs\":15}";
    private static final String DECLINED_JSON =
            "{\"mti\":\"0110\",\"stan\":\"000001\",\"responseCode\":\"05\",\"status\":\"DECLINED\","
                    + "\"declineReason\":\"CARD_BLOCKED\",\"processingTimeMs\":12}";
    private static final String ROLLBACK_APPROVED_JSON =
            "{\"rrn\":\"123456789012\",\"responseCode\":\"00\",\"status\":\"APPROVED\",\"processingTimeMs\":5}";
    private static final String ROLLBACK_DECLINED_JSON =
            "{\"rrn\":\"123456789012\",\"responseCode\":\"14\",\"status\":\"DECLINED\","
                    + "\"declineReason\":\"TRANSACTION_NOT_FOUND\",\"processingTimeMs\":5}";
    private static final String UNKNOWN_STATUS_JSON = "{\"status\":\"UNKNOWN\"}";

    private MockRestServiceServer server;
    private CircuitBreaker circuitBreaker;
    private AuthorizationClient client;

    @BeforeEach
    void setUp() {
        SwitchProperties properties = SwitchTestData.properties();
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        circuitBreaker = CircuitBreakerFactory.authorizationCircuitBreaker(properties);
        client = new AuthorizationClient(
                properties, builder.build(), RetryFactory.authorizationRetry(properties), circuitBreaker);
    }

    // ---------- authorize ----------

    @Test
    void shouldReturnApprovedResponseWhenAuthorizationApproves() {
        // Arrange
        server.expect(requestTo(AUTHORIZE_URL))
                .andExpect(method(HttpMethod.POST))
                .andExpect(jsonPath("$.pan").value(SwitchTestData.PAN))
                .andRespond(withSuccess(APPROVED_JSON, MediaType.APPLICATION_JSON));

        // Act
        AuthorizationResponse response = client.authorize(SwitchTestData.request());

        // Assert
        assertThat(response.status()).isEqualTo("APPROVED");
        assertThat(response.rrn()).isEqualTo("123456789012");
        server.verify();
    }

    @Test
    void shouldReturnDeclinedResponseWhenAuthorizationAnswersWithErrorStatusAndDeclinedBody() {
        // Arrange
        server.expect(requestTo(AUTHORIZE_URL))
                .andRespond(withStatus(HttpStatus.FORBIDDEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body(DECLINED_JSON));

        // Act
        AuthorizationResponse response = client.authorize(SwitchTestData.request());

        // Assert
        assertThat(response.status()).isEqualTo("DECLINED");
        assertThat(response.declineReason()).isEqualTo("CARD_BLOCKED");
        server.verify();
    }

    @ParameterizedTest(name = "body={0}")
    @ValueSource(strings = {UNKNOWN_STATUS_JSON, "null"})
    void shouldFailAfterThreeAttemptsWhenAuthorizationBodyIsInvalid(String body) {
        // Arrange
        server.expect(ExpectedCount.times(3), requestTo(AUTHORIZE_URL))
                .andRespond(withSuccess(body, MediaType.APPLICATION_JSON));

        // Act + Assert
        assertThatThrownBy(() -> client.authorize(SwitchTestData.request()))
                .isInstanceOf(AuthorizationException.class)
                .hasMessageContaining("after 3 attempts")
                .hasMessageContaining("Invalid response from Authorization");
        server.verify();
    }

    @Test
    void shouldFailWithConnectionErrorWhenAuthorizationIsUnreachable() {
        // Arrange
        server.expect(ExpectedCount.times(3), requestTo(AUTHORIZE_URL)).andRespond(request -> {
            throw new IOException("connection refused");
        });

        // Act + Assert
        assertThatThrownBy(() -> client.authorize(SwitchTestData.request()))
                .isInstanceOf(AuthorizationException.class)
                .hasMessageContaining("connection refused");
        server.verify();
    }

    @Test
    void shouldReturnResponseWhenFirstAttemptFailsAndSecondSucceeds() {
        // Arrange
        server.expect(requestTo(AUTHORIZE_URL)).andRespond(withServerError());
        server.expect(requestTo(AUTHORIZE_URL))
                .andRespond(withSuccess(APPROVED_JSON, MediaType.APPLICATION_JSON));

        // Act
        AuthorizationResponse response = client.authorize(SwitchTestData.request());

        // Assert
        assertThat(response.status()).isEqualTo("APPROVED");
        server.verify();
    }

    @Test
    void shouldFailFastWithoutCallingAuthorizationWhenCircuitBreakerIsOpen() {
        // Arrange
        circuitBreaker.transitionToOpenState();

        // Act + Assert
        assertThatThrownBy(() -> client.authorize(SwitchTestData.request()))
                .isInstanceOf(AuthorizationException.class)
                .hasMessageContaining("Circuit breaker open");
        server.verify();
    }

    // ---------- rollback ----------

    @Test
    void shouldReturnApprovedRollbackWhenAuthorizationRollsBack() {
        // Arrange
        server.expect(requestTo(ROLLBACK_URL))
                .andExpect(method(HttpMethod.POST))
                .andExpect(jsonPath("$.rrn").value("123456789012"))
                .andExpect(jsonPath("$.pan").value(SwitchTestData.PAN))
                .andRespond(withSuccess(ROLLBACK_APPROVED_JSON, MediaType.APPLICATION_JSON));

        // Act
        RollbackResponse response = client.rollback(SwitchTestData.request(), "123456789012");

        // Assert
        assertThat(response.status()).isEqualTo("APPROVED");
        server.verify();
    }

    @Test
    void shouldReturnDeclinedRollbackWhenAuthorizationAnswersWithErrorStatusAndDeclinedBody() {
        // Arrange
        server.expect(requestTo(ROLLBACK_URL))
                .andRespond(withStatus(HttpStatus.NOT_FOUND)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body(ROLLBACK_DECLINED_JSON));

        // Act
        RollbackResponse response = client.rollback(SwitchTestData.request(), "123456789012");

        // Assert
        assertThat(response.status()).isEqualTo("DECLINED");
        assertThat(response.responseCode()).isEqualTo("14");
    }

    @ParameterizedTest(name = "body={0}")
    @ValueSource(strings = {UNKNOWN_STATUS_JSON, "null"})
    void shouldReturnNullWhenRollbackBodyIsInvalid(String body) {
        // Arrange
        server.expect(requestTo(ROLLBACK_URL))
                .andRespond(withSuccess(body, MediaType.APPLICATION_JSON));

        // Act
        RollbackResponse response = client.rollback(SwitchTestData.request(), "123456789012");

        // Assert
        assertThat(response).isNull();
    }

    @Test
    void shouldReturnNullWhenAuthorizationIsUnreachableDuringRollback() {
        // Arrange
        server.expect(requestTo(ROLLBACK_URL)).andRespond(request -> {
            throw new IOException("connection refused");
        });

        // Act
        RollbackResponse response = client.rollback(SwitchTestData.request(), "123456789012");

        // Assert
        assertThat(response).isNull();
    }

    // ---------- health ----------

    @Test
    void shouldReportOkWhenAuthorizationHealthEndpointAnswers() {
        // Arrange
        server.expect(requestTo(HEALTH_URL))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess());

        // Act
        String health = client.checkHealth();

        // Assert
        assertThat(health).isEqualTo("ok");
    }

    @Test
    void shouldReportDownWhenAuthorizationHealthEndpointFails() {
        // Arrange
        server.expect(requestTo(HEALTH_URL)).andRespond(withServerError());

        // Act
        String health = client.checkHealth();

        // Assert
        assertThat(health).isEqualTo("down");
    }
}
