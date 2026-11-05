package com.processing.authorization.client;

import com.processing.authorization.events.AuthorizationEventNotifier;
import com.processing.authorization.events.CmsClientGetCardEvent;
import com.processing.authorization.events.CmsClientReserveEvent;
import com.processing.authorization.events.CmsClientRollbackEvent;
import com.processing.authorization.exceptions.CardNotFoundException;
import com.processing.authorization.exceptions.GetCardException;
import com.processing.authorization.exceptions.InsufficientFundsException;
import com.processing.authorization.exceptions.InternalCardManagerException;
import com.processing.authorization.exceptions.InvalidGetCardRequestException;
import com.processing.authorization.exceptions.InvalidReserveRequestException;
import com.processing.authorization.exceptions.InvalidRollbackRequestException;
import com.processing.authorization.exceptions.PaymentRequiredException;
import com.processing.authorization.exceptions.ReserveException;
import com.processing.authorization.exceptions.RollbackConflictException;
import com.processing.authorization.exceptions.RollbackFailureException;
import com.processing.authorization.exceptions.ServiceUnavailableException;
import com.processing.authorization.services.AuthTestData;
import com.processing.common.dto.cardmanagement.CardModel;
import com.processing.common.dto.cardmanagement.CardModelStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.math.BigDecimal;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.params.provider.Arguments.arguments;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

@ExtendWith(MockitoExtension.class)
class CardManagementClientImplTest {

    private static final String BASE_URL = "http://card-management:8081";
    private static final String PAN = AuthTestData.PAN;
    private static final String CARD_JSON = "{\"id\":\"11111111-1111-1111-1111-111111111111\","
            + "\"pan\":\"4000001234567890\",\"bin\":\"400000\",\"cardholderName\":\"IVAN IVANOV\","
            + "\"expiryDate\":\"2027-12\",\"status\":\"ACTIVE\",\"currencyCode\":\"643\","
            + "\"dailyLimit\":100000,\"monthlyLimit\":500000,\"availableBalance\":10000,"
            + "\"issuerId\":\"ISS001\",\"createdAt\":\"2026-01-01T00:00:00Z\"}";

    @Mock
    private AuthorizationEventNotifier eventNotifier;

    private MockRestServiceServer server;
    private CardManagementClientImpl client;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        client = new CardManagementClientImpl(builder.build(), eventNotifier);
        ReflectionTestUtils.setField(client, "cmsUrl", BASE_URL);
    }

    // ---------- getCard ----------

    @Test
    void shouldReturnCardAndNotifyWhenCardManagementFindsCard() {
        // Arrange
        server.expect(requestTo(BASE_URL + "/api/cards/" + PAN))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess(CARD_JSON, MediaType.APPLICATION_JSON));

        // Act
        CardModel card = client.getCard(PAN);

        // Assert
        assertThat(card.pan()).isEqualTo(PAN);
        assertThat(card.status()).isEqualTo(CardModelStatus.ACTIVE);
        assertThat(card.availableBalance()).isEqualByComparingTo("10000");
        verify(eventNotifier).notify(any(CmsClientGetCardEvent.class));
    }

    static Stream<Arguments> getCardStatusMapping() {
        return Stream.of(
                arguments(500, InternalCardManagerException.class),
                arguments(503, ServiceUnavailableException.class),
                arguments(400, InvalidGetCardRequestException.class),
                arguments(402, PaymentRequiredException.class),
                arguments(404, CardNotFoundException.class),
                arguments(409, GetCardException.class),
                arguments(502, GetCardException.class));
    }

    @ParameterizedTest(name = "GET card: HTTP {0} -> {1}")
    @MethodSource("getCardStatusMapping")
    void shouldMapHttpStatusToExceptionWhenGettingCard(int status, Class<? extends RuntimeException> expected) {
        // Arrange
        server.expect(requestTo(BASE_URL + "/api/cards/" + PAN))
                .andRespond(withStatus(HttpStatusCode.valueOf(status)));

        // Act + Assert
        assertThatThrownBy(() -> client.getCard(PAN)).isInstanceOf(expected);
    }

    // ---------- reserve ----------

    @Test
    void shouldSendRrnAndNotifyWhenReservingFunds() {
        // Arrange
        server.expect(requestTo(BASE_URL + "/api/cards/" + PAN + "/reserve"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(jsonPath("$.rrn").value(AuthTestData.RRN))
                .andRespond(withSuccess());

        // Act
        client.reserve(AuthTestData.AMOUNT, AuthTestData.RRN, PAN);

        // Assert
        server.verify();
        verify(eventNotifier).notify(any(CmsClientReserveEvent.class));
    }

    static Stream<Arguments> reserveStatusMapping() {
        return Stream.of(
                arguments(500, InternalCardManagerException.class),
                arguments(503, ServiceUnavailableException.class),
                arguments(400, InvalidReserveRequestException.class),
                arguments(402, InsufficientFundsException.class),
                arguments(404, CardNotFoundException.class),
                arguments(409, ReserveException.class));
    }

    @ParameterizedTest(name = "reserve: HTTP {0} -> {1}")
    @MethodSource("reserveStatusMapping")
    void shouldMapHttpStatusToExceptionWhenReserving(int status, Class<? extends RuntimeException> expected) {
        // Arrange
        server.expect(requestTo(BASE_URL + "/api/cards/" + PAN + "/reserve"))
                .andRespond(withStatus(HttpStatusCode.valueOf(status)));

        // Act + Assert
        assertThatThrownBy(() -> client.reserve(BigDecimal.TEN, AuthTestData.RRN, PAN))
                .isInstanceOf(expected);
    }

    // ---------- rollback ----------

    @Test
    void shouldSendRollbackRequestAndNotifyWhenRollingBack() {
        // Arrange
        server.expect(requestTo(BASE_URL + "/api/cards/" + PAN + "/rollback"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(jsonPath("$.rrn").value(AuthTestData.RRN))
                .andRespond(withSuccess());

        // Act
        client.rollback(AuthTestData.rollbackRequest());

        // Assert
        server.verify();
        verify(eventNotifier).notify(any(CmsClientRollbackEvent.class));
    }

    static Stream<Arguments> rollbackStatusMapping() {
        return Stream.of(
                arguments(500, InternalCardManagerException.class),
                arguments(503, ServiceUnavailableException.class),
                arguments(400, InvalidRollbackRequestException.class),
                arguments(404, CardNotFoundException.class),
                arguments(409, RollbackConflictException.class),
                arguments(402, RollbackFailureException.class));
    }

    @ParameterizedTest(name = "rollback: HTTP {0} -> {1}")
    @MethodSource("rollbackStatusMapping")
    void shouldMapHttpStatusToExceptionWhenRollingBack(int status, Class<? extends RuntimeException> expected) {
        // Arrange
        server.expect(requestTo(BASE_URL + "/api/cards/" + PAN + "/rollback"))
                .andRespond(withStatus(HttpStatusCode.valueOf(status)));

        // Act + Assert
        assertThatThrownBy(() -> client.rollback(AuthTestData.rollbackRequest())).isInstanceOf(expected);
    }
}
