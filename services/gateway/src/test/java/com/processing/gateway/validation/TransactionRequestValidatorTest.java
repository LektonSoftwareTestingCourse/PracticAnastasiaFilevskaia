package com.processing.gateway.validation;

import com.processing.common.dto.authorization.AuthorizationRequest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.params.provider.Arguments.arguments;

class TransactionRequestValidatorTest {

    private final TransactionRequestValidator validator = new TransactionRequestValidator();

    private static AuthorizationRequest.AuthorizationRequestBuilder validBuilder() {
        return AuthorizationRequest.builder()
            .mti("0100")
            .stan("000001")
            .pan("4000001234567890")
            .processingCode("000000")
            .amount(new BigDecimal("100.00"))
            .currencyCode("643")
            .transmissionDateTime(Instant.parse("2026-06-15T12:00:00Z"))
            .terminalId("TERM0001")
            .terminalType("POS")
            .merchantId("MERCH0000000002")
            .mcc("5045")
            .acquirerId("ACQ002");
    }

    @Test
    void shouldAcceptValidRequest() {
        // Arrange
        var request = validBuilder().build();

        // Act + Assert
        assertThatCode(() -> validator.validate(request)).doesNotThrowAnyException();
    }

    @Test
    void shouldRejectNullRequest() {
        // Arrange + Act + Assert
        assertThatThrownBy(() -> validator.validate(null))
            .isInstanceOf(TransactionValidationException.class)
            .hasMessageContaining("Request body is required");
    }

    @ParameterizedTest
    @MethodSource("requestsWithMissingField")
    void shouldRejectWhenRequiredFieldMissing(String field, UnaryOperator<AuthorizationRequest.AuthorizationRequestBuilder> breaker) {
        // Arrange
        var request = breaker.apply(validBuilder()).build();

        // Act + Assert
        assertThatThrownBy(() -> validator.validate(request))
            .isInstanceOf(TransactionValidationException.class)
            .hasMessageContaining(field);
    }

    static Stream<Arguments> requestsWithMissingField() {
        return Stream.of(
            arguments("mti", (UnaryOperator<AuthorizationRequest.AuthorizationRequestBuilder>) b -> b.mti(null)),
            arguments("stan", (UnaryOperator<AuthorizationRequest.AuthorizationRequestBuilder>) b -> b.stan(" ")),
            arguments("pan", (UnaryOperator<AuthorizationRequest.AuthorizationRequestBuilder>) b -> b.pan(null)),
            arguments("processingCode", (UnaryOperator<AuthorizationRequest.AuthorizationRequestBuilder>) b -> b.processingCode("")),
            arguments("currencyCode", (UnaryOperator<AuthorizationRequest.AuthorizationRequestBuilder>) b -> b.currencyCode(null)),
            arguments("transmissionDateTime", (UnaryOperator<AuthorizationRequest.AuthorizationRequestBuilder>) b -> b.transmissionDateTime(null)),
            arguments("terminalId", (UnaryOperator<AuthorizationRequest.AuthorizationRequestBuilder>) b -> b.terminalId(null)),
            arguments("merchantId", (UnaryOperator<AuthorizationRequest.AuthorizationRequestBuilder>) b -> b.merchantId(null)),
            arguments("mcc", (UnaryOperator<AuthorizationRequest.AuthorizationRequestBuilder>) b -> b.mcc(null)),
            arguments("acquirerId", (UnaryOperator<AuthorizationRequest.AuthorizationRequestBuilder>) b -> b.acquirerId(null)),
            arguments("amount", (UnaryOperator<AuthorizationRequest.AuthorizationRequestBuilder>) b -> b.amount(null))
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {"0200", "0110", "100"})
    void shouldRejectWhenMtiIsNot0100(String mti) {
        // Arrange
        var request = validBuilder().mti(mti).build();

        // Act + Assert
        assertThatThrownBy(() -> validator.validate(request))
            .isInstanceOf(TransactionValidationException.class)
            .hasMessageContaining("mti");
    }

    @ParameterizedTest
    @ValueSource(strings = {"400000123456789", "40000012345678901", "40000012345678ab", "4000 0012 3456 78"})
    void shouldRejectWhenPanIsNotSixteenDigits(String pan) {
        // Arrange
        var request = validBuilder().pan(pan).build();

        // Act + Assert
        assertThatThrownBy(() -> validator.validate(request))
            .isInstanceOf(TransactionValidationException.class)
            .hasMessageContaining("pan");
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "-0.01", "-100"})
    void shouldRejectWhenAmountIsNotPositive(String amount) {
        // Arrange
        var request = validBuilder().amount(new BigDecimal(amount)).build();

        // Act + Assert
        assertThatThrownBy(() -> validator.validate(request))
            .isInstanceOf(TransactionValidationException.class)
            .hasMessageContaining("amount");
    }

    @ParameterizedTest
    @ValueSource(strings = {"64", "6430"})
    void shouldRejectWhenCurrencyCodeLengthIsNotThree(String currency) {
        // Arrange
        var request = validBuilder().currencyCode(currency).build();

        // Act + Assert
        assertThatThrownBy(() -> validator.validate(request))
            .isInstanceOf(TransactionValidationException.class)
            .hasMessageContaining("currencyCode");
    }

    @ParameterizedTest
    @ValueSource(strings = {"504", "50455", "50A5"})
    void shouldRejectWhenMccIsNotFourDigits(String mcc) {
        // Arrange
        var request = validBuilder().mcc(mcc).build();

        // Act + Assert
        assertThatThrownBy(() -> validator.validate(request))
            .isInstanceOf(TransactionValidationException.class)
            .hasMessageContaining("mcc");
    }

    @ParameterizedTest
    @NullAndEmptySource
    void shouldRejectWhenMerchantIdNullOrEmpty(String merchantId) {
        // Arrange
        var request = validBuilder().merchantId(merchantId).build();

        // Act + Assert
        assertThatThrownBy(() -> validator.validate(request))
            .isInstanceOf(TransactionValidationException.class)
            .hasMessageContaining("merchantId");
    }
}
