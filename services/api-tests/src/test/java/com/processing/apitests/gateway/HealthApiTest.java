package com.processing.apitests.gateway;

import com.processing.apitests.support.BaseApiTest;
import com.processing.apitests.support.Specs;
import io.restassured.http.ContentType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static io.restassured.RestAssured.given;
import static io.restassured.module.jsv.JsonSchemaValidator.matchesJsonSchemaInClasspath;
import static org.hamcrest.Matchers.aMapWithSize;
import static org.hamcrest.Matchers.equalTo;

@DisplayName("Gateway: GET /health")
class HealthApiTest extends BaseApiTest {

    @Test
    @DisplayName("200: статус ok, версия 1.0.0 и все четыре downstream-сервиса ok (api-spec.md §1)")
    void healthReportsAllDownstreamsOk() {
        // given
        var request = given().spec(Specs.GATEWAY);

        // when
        var response = request.when().get("/health");

        // then
        response.then()
                .statusCode(200)
                .contentType(ContentType.JSON)
                .body(matchesJsonSchemaInClasspath("schemas/health.json"))
                .body("status", equalTo("ok"))
                .body("service", equalTo("gateway"))
                .body("version", equalTo("1.0.0"))
                .body("services", aMapWithSize(4))
                .body("services.switch", equalTo("ok"))
                .body("services.authorization", equalTo("ok"))
                .body("services.cardManagement", equalTo("ok"))
                .body("services.logger", equalTo("ok"));
    }
}
