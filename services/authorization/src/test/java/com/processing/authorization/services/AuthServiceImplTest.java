package com.processing.authorization.services;

import com.processing.authorization.client.BinLookupClient;
import com.processing.authorization.client.CardManagementClient;
import com.processing.authorization.events.AuthServiceAuthDeclineNoCardEvent;
import com.processing.authorization.events.AuthServiceAuthDeclineNoServiceEvent;
import com.processing.authorization.events.AuthServiceAuthDeclineUnknownEvent;
import com.processing.authorization.events.AuthServiceAuthDeclinedCardExpiryDateEvent;
import com.processing.authorization.events.AuthServiceAuthDeclinedCardStatusEvent;
import com.processing.authorization.events.AuthServiceAuthDeclinedFundsEvent;
import com.processing.authorization.events.AuthServiceAuthDeclinedLimitsEvent;
import com.processing.authorization.events.AuthServiceAuthorizeEvent;
import com.processing.authorization.events.AuthServiceDuplicateKeyEvent;
import com.processing.authorization.events.AuthorizationEventNotifier;
import com.processing.authorization.exceptions.CardNotFoundException;
import com.processing.authorization.exceptions.GetCardException;
import com.processing.authorization.exceptions.InsufficientFundsException;
import com.processing.authorization.exceptions.InternalCardManagerException;
import com.processing.authorization.exceptions.InvalidGetCardRequestException;
import com.processing.authorization.exceptions.InvalidReserveRequestException;
import com.processing.authorization.exceptions.PaymentRequiredException;
import com.processing.authorization.exceptions.ReserveException;
import com.processing.authorization.exceptions.ServiceUnavailableException;
import com.processing.authorization.repositories.LimitUsageRepository;
import com.processing.common.dto.authorization.AuthorizationResponse;
import com.processing.common.dto.cardmanagement.CardModel;
import com.processing.common.dto.cardmanagement.CardModelStatus;
import org.hibernate.exception.ConstraintViolationException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.web.client.ResourceAccessException;

import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Optional;
import java.util.stream.Stream;

