package com.processing.authorization.controller;

import com.processing.authorization.services.AuthServiceImpl;
import com.processing.authorization.services.AuthTestData;
import com.processing.common.dto.authorization.AuthorizationRequest;
import com.processing.common.dto.authorization.AuthorizationResponse;
import com.processing.common.dto.authorization.RollbackRequest;
import com.processing.common.dto.authorization.RollbackResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.ResponseEntity;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AuthControllerImplTest {

    @Mock
    private AuthServiceImpl authService;

    private AuthControllerImpl controller;

    @BeforeEach
    void setUp() {
        controller = new AuthControllerImpl(authService);
    }

    // ---------- authorize ----------

    @Test
    void shouldAnswerOkWhenAuthorizationIsApproved() {
        // Arrange
        AuthorizationRequest request = AuthTestData.validRequest();
        AuthorizationResponse approved =
                AuthorizationResponse.approved(request, AuthTestData.RRN, "AUTH01", Instant.now());
        when(authService.authorize(any(), any())).thenReturn(approved);

        // Act
        ResponseEntity<AuthorizationResponse> response = controller.authorize(request);

        // Assert
        assertThat(response.getStatusCode().value()).isEqualTo(200);
        assertThat(response.getBody()).isEqualTo(approved);
    }

    @ParameterizedTest(name = "decline {0} -> HTTP {1}")
    @CsvSource({
            "CARD_NOT_FOUND,       404",
            "SERVICE_UNAVAILABLE,  503",
            "RESERVATION_FAILED,   503",
            "INSUFFICIENT_FUNDS,   422",
            "CARD_EXPIRED,         403",
            "CARD_BLOCKED,         403",
            "CARD_INACTIVE,        403",
            "EXCEEDS_AMOUNT_LIMIT, 400",
            "UNKNOWN_REASON,       400",
            "DB_UNAVAILABLE,       400"
    })
    void shouldMapDeclineReasonToHttpStatusWhenAuthorizationIsDeclined(String reason, int expectedStatus) {
        // Arrange
        AuthorizationRequest request = AuthTestData.validRequest();
        AuthorizationResponse declined = AuthorizationResponse.declined(request, reason, "05", Instant.now());
        when(authService.authorize(any(), any())).thenReturn(declined);

        // Act
        ResponseEntity<AuthorizationResponse> response = controller.authorize(request);

        // Assert
        assertThat(response.getStatusCode().value()).isEqualTo(expectedStatus);
        assertThat(response.getBody().declineReason()).isEqualTo(reason);
    }

    // ---------- rollback ----------

    @Test
    void shouldAnswerOkWhenRollbackIsApproved() {
        // Arrange
        RollbackRequest request = AuthTestData.rollbackRequest();
        RollbackResponse approved = RollbackResponse.approved(request, Instant.now());
        when(authService.rollback(any(), any())).thenReturn(approved);

        // Act
        ResponseEntity<RollbackResponse> response = controller.rollback(request);

        // Assert
        assertThat(response.getStatusCode().value()).isEqualTo(200);
    }

    @ParameterizedTest(name = "rollback decline {0} -> HTTP {1}")
    @CsvSource({
            "TRANSACTION_NOT_FOUND, 404",
            "CARD_NOT_FOUND,        404",
            "ALREADY_ROLLED_BACK,   409",
            "SERVICE_UNAVAILABLE,   503",
            "ROLLBACK_FAILED,       503",
            "UNKNOWN_REASON,        400"
    })
    void shouldMapDeclineReasonToHttpStatusWhenRollbackIsDeclined(String reason, int expectedStatus) {
        // Arrange
        RollbackRequest request = AuthTestData.rollbackRequest();
        RollbackResponse declined = RollbackResponse.declined(request, reason, "05", Instant.now());
        when(authService.rollback(any(), any())).thenReturn(declined);

        // Act
        ResponseEntity<RollbackResponse> response = controller.rollback(request);

        // Assert
        assertThat(response.getStatusCode().value()).isEqualTo(expectedStatus);
    }
}
