package com.processing.service;

import com.processing.common.dto.authorization.AuthorizationRequest;
import com.processing.common.dto.authorization.AuthorizationResponse;
import com.processing.common.dto.authorization.RollbackResponse;
import com.processing.common.dto.transactionlogger.TransactionRequest;
import com.processing.common.dto.transactionlogger.TransactionStatus;
import com.processing.exception.AuthorizationException;
import com.processing.exception.UnknownBinException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RouteServiceTest {

    private static final String ISSUER_ID = "ISS001";

    @Mock
    private RoutingService routingService;

    @Mock
    private AuthorizationClient authorizationClient;

    @Mock
    private AcquiringFeeClient acquiringFeeClient;

    @Mock
    private LoggerClient loggerClient;

    private RouteService routeService;

    @BeforeEach
    void setUp() {
        routeService = new RouteService(
                routingService, authorizationClient, acquiringFeeClient, loggerClient);
    }

    // ---------- happy path и отказ эмитента ----------

    @Test
    void shouldReturnApprovedAndLogTransactionWhenAuthorizationApproves() {
        // Arrange
        arrangeRoutingAndAuthorization(SwitchTestData.approvedResponse());
        when(acquiringFeeClient.fetchAcquiringFee(any(), any(), any(), any(), any()))
                .thenReturn(new BigDecimal("2.50"));
        when(loggerClient.log(any())).thenReturn(true);

        // Act
        AuthorizationResponse response = routeService.route(SwitchTestData.request());

        // Assert
        assertThat(response.status()).isEqualTo("APPROVED");
        TransactionRequest logged = captureLoggedTransaction();
        assertThat(logged.status()).isEqualTo(TransactionStatus.APPROVED);
        assertThat(logged.issuerId()).isEqualTo(ISSUER_ID);
        assertThat(logged.rrn()).isEqualTo(SwitchTestData.RRN);
        assertThat(logged.acquiringFee()).isEqualByComparingTo("2.50");
        assertThat(logged.processingTimeMs()).isEqualTo(15);
        verify(authorizationClient, never()).rollback(any(), any());
    }

    @Test
    void shouldReturnDeclinedAndLogDeclinedTransactionWhenAuthorizationDeclines() {
        // Arrange
        arrangeRoutingAndAuthorization(SwitchTestData.declinedResponse());
        when(acquiringFeeClient.fetchAcquiringFee(any(), any(), any(), any(), any()))
                .thenReturn(new BigDecimal("2.50"));
        when(loggerClient.log(any())).thenReturn(true);

        // Act
        AuthorizationResponse response = routeService.route(SwitchTestData.request());

        // Assert
        assertThat(response.status()).isEqualTo("DECLINED");
        assertThat(response.responseCode()).isEqualTo("05");
        TransactionRequest logged = captureLoggedTransaction();
        assertThat(logged.status()).isEqualTo(TransactionStatus.DECLINED);
        assertThat(logged.declineReason()).isEqualTo("CARD_BLOCKED");
        assertThat(logged.rrn()).isNull();
        verify(authorizationClient, never()).rollback(any(), any());
    }

    @Test
    void shouldLogNullFeeWhenAcquiringFeeIsUnavailable() {
        // Arrange
        arrangeRoutingAndAuthorization(SwitchTestData.approvedResponse());
        when(acquiringFeeClient.fetchAcquiringFee(any(), any(), any(), any(), any()))
                .thenReturn(null);
        when(loggerClient.log(any())).thenReturn(true);

        // Act
        AuthorizationResponse response = routeService.route(SwitchTestData.request());

        // Assert
        assertThat(response.status()).isEqualTo("APPROVED");
        assertThat(captureLoggedTransaction().acquiringFee()).isNull();
    }

    @Test
    void shouldLogZeroProcessingTimeWhenAuthorizationDoesNotReportIt() {
        // Arrange
        AuthorizationResponse withoutTime = new AuthorizationResponse(
                "0110", SwitchTestData.STAN, SwitchTestData.RRN, "AUTH01", "00", "APPROVED", null, null);
        arrangeRoutingAndAuthorization(withoutTime);
        when(acquiringFeeClient.fetchAcquiringFee(any(), any(), any(), any(), any()))
                .thenReturn(null);
        when(loggerClient.log(any())).thenReturn(true);

        // Act
        routeService.route(SwitchTestData.request());

        // Assert
        assertThat(captureLoggedTransaction().processingTimeMs()).isZero();
    }

    // ---------- маршрутизация и недоступность Authorization ----------

    @Test
    void shouldDeclineWithCardNotFoundAndSkipAuthorizationWhenBinIsUnknown() {
        // Arrange
        when(routingService.getIssuerIdByPan(SwitchTestData.PAN))
                .thenThrow(new UnknownBinException("400000"));
        when(loggerClient.log(any())).thenReturn(true);

        // Act
        AuthorizationResponse response = routeService.route(SwitchTestData.request());

        // Assert
        assertThat(response.status()).isEqualTo("DECLINED");
        assertThat(response.responseCode()).isEqualTo("14");
        assertThat(response.declineReason()).isEqualTo("CARD_NOT_FOUND");
        assertThat(captureLoggedTransaction().issuerId()).isNull();
        verifyNoInteractions(authorizationClient, acquiringFeeClient);
    }

    @ParameterizedTest(name = "pan=''{0}''")
    @NullAndEmptySource
    @ValueSource(strings = {"4000"})
    void shouldDeclineWhenPanIsNullOrTooShortForBin(String pan) {
        // Arrange
        when(routingService.getIssuerIdByPan(pan)).thenThrow(new UnknownBinException("null-or-short"));
        when(loggerClient.log(any())).thenReturn(true);

        // Act
        AuthorizationResponse response = routeService.route(SwitchTestData.requestWithPan(pan));

        // Assert
        assertThat(response.responseCode()).isEqualTo("14");
        verifyNoInteractions(authorizationClient);
    }

    @Test
    void shouldDeclineWithServiceUnavailableReasonWhenAuthorizationIsUnavailable() {
        // Arrange
        when(routingService.getIssuerIdByPan(SwitchTestData.PAN)).thenReturn(ISSUER_ID);
        when(authorizationClient.authorize(any()))
                .thenThrow(new AuthorizationException(SwitchTestData.STAN, 3, "timeout"));
        when(loggerClient.log(any())).thenReturn(true);

        // Act
        AuthorizationResponse response = routeService.route(SwitchTestData.request());

        // Assert
        assertThat(response.status()).isEqualTo("DECLINED");
        assertThat(response.responseCode()).isEqualTo("05");
        assertThat(response.declineReason()).isEqualTo("Authorization service unavailable");
        verifyNoInteractions(acquiringFeeClient);
    }

    // ---------- сбой публикации в журнал: откат резерва ----------

    @Test
    void shouldRollBackAndReturnSystemErrorWhenApprovedButLoggingFailsAndRollbackSucceeds() {
        // Arrange
        arrangeApprovedButNotLogged();
        when(authorizationClient.rollback(any(), eq(SwitchTestData.RRN)))
                .thenReturn(new RollbackResponse(SwitchTestData.RRN, "00", "APPROVED", null, 5));

        // Act
        AuthorizationResponse response = routeService.route(SwitchTestData.request());

        // Assert
        assertThat(response.status()).isEqualTo("DECLINED");
        assertThat(response.responseCode()).isEqualTo("96");
        assertThat(response.declineReason()).isEqualTo("System error");
        verify(authorizationClient).rollback(any(AuthorizationRequest.class), eq(SwitchTestData.RRN));
    }

    @Test
    void shouldReturnSystemErrorWhenApprovedButLoggingFailsAndRollbackIsDeclined() {
        // Arrange
        arrangeApprovedButNotLogged();
        when(authorizationClient.rollback(any(), eq(SwitchTestData.RRN)))
                .thenReturn(new RollbackResponse(
                        SwitchTestData.RRN, "14", "DECLINED", "TRANSACTION_NOT_FOUND", 5));

        // Act
        AuthorizationResponse response = routeService.route(SwitchTestData.request());

        // Assert
        assertThat(response.responseCode()).isEqualTo("96");
        verify(authorizationClient).rollback(any(AuthorizationRequest.class), eq(SwitchTestData.RRN));
    }

    @Test
    void shouldReturnSystemErrorWhenApprovedButLoggingFailsAndRollbackGivesNoResponse() {
        // Arrange
        arrangeApprovedButNotLogged();
        when(authorizationClient.rollback(any(), eq(SwitchTestData.RRN))).thenReturn(null);

        // Act
        AuthorizationResponse response = routeService.route(SwitchTestData.request());

        // Assert
        assertThat(response.responseCode()).isEqualTo("96");
        verify(authorizationClient).rollback(any(AuthorizationRequest.class), eq(SwitchTestData.RRN));
    }

    @Test
    void shouldNotRollBackWhenDeclinedAndLoggingFails() {
        // Arrange
        arrangeRoutingAndAuthorization(SwitchTestData.declinedResponse());
        when(acquiringFeeClient.fetchAcquiringFee(any(), any(), any(), any(), any()))
                .thenReturn(null);
        when(loggerClient.log(any())).thenReturn(false);

        // Act
        AuthorizationResponse response = routeService.route(SwitchTestData.request());

        // Assert
        assertThat(response.status()).isEqualTo("DECLINED");
        assertThat(response.responseCode()).isEqualTo("05");
        verify(authorizationClient, never()).rollback(any(), any());
    }

    // ---------- фабричные методы Arrange ----------

    private void arrangeRoutingAndAuthorization(AuthorizationResponse authorizationResponse) {
        when(routingService.getIssuerIdByPan(SwitchTestData.PAN)).thenReturn(ISSUER_ID);
        when(authorizationClient.authorize(any())).thenReturn(authorizationResponse);
    }

    private void arrangeApprovedButNotLogged() {
        arrangeRoutingAndAuthorization(SwitchTestData.approvedResponse());
        when(acquiringFeeClient.fetchAcquiringFee(any(), any(), any(), any(), any()))
                .thenReturn(null);
        when(loggerClient.log(any())).thenReturn(false);
    }

    private TransactionRequest captureLoggedTransaction() {
        ArgumentCaptor<TransactionRequest> captor = ArgumentCaptor.forClass(TransactionRequest.class);
        verify(loggerClient).log(captor.capture());
        return captor.getValue();
    }
}
