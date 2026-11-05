package com.processing.authorization.services;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class HealthServiceImplTest {

    private static final String SERVICE_URL = "http://card-management:8081";
    private static final String HEALTH_URL = SERVICE_URL + "/health";

    private MockRestServiceServer server;
    private HealthServiceImpl healthService;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        healthService = new HealthServiceImpl(builder.build());
        ReflectionTestUtils.setField(healthService, "toHealthCheck", List.of(SERVICE_URL));
    }

    @Test
    void shouldReportServiceNameAndStatusFromHealthResponse() {
        // Arrange
        server.expect(requestTo(HEALTH_URL))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess(
                        "{\"status\":\"ok\",\"service\":\"card-management\"}", MediaType.APPLICATION_JSON));

        // Act
        Map<String, String> result = healthService.healthCheckAllServices();

        // Assert
        assertThat(result).containsExactly(Map.entry("card-management", "ok"));
    }

    @Test
    void shouldReportUnknownStatusAndUrlAsNameWhenResponseHasNoUsefulFields() {
        // Arrange
        server.expect(requestTo(HEALTH_URL))
                .andRespond(withSuccess("{\"status\":1}", MediaType.APPLICATION_JSON));

        // Act
        Map<String, String> result = healthService.healthCheckAllServices();

        // Assert
        assertThat(result).containsExactly(Map.entry(SERVICE_URL, "unknown"));
    }

    @Test
    void shouldReportUnknownWhenHealthBodyIsNull() {
        // Arrange
        server.expect(requestTo(HEALTH_URL))
                .andRespond(withSuccess("null", MediaType.APPLICATION_JSON));

        // Act
        Map<String, String> result = healthService.healthCheckAllServices();

        // Assert
        assertThat(result).containsExactly(Map.entry(SERVICE_URL, "unknown"));
    }

    @Test
    void shouldReportDownWhenServiceAnswersWithErrorStatus() {
        // Arrange
        server.expect(requestTo(HEALTH_URL)).andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));

        // Act
        Map<String, String> result = healthService.healthCheckAllServices();

        // Assert
        assertThat(result).containsExactly(Map.entry(SERVICE_URL, "down"));
    }
}
