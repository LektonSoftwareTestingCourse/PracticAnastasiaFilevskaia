package com.processing.controller;

import com.processing.common.dto.authorization.AuthorizationRequest;
import com.processing.common.dto.authorization.AuthorizationResponse;
import com.processing.service.RouteService;
import com.processing.service.SwitchTestData;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RouteControllerTest {

    @Mock
    private RouteService routeService;

    @ParameterizedTest(name = "pan=''{0}''")
    @NullAndEmptySource
    @ValueSource(strings = {"4000001", "4000001234567890"})
    void shouldReturnOkWithRouteServiceResponseForAnyPan(String pan) {
        // Arrange
        AuthorizationRequest request = SwitchTestData.requestWithPan(pan);
        AuthorizationResponse expected = SwitchTestData.approvedResponse();
        when(routeService.route(request)).thenReturn(expected);
        RouteController controller = new RouteController(routeService);

        // Act
        ResponseEntity<AuthorizationResponse> response = controller.routeTransaction(request);

        // Assert
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isEqualTo(expected);
    }
}
