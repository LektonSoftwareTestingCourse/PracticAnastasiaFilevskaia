package com.processing.config;

import com.processing.service.SwitchTestData;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.retry.Retry;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.web.client.RestClient;

import static org.assertj.core.api.Assertions.assertThat;

class SwitchConfigurationTest {

    private final RabbitMQConfig rabbitConfig = new RabbitMQConfig();

    @Test
    void shouldDeclareDurableTopicExchangeForTransactions() {
        // Act
        TopicExchange exchange = rabbitConfig.smpTransactionsExchange();

        // Assert
        assertThat(exchange.getName()).isEqualTo("smp.transactions");
        assertThat(exchange.isDurable()).isTrue();
    }

    @Test
    void shouldDeclareTransactionLogQueueWithDeadLetterRouting() {
        // Act
        Queue queue = rabbitConfig.transactionLogQueue();

        // Assert
        assertThat(queue.getName()).isEqualTo("transaction-log");
        assertThat(queue.isDurable()).isTrue();
        assertThat(queue.getArguments())
                .containsEntry("x-dead-letter-exchange", "smp.transactions.dlx")
                .containsEntry("x-dead-letter-routing-key", "transaction-log");
    }

    @Test
    void shouldBindTransactionLogQueueByRoutingKey() {
        // Act
        Binding binding = rabbitConfig.transactionLogBinding(
                rabbitConfig.smpTransactionsExchange(), rabbitConfig.transactionLogQueue());

        // Assert
        assertThat(binding.getRoutingKey()).isEqualTo("transaction.log");
        assertThat(binding.getDestination()).isEqualTo("transaction-log");
        assertThat(binding.getExchange()).isEqualTo("smp.transactions");
    }

    @Test
    void shouldDeclareDeadLetterQueueWithSixtySecondsTtl() {
        // Act
        Queue dlq = rabbitConfig.transactionLogDlq();
        DirectExchange dlx = rabbitConfig.smpTransactionsDlx();
        Binding binding = rabbitConfig.dlqBinding(dlx, dlq);

        // Assert
        assertThat(dlq.getName()).isEqualTo("transaction-log-dlq");
        assertThat(dlq.getArguments()).containsEntry("x-message-ttl", 60_000);
        assertThat(dlx.getName()).isEqualTo("smp.transactions.dlx");
        assertThat(binding.getRoutingKey()).isEqualTo("transaction-log");
    }

    @Test
    void shouldCreateResilienceBeansFromProperties() {
        // Arrange
        Resilience4jConfig config = new Resilience4jConfig();

        // Act
        Retry retry = config.authorizationRetry(SwitchTestData.properties());
        CircuitBreaker circuitBreaker = config.authorizationCircuitBreaker(SwitchTestData.properties());

        // Assert
        assertThat(retry.getRetryConfig().getMaxAttempts()).isEqualTo(3);
        assertThat(circuitBreaker.getName()).isEqualTo("authorization");
    }

    @Test
    void shouldCreateRestClientFromHttpProperties() {
        // Act
        RestClient restClient = new RestClientFactory().restClient(SwitchTestData.properties());

        // Assert
        assertThat(restClient).isNotNull();
    }
}
