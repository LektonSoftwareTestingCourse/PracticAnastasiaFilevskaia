package com.processing.authorization.services;

import com.processing.authorization.repositories.LimitUsageRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CleanupServiceImplTest {

    @Mock
    private LimitUsageRepository limitUsageRepository;

    @Test
    void shouldDeleteWholePreviousMonthWhenCleaning() {
        // Arrange
        CleanupServiceImpl service = new CleanupServiceImpl(limitUsageRepository);

        // Act
        service.cleanPreviousMonthRecords();

        // Assert
        ArgumentCaptor<LocalDate> from = ArgumentCaptor.forClass(LocalDate.class);
        ArgumentCaptor<LocalDate> to = ArgumentCaptor.forClass(LocalDate.class);
        verify(limitUsageRepository).deleteByUsageDateBetween(from.capture(), to.capture());
        assertThat(from.getValue().getDayOfMonth()).isEqualTo(1);
        assertThat(to.getValue()).isEqualTo(from.getValue().plusMonths(1).minusDays(1));
    }

    @Test
    void shouldNotPropagateExceptionWhenDeletionFails() {
        // Arrange
        when(limitUsageRepository.deleteByUsageDateBetween(any(), any()))
                .thenThrow(new IllegalStateException("db down"));
        CleanupServiceImpl service = new CleanupServiceImpl(limitUsageRepository);

        // Act + Assert
        assertThatCode(service::cleanPreviousMonthRecords).doesNotThrowAnyException();
    }
}
