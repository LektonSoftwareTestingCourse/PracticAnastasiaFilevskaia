package com.processing.cardmanagement.services;

import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;

class LuhnValidatorTest {

    private final LuhnValidator validator = new LuhnValidator();

    @ParameterizedTest
    @CsvSource({
        "4111111111111111, true",
        "5500005555555559, true",
        "4111111111111112, false",
        "4000001234567890, false"
    })
    void shouldValidatePanByLuhnAlgorithm(String pan, boolean expected) {
        // Arrange + Act
        var result = validator.isValid(pan);

        // Assert
        assertThat(result).isEqualTo(expected);
    }

    @Test
    void shouldGeneratePanWithGivenBinAndValidLength() {
        // Arrange
        var bin = "400000";

        // Act
        var pan = validator.generatePan(bin);

        // Assert
        assertThat(pan).startsWith(bin).hasSize(16).containsOnlyDigits();
    }

    @RepeatedTest(20)
    void shouldGenerateLuhnValidPan() {
        // Arrange + Act
        var pan = validator.generatePan("400000");

        // Assert
        assertThat(validator.isValid(pan)).isTrue();
    }
}
