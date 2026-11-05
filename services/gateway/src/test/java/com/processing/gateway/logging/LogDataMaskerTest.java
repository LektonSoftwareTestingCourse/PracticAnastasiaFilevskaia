package com.processing.gateway.logging;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;

class LogDataMaskerTest {

    private final LogDataMasker masker = new LogDataMasker();

    @Test
    void shouldMaskMiddleDigitsOfPan() {
        // Arrange
        var body = "{\"pan\":\"4000001234567890\",\"amount\":100}";

        // Act
        var result = masker.maskData(body);

        // Assert
        assertThat(result).isEqualTo("{\"pan\":\"400000****7890\",\"amount\":100}");
    }

    @ParameterizedTest
    @CsvSource({"123", "1234"})
    void shouldMaskCvvOfAnyLength(String cvv) {
        // Arrange
        var body = "{\"cvv\":\"" + cvv + "\"}";

        // Act
        var result = masker.maskData(body);

        // Assert
        assertThat(result).isEqualTo("{\"cvv\":\"***\"}");
    }

    @Test
    void shouldMaskPanRegardlessOfFieldNameCaseAndSpaces() {
        // Arrange
        var body = "{\"PAN\" : \"4000001234567890\"}";

        // Act
        var result = masker.maskData(body);

        // Assert
        assertThat(result).doesNotContain("4000001234567890").contains("400000****7890");
    }

    @Test
    void shouldLeaveTextWithoutSensitiveDataUnchanged() {
        // Arrange
        var body = "{\"amount\":100,\"currencyCode\":\"643\"}";

        // Act
        var result = masker.maskData(body);

        // Assert
        assertThat(result).isEqualTo(body);
    }
}
