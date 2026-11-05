package com.processing.authorization.client;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

class BinLookupClientTest {

    @ParameterizedTest(name = "pan=''{0}''")
    @NullAndEmptySource
    @ValueSource(strings = {"4", "40000"})
    void shouldReturnEmptyWithoutCallingBinLookupWhenPanIsNullOrShorterThanSix(String pan) {
        // Arrange
        BinLookupClient client = new BinLookupClient("http://bin-lookup:8080", 100, 100);

        // Act
        Optional<String> issuerId = client.getIssuerId(pan);

        // Assert
        assertThat(issuerId).isEmpty();
    }
}
