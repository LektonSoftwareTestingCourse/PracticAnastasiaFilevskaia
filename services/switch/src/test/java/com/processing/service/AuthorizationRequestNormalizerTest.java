package com.processing.service;

import com.processing.common.dto.authorization.AuthorizationRequest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

class AuthorizationRequestNormalizerTest {

    @ParameterizedTest(name = "terminalId={0} -> {1}")
    @CsvSource({
            "TERM0001,     TERM0001",
            "TERM000123,   TERM0001",
            "TERM1,        TERM1000"
    })
    void shouldFitTerminalIdToEightCharacters(String terminalId, String expected) {
        // Act
        String result = AuthorizationRequestNormalizer.normalizeTerminalId(terminalId);

        // Assert
        assertThat(result).isEqualTo(expected);
    }

    @ParameterizedTest(name = "terminalId=''{0}''")
    @NullAndEmptySource
    @ValueSource(strings = {" "})
    void shouldKeepTerminalIdAsIsWhenItIsNullOrBlank(String terminalId) {
        // Act
        String result = AuthorizationRequestNormalizer.normalizeTerminalId(terminalId);

        // Assert
        assertThat(result).isEqualTo(terminalId);
    }

    @ParameterizedTest(name = "merchantId={0} -> {1}")
    @CsvSource({
            "MERCH0000000002,       MERCH0000000002",
            "MERCH00000000002,      MERCH0000000002",
            "ABCDE00000000002,      ABCDE0000000000",
            "MERCH10000000002,      MERCH1000000000",
            "MERCH000000000000002,  MERCH0000000000",
            "MERCH2,                MERCH2000000000"
    })
    void shouldFitMerchantIdToFifteenCharacters(String merchantId, String expected) {
        // Act
        String result = AuthorizationRequestNormalizer.normalizeMerchantId(merchantId);

        // Assert
        assertThat(result).isEqualTo(expected);
    }

    @ParameterizedTest(name = "merchantId=''{0}''")
    @NullAndEmptySource
    @ValueSource(strings = {"   "})
    void shouldKeepMerchantIdAsIsWhenItIsNullOrBlank(String merchantId) {
        // Act
        String result = AuthorizationRequestNormalizer.normalizeMerchantId(merchantId);

        // Assert
        assertThat(result).isEqualTo(merchantId);
    }

    @Test
    void shouldNormalizeOnlyTerminalAndMerchantWhenNormalizingRequest() {
        // Arrange
        AuthorizationRequest request = SwitchTestData.request().withIssuerId("ISS001");
        AuthorizationRequest shortIds = AuthorizationRequest.builder()
                .mti(request.mti()).stan(request.stan()).pan(request.pan())
                .processingCode(request.processingCode()).amount(request.amount())
                .currencyCode(request.currencyCode())
                .transmissionDateTime(request.transmissionDateTime())
                .terminalId("T1").terminalType(request.terminalType())
                .merchantId("MERCH2").mcc(request.mcc())
                .acquirerId(request.acquirerId()).issuerId(request.issuerId())
                .build();

        // Act
        AuthorizationRequest result = AuthorizationRequestNormalizer.normalize(shortIds);

        // Assert
        assertThat(result.terminalId()).isEqualTo("T1000000");
        assertThat(result.merchantId()).isEqualTo("MERCH2000000000");
        assertThat(result.pan()).isEqualTo(request.pan());
        assertThat(result.issuerId()).isEqualTo("ISS001");
        assertThat(result.amount()).isEqualByComparingTo(request.amount());
    }
}
