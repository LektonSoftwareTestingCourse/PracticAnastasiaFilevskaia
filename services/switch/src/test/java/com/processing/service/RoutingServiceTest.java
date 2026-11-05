package com.processing.service;

import com.processing.exception.UnknownBinException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RoutingServiceTest {

    private RoutingService routingService;

    @BeforeEach
    void setUp() {
        routingService = new RoutingService(SwitchTestData.properties());
    }

    @ParameterizedTest(name = "pan={0} -> issuer={1}")
    @CsvSource({
            "4000000000000000, ISS001",
            "4000010000000000, ISS002",
            "4000040000000009, ISS005"
    })
    void shouldReturnIssuerWhenBinIsInRoutingTable(String pan, String expectedIssuer) {
        // Act
        String issuerId = routingService.getIssuerIdByPan(pan);

        // Assert
        assertThat(issuerId).isEqualTo(expectedIssuer);
    }

    @Test
    void shouldReturnIssuerWhenPanLengthIsExactlySix() {
        // Act
        String issuerId = routingService.getIssuerIdByPan("400000");

        // Assert
        assertThat(issuerId).isEqualTo("ISS001");
    }

    @ParameterizedTest(name = "pan={0}")
    @ValueSource(strings = {"4000050000000000", "9999990000000000", "4000020000000000"})
    void shouldThrowUnknownBinWhenBinIsNotInRoutingTable(String pan) {
        // Act + Assert
        assertThatThrownBy(() -> routingService.getIssuerIdByPan(pan))
                .isInstanceOf(UnknownBinException.class)
                .hasMessageContaining(pan.substring(0, 6));
    }

    @ParameterizedTest(name = "pan=''{0}''")
    @NullAndEmptySource
    @ValueSource(strings = {"4", "40000"})
    void shouldThrowUnknownBinWhenPanIsNullOrShorterThanSix(String pan) {
        // Act + Assert
        assertThatThrownBy(() -> routingService.getIssuerIdByPan(pan))
                .isInstanceOf(UnknownBinException.class)
                .hasMessageContaining("null-or-short");
    }
}
