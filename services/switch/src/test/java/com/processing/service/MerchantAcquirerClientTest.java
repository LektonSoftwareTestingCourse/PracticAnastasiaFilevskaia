package com.processing.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.io.IOException;
import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class MerchantAcquirerClientTest {

    private static final String FEE_URL = "http://merchant-acquirer/api/simulator/merchant/fee";

    private MockRestServiceServer server;
    private MerchantAcquirerClient client;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        client = new MerchantAcquirerClient(SwitchTestData.properties(), builder.build());
    }

    @Test
    void shouldReturnFeeWhenMerchantAcquirerAnswers() {
        // Arrange
        server.expect(requestTo(FEE_URL))
                .andExpect(method(HttpMethod.POST))
                .andExpect(jsonPath("$.stan").value(SwitchTestData.STAN))
                .andExpect(jsonPath("$.terminalId").value("TERM0001"))
                .andRespond(withSuccess("{\"acquirerFee\": 12.50}", MediaType.APPLICATION_JSON));

        // Act
        BigDecimal fee = client.fetchAcquiringFee(
                SwitchTestData.TRANSMISSION_TIME, SwitchTestData.STAN, SwitchTestData.PAN,
                "TERM0001", new BigDecimal("1000"));

        // Assert
        assertThat(fee).isEqualByComparingTo("12.50");
        server.verify();
    }

    @Test
    void shouldReturnNullWhenResponseBodyIsEmpty() {
        // Arrange
        server.expect(requestTo(FEE_URL))
                .andRespond(withSuccess("null", MediaType.APPLICATION_JSON));

        // Act
        BigDecimal fee = client.fetchAcquiringFee(
                SwitchTestData.TRANSMISSION_TIME, SwitchTestData.STAN, SwitchTestData.PAN,
                "TERM0001", new BigDecimal("1000"));

        // Assert
        assertThat(fee).isNull();
    }

    @Test
    void shouldReturnNullWhenMerchantAcquirerFailsWithServerError() {
        // Arrange
        server.expect(requestTo(FEE_URL)).andRespond(withServerError());

        // Act
        BigDecimal fee = client.fetchAcquiringFee(
                SwitchTestData.TRANSMISSION_TIME, SwitchTestData.STAN, SwitchTestData.PAN,
                "TERM0001", new BigDecimal("1000"));

        // Assert
        assertThat(fee).isNull();
    }

    @Test
    void shouldReturnNullWhenMerchantAcquirerIsUnreachable() {
        // Arrange
        server.expect(requestTo(FEE_URL)).andRespond(request -> {
            throw new IOException("connection refused");
        });

        // Act
        BigDecimal fee = client.fetchAcquiringFee(
                SwitchTestData.TRANSMISSION_TIME, SwitchTestData.STAN, SwitchTestData.PAN,
                "TERM0001", new BigDecimal("1000"));

        // Assert
        assertThat(fee).isNull();
    }
}
