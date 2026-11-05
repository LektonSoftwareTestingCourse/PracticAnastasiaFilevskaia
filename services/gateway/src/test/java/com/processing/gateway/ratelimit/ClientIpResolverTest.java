package com.processing.gateway.ratelimit;

import org.junit.jupiter.api.Test;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.UnknownHostException;

import static org.assertj.core.api.Assertions.assertThat;

class ClientIpResolverTest {

    private final ClientIpResolver resolver = new ClientIpResolver();

    @Test
    void shouldTakeFirstAddressFromForwardedForHeader() {
        // Arrange
        var exchange = MockServerWebExchange.from(MockServerHttpRequest.get("/")
            .header("X-Forwarded-For", " 1.1.1.1 , 2.2.2.2")
            .header("X-Real-IP", "3.3.3.3")
            .build());

        // Act
        var ip = resolver.resolve(exchange);

        // Assert
        assertThat(ip).isEqualTo("1.1.1.1");
    }

    @Test
    void shouldUseRealIpHeaderWhenForwardedForAbsent() {
        // Arrange
        var exchange = MockServerWebExchange.from(MockServerHttpRequest.get("/")
            .header("X-Real-IP", " 3.3.3.3 ")
            .build());

        // Act
        var ip = resolver.resolve(exchange);

        // Assert
        assertThat(ip).isEqualTo("3.3.3.3");
    }

    @Test
    void shouldUseRemoteAddressWhenNoHeaders() throws UnknownHostException {
        // Arrange
        var remote = new InetSocketAddress(InetAddress.getByAddress(new byte[]{10, 1, 2, 3}), 8080);
        var exchange = MockServerWebExchange.from(MockServerHttpRequest.get("/").remoteAddress(remote).build());

        // Act
        var ip = resolver.resolve(exchange);

        // Assert
        assertThat(ip).isEqualTo("10.1.2.3");
    }

    @Test
    void shouldReturnUnknownWhenNothingAvailable() {
        // Arrange
        var exchange = MockServerWebExchange.from(MockServerHttpRequest.get("/").build());

        // Act
        var ip = resolver.resolve(exchange);

        // Assert
        assertThat(ip).isEqualTo("unknown");
    }

    @Test
    void shouldIgnoreBlankForwardedForHeader() {
        // Arrange
        var exchange = MockServerWebExchange.from(MockServerHttpRequest.get("/")
            .header("X-Forwarded-For", "  ")
            .header("X-Real-IP", "3.3.3.3")
            .build());

        // Act
        var ip = resolver.resolve(exchange);

        // Assert
        assertThat(ip).isEqualTo("3.3.3.3");
    }
}