import static com.processing.authorization.services.AuthTestData.AMOUNT;
import static com.processing.authorization.services.AuthTestData.DAILY_LIMIT;
import static com.processing.authorization.services.AuthTestData.ISSUER_ID;
import static com.processing.authorization.services.AuthTestData.MONTHLY_LIMIT;
import static com.processing.authorization.services.AuthTestData.PAN;
import static com.processing.authorization.services.AuthTestData.REQUEST_TIME;
import static com.processing.authorization.services.AuthTestData.validRequest;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.params.provider.Arguments.arguments;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AuthServiceImplTest {

    @Mock
    private LimitUsageRepository limitUsageRepository;

    @Mock
    private AuthorizationEventNotifier eventNotifier;

    @Mock
    private BinLookupClient binLookupClient;

    @Mock
    private CardManagementClient cardManagementClient;

    private AuthServiceImpl authService;

    @BeforeEach
    void setUp() {
        authService = new AuthServiceImpl(
                limitUsageRepository, eventNotifier, binLookupClient, cardManagementClient);
    }

    // =====================================================================
    // authorize: успешный сценарий
    // =====================================================================

    @Test
    void shouldApproveAuthorizationWhenCardIsActiveAndSufficientFunds() {
        // Arrange
        arrangeCardWithLimitsAvailable(AuthTestData.activeCard());

        // Act
        AuthorizationResponse response = authService.authorize(validRequest(), REQUEST_TIME);

        // Assert
        assertThat(response.status()).isEqualTo("APPROVED");
        assertThat(response.responseCode()).isEqualTo("00");
        assertThat(response.rrn()).matches("\\d{12}");
        assertThat(response.authCode()).matches("[0-9A-Z]{6}");
        verify(cardManagementClient).reserve(AMOUNT, response.rrn(), PAN);
        verify(eventNotifier).notify(any(AuthServiceAuthorizeEvent.class));
    }

    @Test
    void shouldPassCardLimitsAndTransmissionDateToLimitRepositoryWhenCheckingLimits() {
        // Arrange
        arrangeCardWithLimitsAvailable(AuthTestData.activeCard());

        // Act
        authService.authorize(validRequest(), REQUEST_TIME);

        // Assert
        verify(limitUsageRepository).upsertLimitUsage(
                PAN, LocalDate.of(2026, 6, 15), AMOUNT, DAILY_LIMIT, MONTHLY_LIMIT);
    }

    @Test
    void shouldApproveWhenBinLookupReturnsNothing() {
        // Arrange
        when(cardManagementClient.getCard(PAN)).thenReturn(AuthTestData.activeCard());
        when(binLookupClient.getIssuerId(PAN)).thenReturn(Optional.empty());
        when(limitUsageRepository.upsertLimitUsage(any(), any(), any(), any(), any())).thenReturn(1);

        // Act
        AuthorizationResponse response = authService.authorize(validRequest(), REQUEST_TIME);

        // Assert
        assertThat(response.status()).isEqualTo("APPROVED");
    }

    @Test
    void shouldApproveWhenBalanceEqualsAmount() {
        // Arrange
        arrangeCardWithLimitsAvailable(AuthTestData.cardWithBalance(AMOUNT));

        // Act
        AuthorizationResponse response = authService.authorize(validRequest(), REQUEST_TIME);

        // Assert
        assertThat(response.status()).isEqualTo("APPROVED");
    }

    @Test
    void shouldApproveWhenTransmissionIsOnLastDayOfExpiryMonth() {
        // Arrange
        arrangeCardWithLimitsAvailable(AuthTestData.cardWithExpiry(YearMonth.of(2026, 6)));
        Instant lastSecondOfExpiryMonth = Instant.parse("2026-06-30T23:59:59Z");

        // Act
        AuthorizationResponse response =
                authService.authorize(AuthTestData.requestAt(lastSecondOfExpiryMonth), REQUEST_TIME);

        // Assert
        assertThat(response.status()).isEqualTo("APPROVED");
    }

    // =====================================================================
    // authorize: ошибки получения карты
    // =====================================================================

    static Stream<Arguments> getCardFailures() {
        return Stream.of(
                arguments(new CardNotFoundException("no card"), "CARD_NOT_FOUND", "14"),
                arguments(new InvalidGetCardRequestException("bad pan"), "CARD_NOT_FOUND", "14"),
                arguments(new ServiceUnavailableException("cms down"), "SERVICE_UNAVAILABLE", "96"),
                arguments(new ResourceAccessException("timeout"), "SERVICE_UNAVAILABLE", "96"),
                arguments(new InternalCardManagerException("500"), "SERVICE_UNAVAILABLE", "96"),
                arguments(new PaymentRequiredException("402"), "CARD_BLOCKED", "05"),
                arguments(new GetCardException("other"), "SERVICE_UNAVAILABLE", "96"),
                arguments(new IllegalStateException("boom"), "UNKNOWN_REASON", "05"));
    }

    @ParameterizedTest(name = "{0} -> {1}/{2}")
    @MethodSource("getCardFailures")
    void shouldDeclineWhenCardManagementFailsOnGetCard(
            RuntimeException failure, String expectedReason, String expectedCode) {
        // Arrange
        when(cardManagementClient.getCard(PAN)).thenThrow(failure);

        // Act
        AuthorizationResponse response = authService.authorize(validRequest(), REQUEST_TIME);

        // Assert
        assertThat(response.status()).isEqualTo("DECLINED");
        assertThat(response.declineReason()).isEqualTo(expectedReason);
        assertThat(response.responseCode()).isEqualTo(expectedCode);
        verifyNoInteractions(limitUsageRepository);
        verify(cardManagementClient, never()).reserve(any(), any(), any());
    }

    @Test
    void shouldNotifyAboutMissingCardWhenCardIsNotFound() {
        // Arrange
        when(cardManagementClient.getCard(PAN)).thenThrow(new CardNotFoundException(PAN));

        // Act
        authService.authorize(validRequest(), REQUEST_TIME);

        // Assert
        verify(eventNotifier).notify(any(AuthServiceAuthDeclineNoCardEvent.class));
    }

    @Test
    void shouldNotifyAboutUnavailableServiceWhenCardManagementIsDown() {
        // Arrange
        when(cardManagementClient.getCard(PAN)).thenThrow(new ServiceUnavailableException("cms down"));

        // Act
        authService.authorize(validRequest(), REQUEST_TIME);

        // Assert
        verify(eventNotifier).notify(any(AuthServiceAuthDeclineNoServiceEvent.class));
    }

    @Test
    void shouldNotifyAboutUnknownErrorWhenUnexpectedExceptionOccurs() {
        // Arrange
        when(cardManagementClient.getCard(PAN)).thenThrow(new IllegalStateException("boom"));

        // Act
        authService.authorize(validRequest(), REQUEST_TIME);

        // Assert
        verify(eventNotifier).notify(any(AuthServiceAuthDeclineUnknownEvent.class));
    }

    // =====================================================================
    // authorize: статус карты
    // =====================================================================

    @ParameterizedTest(name = "status={0} -> {1}/{2}")
    @CsvSource({
            "EXPIRED,  CARD_EXPIRED,  54",
            "BLOCKED,  CARD_BLOCKED,  05",
            "INACTIVE, CARD_INACTIVE, 05"
    })
    void shouldDeclineWithMatchingReasonWhenCardStatusIsNotActive(
            CardModelStatus status, String expectedReason, String expectedCode) {
        // Arrange
        arrangeCardOnly(AuthTestData.cardWithStatus(status));

        // Act
        AuthorizationResponse response = authService.authorize(validRequest(), REQUEST_TIME);

        // Assert
        assertThat(response.status()).isEqualTo("DECLINED");
        assertThat(response.declineReason()).isEqualTo(expectedReason);
        assertThat(response.responseCode()).isEqualTo(expectedCode);
        verify(eventNotifier).notify(any(AuthServiceAuthDeclinedCardStatusEvent.class));
        verifyNoInteractions(limitUsageRepository);
    }

    @ParameterizedTest(name = "status={0}")
    @EnumSource(value = CardModelStatus.class, mode = EnumSource.Mode.EXCLUDE, names = {"ACTIVE"})
    void shouldDeclineWhenCardStatusIsNotActive(CardModelStatus status) {
        // Arrange
        arrangeCardOnly(AuthTestData.cardWithStatus(status));

        // Act
        AuthorizationResponse response = authService.authorize(validRequest(), REQUEST_TIME);

        // Assert
        assertThat(response.status()).isEqualTo("DECLINED");
        verify(cardManagementClient, never()).reserve(any(), any(), any());
    }

    @Test
    void shouldDeclineAsUnknownWhenCardStatusIsNull() {
        // Arrange
        arrangeCardOnly(AuthTestData.cardWithStatus(null));

        // Act
        AuthorizationResponse response = authService.authorize(validRequest(), REQUEST_TIME);

        // Assert
        assertThat(response.declineReason()).isEqualTo("UNKNOWN_REASON");
        assertThat(response.responseCode()).isEqualTo("05");
        verify(eventNotifier).notify(any(AuthServiceAuthDeclineUnknownEvent.class));
    }

    // =====================================================================
    // authorize: срок действия (граничные значения)
    // =====================================================================

    @ParameterizedTest(name = "transmission={0}")
    @CsvSource({"2026-07-01T00:00:00Z", "2026-07-01T00:00:01Z", "2027-01-15T10:00:00Z"})
    void shouldDeclineAsExpiredWhenTransmissionIsAfterLastDayOfExpiryMonth(String transmission) {
        // Arrange
        arrangeCardOnly(AuthTestData.cardWithExpiry(YearMonth.of(2026, 6)));

        // Act
        AuthorizationResponse response = authService.authorize(
                AuthTestData.requestAt(Instant.parse(transmission)), REQUEST_TIME);

        // Assert
        assertThat(response.declineReason()).isEqualTo("CARD_EXPIRED");
        assertThat(response.responseCode()).isEqualTo("54");
        verify(eventNotifier).notify(any(AuthServiceAuthDeclinedCardExpiryDateEvent.class));
        verifyNoInteractions(limitUsageRepository);
    }

    // =====================================================================
    // authorize: баланс (граничные значения)
    // =====================================================================

    @ParameterizedTest(name = "balance={0}")
    @CsvSource({"999.99", "0", "999"})
    void shouldDeclineForInsufficientFundsWhenBalanceIsLessThanAmount(String balance) {
        // Arrange
        arrangeCardOnly(AuthTestData.cardWithBalance(new java.math.BigDecimal(balance)));

        // Act
        AuthorizationResponse response = authService.authorize(validRequest(), REQUEST_TIME);

        // Assert
        assertThat(response.declineReason()).isEqualTo("INSUFFICIENT_FUNDS");
        assertThat(response.responseCode()).isEqualTo("51");
        verify(eventNotifier).notify(any(AuthServiceAuthDeclinedFundsEvent.class));
        verifyNoInteractions(limitUsageRepository);
    }

    // =====================================================================
    // authorize: лимиты
    // =====================================================================

    @Test
    void shouldDeclineWhenLimitsAreExceeded() {
        // Arrange
        arrangeCardOnly(AuthTestData.activeCard());
        when(limitUsageRepository.upsertLimitUsage(any(), any(), any(), any(), any())).thenReturn(0);

        // Act
        AuthorizationResponse response = authService.authorize(validRequest(), REQUEST_TIME);

        // Assert
        assertThat(response.declineReason()).isEqualTo("EXCEEDS_AMOUNT_LIMIT");
        assertThat(response.responseCode()).isEqualTo("61");
        verify(eventNotifier).notify(any(AuthServiceAuthDeclinedLimitsEvent.class));
        verify(cardManagementClient, never()).reserve(any(), any(), any());
    }

    static Stream<RuntimeException> duplicateKeyFailures() {
        return Stream.of(
                new DuplicateKeyException("duplicate key"),
                new ConstraintViolationException("duplicate", new SQLException("dup"), "uk_limit_usage"));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("duplicateKeyFailures")
    void shouldRetryLimitUpdateOnceAndApproveWhenFirstAttemptHitsDuplicateKey(RuntimeException duplicate) {
        // Arrange
        arrangeCardOnly(AuthTestData.activeCard());
        when(limitUsageRepository.upsertLimitUsage(any(), any(), any(), any(), any()))
                .thenThrow(duplicate)
                .thenReturn(1);

        // Act
        AuthorizationResponse response = authService.authorize(validRequest(), REQUEST_TIME);

        // Assert
        assertThat(response.status()).isEqualTo("APPROVED");
        verify(eventNotifier).notify(any(AuthServiceDuplicateKeyEvent.class));
    }

    @Test
    void shouldDeclineAsDbUnavailableWhenDuplicateKeyRepeatsOnRetry() {
        // Arrange
        arrangeCardOnly(AuthTestData.activeCard());
        when(limitUsageRepository.upsertLimitUsage(any(), any(), any(), any(), any()))
                .thenThrow(new DuplicateKeyException("first"), new DuplicateKeyException("second"));

        // Act
        AuthorizationResponse response = authService.authorize(validRequest(), REQUEST_TIME);

        // Assert
        assertThat(response.declineReason()).isEqualTo("DB_UNAVAILABLE");
        assertThat(response.responseCode()).isEqualTo("96");
        verify(cardManagementClient, never()).reserve(any(), any(), any());
    }

    @Test
    void shouldDeclineAsDbUnavailableWhenLimitRepositoryFails() {
        // Arrange
        arrangeCardOnly(AuthTestData.activeCard());
        when(limitUsageRepository.upsertLimitUsage(any(), any(), any(), any(), any()))
                .thenThrow(new IllegalStateException("connection lost"));

        // Act
        AuthorizationResponse response = authService.authorize(validRequest(), REQUEST_TIME);

        // Assert
        assertThat(response.declineReason()).isEqualTo("DB_UNAVAILABLE");
        assertThat(response.responseCode()).isEqualTo("96");
    }

    // =====================================================================
    // authorize: резервирование в Card Management
    // =====================================================================

    static Stream<Arguments> reserveFailures() {
        return Stream.of(
                arguments(new CardNotFoundException("no card"), "CARD_NOT_FOUND", "14"),
                arguments(new InvalidReserveRequestException("bad"), "CARD_NOT_FOUND", "14"),
                arguments(new ServiceUnavailableException("down"), "SERVICE_UNAVAILABLE", "96"),
                arguments(new ResourceAccessException("timeout"), "SERVICE_UNAVAILABLE", "96"),
                arguments(new InternalCardManagerException("500"), "SERVICE_UNAVAILABLE", "96"),
                arguments(new InsufficientFundsException("402"), "INSUFFICIENT_FUNDS", "51"),
                arguments(new ReserveException("conflict"), "RESERVATION_FAILED", "96"),
                arguments(new IllegalStateException("boom"), "UNKNOWN_REASON", "05"));
    }

    @ParameterizedTest(name = "{0} -> {1}/{2}")
    @MethodSource("reserveFailures")
    void shouldDeclineWhenCardManagementFailsOnReserve(
            RuntimeException failure, String expectedReason, String expectedCode) {
        // Arrange
        arrangeCardWithLimitsAvailable(AuthTestData.activeCard());
        doThrow(failure).when(cardManagementClient).reserve(any(), any(), any());

        // Act
        AuthorizationResponse response = authService.authorize(validRequest(), REQUEST_TIME);

        // Assert
        assertThat(response.status()).isEqualTo("DECLINED");
        assertThat(response.declineReason()).isEqualTo(expectedReason);
        assertThat(response.responseCode()).isEqualTo(expectedCode);
        verify(eventNotifier, never()).notify(any(AuthServiceAuthorizeEvent.class));
    }

    // =====================================================================
    // RRN, authCode, лимиты (публичные методы сервиса)
    // =====================================================================

    @Test
    void shouldBuildTwelveDigitRrnFromFetchedBlockWhenGeneratingFirstRrn() {
        // Arrange
        when(limitUsageRepository.fetchRrnBlock()).thenReturn(5L);

        // Act
        String rrn = authService.generateRRN();

        // Assert
        assertThat(rrn).matches("\\d{12}").endsWith("00005000");
    }

    @Test
    void shouldFetchRrnBlockOnlyOnceAndIncrementCounterWhenGeneratingSeveralRrns() {
        // Arrange
        when(limitUsageRepository.fetchRrnBlock()).thenReturn(7L);

        // Act
        String first = authService.generateRRN();
        String second = authService.generateRRN();

        // Assert
        assertThat(first).endsWith("00007000");
        assertThat(second).endsWith("00007001");
        verify(limitUsageRepository, times(1)).fetchRrnBlock();
    }

    @Test
    void shouldGenerateSixCharacterUppercaseAlphanumericAuthCode() {
        // Act
        String authCode = authService.generateAuthCode();

        // Assert
        assertThat(authCode).matches("[0-9A-Z]{6}");
    }

    @ParameterizedTest(name = "updatedRows={0} -> {1}")
    @CsvSource({"1, true", "2, true", "0, false"})
    void shouldReportLimitsUpdatedOnlyWhenRepositoryChangedRows(int updatedRows, boolean expected) {
        // Arrange
        when(limitUsageRepository.upsertLimitUsage(any(), any(), any(), any(), any())).thenReturn(updatedRows);

        // Act
        boolean updated = authService.checkAndUpdateLimits(
                AuthTestData.activeCard(), AMOUNT, LocalDate.of(2026, 6, 15));

        // Assert
        assertThat(updated).isEqualTo(expected);
    }

    // =====================================================================
    // Фабричные методы Arrange
    // =====================================================================

    private void arrangeCardOnly(CardModel card) {
        when(cardManagementClient.getCard(PAN)).thenReturn(card);
        when(binLookupClient.getIssuerId(PAN)).thenReturn(Optional.of(ISSUER_ID));
    }

    private void arrangeCardWithLimitsAvailable(CardModel card) {
        arrangeCardOnly(card);
        when(limitUsageRepository.upsertLimitUsage(any(), any(), any(), any(), any())).thenReturn(1);
    }
}
