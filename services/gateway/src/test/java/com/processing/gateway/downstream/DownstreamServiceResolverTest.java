package com.processing.gateway.downstream;

import com.processing.gateway.properties.GatewayRouteProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class DownstreamServiceResolverTest {

    private DownstreamServiceResolver resolver;

    private static GatewayRouteProperties.RouteDefinition route(String serviceName, String... predicates) {
        var route = new GatewayRouteProperties.RouteDefinition();
        route.setId(serviceName);
        route.setMetadata(Map.of("serviceName", serviceName));
        route.setPredicates(List.of(predicates));
        return route;
    }

    private static GatewayRouteProperties.RouteDefinition namelessRoute(String... predicates) {
        var route = new GatewayRouteProperties.RouteDefinition();
        route.setId("no-name");
        route.setPredicates(List.of(predicates));
        return route;
    }

    @BeforeEach
    void setUp() {
        var properties = new GatewayRouteProperties();
        properties.setRoutes(List.of(
            route("authorization", "Path=/api/v1/authorize, /api/v1/auth/**"),
            route("card-management", "Path=/api/cards/**"),
            namelessRoute("Path=/api/nameless/**"),
            route("only-method", "Method=GET")
        ));
        resolver = new DownstreamServiceResolver(properties);
    }

    @ParameterizedTest
    @CsvSource({
        "/api/v1/authorize, authorization",
        "/api/v1/auth/check, authorization",
        "/api/cards/4000001234567890, card-management"
    })
    void shouldResolveServiceNameByPath(String path, String expected) {
        // Arrange + Act
        var result = resolver.resolve(path);

        // Assert
        assertThat(result).contains(expected);
    }

    @ParameterizedTest
    @CsvSource({"/api/unknown", "/api/nameless/x"})
    void shouldReturnEmptyWhenNoRouteMatches(String path) {
        // Arrange + Act
        var result = resolver.resolve(path);

        // Assert
        assertThat(result).isEmpty();
    }
}
