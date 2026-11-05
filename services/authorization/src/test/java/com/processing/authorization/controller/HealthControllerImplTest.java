package com.processing.authorization.controller;

import com.processing.authorization.dto.HealthResponse;
import com.processing.authorization.services.HealthServiceImpl;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.ResponseEntity;

import java.util.Map;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.params.provider.Arguments.arguments;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class HealthControllerImplTest {

    @Mock
    private HealthServiceImpl healthService;

    static Stream<Arguments> dependencyStates() {
        return Stream.of(
                arguments(Map.of("card-management", "ok"), 200, "ok"),
                arguments(Map.of("card-management", "OK"), 200, "ok"),
                arguments(Map.<String, String>of(), 200, "ok"),
                arguments(Map.of("card-management", "down"), 503, "degraded"),
                arguments(Map.of("card-management", "unknown"), 503, "degraded"));
    }

    @ParameterizedTest(name = "{0} -> HTTP {1}")
    @MethodSource("dependencyStates")
    void shouldReportOkOnlyWhenAllDependenciesAreOk(
            Map<String, String> checks, int expectedStatus, String expectedState) {
        // Arrange
        when(healthService.healthCheckAllServices()).thenReturn(checks);
        HealthControllerImpl controller = new HealthControllerImpl(healthService);

        // Act
        ResponseEntity<HealthResponse> response = controller.health();

        // Assert
        assertThat(response.getStatusCode().value()).isEqualTo(expectedStatus);
        assertThat(response.getBody().status()).isEqualTo(expectedState);
        assertThat(response.getBody().service()).isEqualTo("authorization");
        assertThat(response.getBody().dependencies()).isEqualTo(checks);
    }
}
