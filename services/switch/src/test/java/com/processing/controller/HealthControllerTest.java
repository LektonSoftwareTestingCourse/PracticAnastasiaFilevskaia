package com.processing.controller;

import com.processing.dto.HealthResponse;
import com.processing.service.AuthorizationClient;
import com.processing.service.SwitchTestData;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class HealthControllerTest {

    @Mock
    private AuthorizationClient authorizationClient;

    @ParameterizedTest(name = "authorization={0}")
    @ValueSource(strings = {"ok", "down"})
    void shouldReportSwitchOkAndAuthorizationDependencyState(String authorizationState) {
        // Arrange
        when(authorizationClient.checkHealth()).thenReturn(authorizationState);
        HealthController controller = new HealthController(SwitchTestData.properties(), authorizationClient);

        // Act
        ResponseEntity<HealthResponse> response = controller.health();

        // Assert
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        HealthResponse body = response.getBody();
        assertThat(body).isNotNull();
        assertThat(body.status()).isEqualTo("ok");
        assertThat(body.service()).isEqualTo("switch");
        assertThat(body.version()).isEqualTo("1.0.0-test");
        assertThat(body.dependencies()).containsEntry("authorization", authorizationState);
    }
}
