package com.processing.cardmanagement.services;

import com.processing.cardmanagement.events.CardEventNotifier;
import com.processing.cardmanagement.events.CardServiceCreationEvent;
import com.processing.cardmanagement.events.CardServiceDeletionEvent;
import com.processing.cardmanagement.events.CardServicePatchEvent;
import com.processing.cardmanagement.events.CardServiceReserveEvent;
import com.processing.cardmanagement.events.CardServiceRollbackEvent;
import com.processing.cardmanagement.events.CardsAmountUpdatedEvent;
import com.processing.cardmanagement.exceptions.CardNotFoundException;
import com.processing.cardmanagement.exceptions.InsufficientFundsException;
import com.processing.cardmanagement.exceptions.MassiveCardCreationCollisionException;
import com.processing.cardmanagement.exceptions.OutOfRetriesException;
import com.processing.cardmanagement.exceptions.ReservationAlreadyExistsException;
import com.processing.cardmanagement.exceptions.ReservationNotFoundException;
import com.processing.cardmanagement.exceptions.RollbackAlreadySatisfiedException;
import com.processing.cardmanagement.exceptions.TooLargeLimitException;
import com.processing.cardmanagement.models.Card;
import com.processing.cardmanagement.models.CardStatus;
import com.processing.cardmanagement.models.Reservation;
import com.processing.cardmanagement.models.ReservationRollback;
import com.processing.cardmanagement.options.CardServiceDefaults;
import com.processing.cardmanagement.options.CardServiceSettings;
import com.processing.cardmanagement.repositories.CardRepository;
import com.processing.cardmanagement.repositories.ReservationRepository;
import com.processing.cardmanagement.repositories.ReservationRollbackRepository;
import com.processing.cardmanagement.services.retries.RetryServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static com.processing.cardmanagement.models.CardTestData.BALANCE;
import static com.processing.cardmanagement.models.CardTestData.BIN;
import static com.processing.cardmanagement.models.CardTestData.DAILY_LIMIT;
import static com.processing.cardmanagement.models.CardTestData.ISSUER_ID;
import static com.processing.cardmanagement.models.CardTestData.MONTHLY_LIMIT;
import static com.processing.cardmanagement.models.CardTestData.OTHER_PAN;
import static com.processing.cardmanagement.models.CardTestData.PAN;
import static com.processing.cardmanagement.models.CardTestData.RRN;
import static com.processing.cardmanagement.models.CardTestData.activeCard;
import static com.processing.cardmanagement.models.CardTestData.cardWithStatus;
import static com.processing.cardmanagement.models.CardTestData.directRunner;
import static com.processing.cardmanagement.models.CardTestData.draft;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CardServiceImplTest {

    private static final int VALIDITY_YEARS = 3;
    private static final int MAX_PAGE_LIMIT = 100;
    private static final int RETRIES = 2;
    private static final int DEFAULT_LIMIT = 10;
    private static final long DEFAULT_OFFSET = 0L;

    @Mock
    private CardRepository cardRepository;
    @Mock
    private ReservationRepository reservationRepository;
    @Mock
    private ReservationRollbackRepository reservationRollbackRepository;
    @Mock
    private PanGenerator panGenerator;
    @Mock
    private CardEventNotifier eventNotifier;
    @Mock
    private BinIssuerService binIssuerService;

    private CardServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new CardServiceImpl(
            cardRepository,
            reservationRepository,
            reservationRollbackRepository,
            new TestSettings(VALIDITY_YEARS, MAX_PAGE_LIMIT, RETRIES),
            new TestDefaults(DEFAULT_LIMIT, DEFAULT_OFFSET),
            panGenerator,
            eventNotifier,
            binIssuerService,
            new RetryServiceImpl(),
            directRunner()
        );
    }

    // ---------- createCard ----------

    @Test
    void shouldSaveActiveCardWithIssuerAndGeneratedPanWhenCreateCard() {
        // Arrange
        when(binIssuerService.getIssuerId(BIN)).thenReturn(ISSUER_ID);
        when(panGenerator.generatePan(BIN)).thenReturn(PAN);
        when(cardRepository.create(any(Card.class))).thenAnswer(inv -> inv.getArgument(0));

        // Act
        var result = service.createCard(BIN, "IVAN IVANOV", "643", DAILY_LIMIT, MONTHLY_LIMIT, BALANCE);

        // Assert
        assertThat(result.pan()).isEqualTo(PAN);
        assertThat(result.issuerId()).isEqualTo(ISSUER_ID);
        assertThat(result.status()).isEqualTo(CardStatus.ACTIVE);
        verify(eventNotifier).notifyListeners(new CardServiceCreationEvent(1));
    }

    @Test
    void shouldRetryWithNewPanWhenFirstSaveFails() {
        // Arrange
        when(binIssuerService.getIssuerId(BIN)).thenReturn(ISSUER_ID);
        when(panGenerator.generatePan(BIN)).thenReturn(PAN, OTHER_PAN);
        when(cardRepository.create(any(Card.class)))
            .thenThrow(new IllegalStateException("PAN collision"))
            .thenAnswer(inv -> inv.getArgument(0));

        // Act
        var result = service.createCard(BIN, "IVAN IVANOV", "643", DAILY_LIMIT, MONTHLY_LIMIT, BALANCE);

        // Assert
        assertThat(result.pan()).isEqualTo(OTHER_PAN);
    }

    @Test
    void shouldThrowOutOfRetriesAndSkipEventWhenEverySaveFails() {
        // Arrange
        when(binIssuerService.getIssuerId(BIN)).thenReturn(ISSUER_ID);
        when(panGenerator.generatePan(BIN)).thenReturn(PAN);
        when(cardRepository.create(any(Card.class))).thenThrow(new IllegalStateException("collision"));

        // Act + Assert
        assertThatThrownBy(() -> service.createCard(BIN, "IVAN", "643", DAILY_LIMIT, MONTHLY_LIMIT, BALANCE))
            .isInstanceOf(OutOfRetriesException.class);
        verifyNoInteractions(eventNotifier);
    }

    // ---------- createCards ----------

    @Test
    void shouldSaveAllCardsAtOnceWhenNoCollision() {
        // Arrange
        when(panGenerator.generatePan(BIN)).thenReturn(PAN);
        when(binIssuerService.getIssuerId(BIN)).thenReturn(ISSUER_ID);
        when(cardRepository.createAll(any())).thenAnswer(inv -> inv.getArgument(0));

        // Act
        var result = service.createCards(List.of(draft()));

        // Assert
        assertThat(result).hasSize(1);
        verify(cardRepository, never()).create(any());
        verify(eventNotifier).notifyListeners(new CardServiceCreationEvent(1));
    }

    @Test
    void shouldSaveCardsOneByOneWhenBatchCollides() {
        // Arrange
        when(panGenerator.generatePan(BIN)).thenReturn(PAN, OTHER_PAN);
        when(binIssuerService.getIssuerId(BIN)).thenReturn(ISSUER_ID);
        when(cardRepository.createAll(any())).thenThrow(new MassiveCardCreationCollisionException());
        when(cardRepository.create(any(Card.class))).thenAnswer(inv -> inv.getArgument(0));

        // Act
        var result = service.createCards(List.of(draft()));

        // Assert
        assertThat(result).hasSize(1);
        assertThat(result.get(0).pan()).isEqualTo(OTHER_PAN);
        verify(eventNotifier).notifyListeners(new CardServiceCreationEvent(1));
    }

    // ---------- getCard / getCards ----------

    @Test
    void shouldReturnCardWhenFound() {
        // Arrange
        var card = activeCard();
        when(cardRepository.findByPan(PAN)).thenReturn(Optional.of(card));

        // Act
        var result = service.getCard(PAN);

        // Assert
        assertThat(result).isEqualTo(card);
    }

    @Test
    void shouldThrowNotFoundWhenCardMissing() {
        // Arrange
        when(cardRepository.findByPan(PAN)).thenReturn(Optional.empty());

        // Act + Assert
        assertThatThrownBy(() -> service.getCard(PAN)).isInstanceOf(CardNotFoundException.class);
    }

    @Test
    void shouldUseDefaultPagingWhenLimitAndOffsetAreNull() {
        // Arrange
        var cards = List.of(activeCard());
        when(cardRepository.findCards(DEFAULT_LIMIT, DEFAULT_OFFSET, null, null, null, null, null))
            .thenReturn(cards);

        // Act
        var result = service.getCards(null, null, null, null, null, null, null);

        // Assert
        assertThat(result).isEqualTo(cards);
    }

    @Test
    void shouldUseGivenPagingAndFiltersWhenProvided() {
        // Arrange
        var cards = List.of(activeCard());
        when(cardRepository.findCards(5, 20L, CardStatus.ACTIVE, BIN, ISSUER_ID, null, null))
            .thenReturn(cards);

        // Act
        var result = service.getCards(5, 20L, CardStatus.ACTIVE, BIN, ISSUER_ID, null, null);

        // Assert
        assertThat(result).isEqualTo(cards);
    }

    @Test
    void shouldAcceptLimitEqualToMaximum() {
        // Arrange
        when(cardRepository.findCards(MAX_PAGE_LIMIT, DEFAULT_OFFSET, null, null, null, null, null))
            .thenReturn(List.of());

        // Act
        var result = service.getCards(MAX_PAGE_LIMIT, null, null, null, null, null, null);

        // Assert
        assertThat(result).isEmpty();
    }

    @Test
    void shouldThrowTooLargeLimitWhenLimitAboveMaximum() {
        // Arrange
        var tooLarge = MAX_PAGE_LIMIT + 1;

        // Act + Assert
        assertThatThrownBy(() -> service.getCards(tooLarge, null, null, null, null, null, null))
            .isInstanceOf(TooLargeLimitException.class);
        verifyNoInteractions(cardRepository);
    }

    // ---------- patchCard ----------

    @Test
    void shouldUpdateOnlyProvidedFieldsWhenPatchCard() {
        // Arrange
        var card = activeCard();
        when(cardRepository.findByPanForUpdate(PAN)).thenReturn(Optional.of(card));
        when(cardRepository.update(any(Card.class))).thenAnswer(inv -> inv.getArgument(0));

        // Act
        var result = service.patchCard(PAN, CardStatus.BLOCKED, null, null, new BigDecimal("42.00"));

        // Assert
        assertThat(result.status()).isEqualTo(CardStatus.BLOCKED);
        assertThat(result.dailyLimit()).isEqualByComparingTo(card.dailyLimit());
        assertThat(result.monthlyLimit()).isEqualByComparingTo(card.monthlyLimit());
        assertThat(result.availableBalance()).isEqualByComparingTo("42.00");
        verify(eventNotifier).notifyListeners(new CardServicePatchEvent(PAN));
    }

    @Test
    void shouldKeepAllFieldsWhenPatchHasNoValues() {
        // Arrange
        var card = activeCard();
        when(cardRepository.findByPanForUpdate(PAN)).thenReturn(Optional.of(card));
        when(cardRepository.update(any(Card.class))).thenAnswer(inv -> inv.getArgument(0));

        // Act
        var result = service.patchCard(PAN, null, null, null, null);

        // Assert
        assertThat(result).isEqualTo(card);
    }

    @Test
    void shouldThrowNotFoundWhenPatchMissingCard() {
        // Arrange
        when(cardRepository.findByPanForUpdate(PAN)).thenReturn(Optional.empty());

        // Act + Assert
        assertThatThrownBy(() -> service.patchCard(PAN, CardStatus.BLOCKED, null, null, null))
            .isInstanceOf(CardNotFoundException.class);
        verify(cardRepository, never()).update(any());
    }

    // ---------- deleteCard ----------

    @Test
    void shouldMarkCardDeletedAndNotifyWhenDeleteCard() {
        // Arrange
        when(cardRepository.findByPanForUpdate(PAN)).thenReturn(Optional.of(activeCard()));

        // Act
        service.deleteCard(PAN);

        // Assert
        var captor = ArgumentCaptor.forClass(Card.class);
        verify(cardRepository).update(captor.capture());
        assertThat(captor.getValue().status()).isEqualTo(CardStatus.DELETED);
        verify(eventNotifier).notifyListeners(new CardServiceDeletionEvent(PAN));
    }

    @Test
    void shouldThrowAndSkipUpdateWhenDeleteAlreadyDeletedCard() {
        // Arrange
        when(cardRepository.findByPanForUpdate(PAN))
            .thenReturn(Optional.of(cardWithStatus(CardStatus.DELETED)));

        // Act + Assert
        assertThatThrownBy(() -> service.deleteCard(PAN)).isInstanceOf(IllegalStateException.class);
        verify(cardRepository, never()).update(any());
        verifyNoInteractions(eventNotifier);
    }

    // ---------- count ----------

    @Test
    void shouldReturnTotalAndNotifyWhenCountAllCards() {
        // Arrange
        when(cardRepository.countAllCards()).thenReturn(7L);

        // Act
        var result = service.countAllCardsAndUpdate();

        // Assert
        assertThat(result).isEqualTo(7L);
        verify(eventNotifier).notifyListeners(new CardsAmountUpdatedEvent(7L));
    }

    @Test
    void shouldDelegateFilteredCount() {
        // Arrange
        when(cardRepository.countCardsFiltered(CardStatus.ACTIVE, BIN, ISSUER_ID, null, null)).thenReturn(3L);

        // Act
        var result = service.countCardsFiltered(CardStatus.ACTIVE, BIN, ISSUER_ID, null, null);

        // Assert
        assertThat(result).isEqualTo(3L);
    }

    // ---------- reserve ----------

    @Test
    void shouldDecreaseBalanceAndNotifyWhenReserve() {
        // Arrange
        var amount = new BigDecimal("300.00");
        when(cardRepository.findByPanForUpdate(PAN)).thenReturn(Optional.of(activeCard()));
        when(reservationRepository.isUnique(RRN, PAN)).thenReturn(true);
        when(reservationRepository.save(any(Reservation.class))).thenAnswer(inv -> inv.getArgument(0));
        when(cardRepository.update(any(Card.class))).thenAnswer(inv -> inv.getArgument(0));

        // Act
        var result = service.reserve(PAN, amount, RRN);

        // Assert
        assertThat(result.availableBalance()).isEqualByComparingTo("700.00");
        verify(reservationRepository).save(any(Reservation.class));
        verify(eventNotifier).notifyListeners(new CardServiceReserveEvent(PAN, RRN, amount));
    }

    @Test
    void shouldThrowAlreadyExistsAndNotSaveWhenReservationIsNotUnique() {
        // Arrange
        when(cardRepository.findByPanForUpdate(PAN)).thenReturn(Optional.of(activeCard()));
        when(reservationRepository.isUnique(RRN, PAN)).thenReturn(false);

        // Act + Assert
        assertThatThrownBy(() -> service.reserve(PAN, BigDecimal.TEN, RRN))
            .isInstanceOf(ReservationAlreadyExistsException.class);
        verify(reservationRepository, never()).save(any());
        verify(cardRepository, never()).update(any());
    }

    @Test
    void shouldThrowInsufficientFundsWhenAmountAboveBalance() {
        // Arrange
        when(cardRepository.findByPanForUpdate(PAN)).thenReturn(Optional.of(activeCard()));

        // Act + Assert
        assertThatThrownBy(() -> service.reserve(PAN, BALANCE.add(BigDecimal.ONE), RRN))
            .isInstanceOf(InsufficientFundsException.class);
        verifyNoInteractions(reservationRepository);
    }

    @ParameterizedTest
    @EnumSource(value = CardStatus.class, names = "ACTIVE", mode = EnumSource.Mode.EXCLUDE)
    void shouldThrowIllegalStateWhenReserveOnNotActiveCard(CardStatus status) {
        // Arrange
        when(cardRepository.findByPanForUpdate(PAN)).thenReturn(Optional.of(cardWithStatus(status)));

        // Act + Assert
        assertThatThrownBy(() -> service.reserve(PAN, BigDecimal.TEN, RRN))
            .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void shouldThrowNotFoundWhenReserveOnMissingCard() {
        // Arrange
        when(cardRepository.findByPanForUpdate(PAN)).thenReturn(Optional.empty());

        // Act + Assert
        assertThatThrownBy(() -> service.reserve(PAN, BigDecimal.TEN, RRN))
            .isInstanceOf(CardNotFoundException.class);
    }

    // ---------- rollback ----------

    @Test
    void shouldReturnFundsMarkReservationRolledBackAndNotifyWhenRollback() {
        // Arrange
        var amount = new BigDecimal("300.00");
        var card = activeCard();
        var reservation = new Reservation(PAN, amount, RRN);
        when(cardRepository.findByPanForUpdate(PAN)).thenReturn(Optional.of(card));
        when(reservationRepository.findByRrnAndPanForUpdate(RRN, PAN)).thenReturn(Optional.of(reservation));
        when(reservationRollbackRepository.save(any(ReservationRollback.class)))
            .thenAnswer(inv -> inv.getArgument(0));
        when(cardRepository.update(any(Card.class))).thenAnswer(inv -> inv.getArgument(0));

        // Act
        var result = service.rollback(PAN, amount, RRN);

        // Assert
        assertThat(result.availableBalance()).isEqualByComparingTo("1300.00");
        var saved = ArgumentCaptor.forClass(Reservation.class);
        verify(reservationRepository).save(saved.capture());
        assertThat(saved.getValue().status().name()).isEqualTo("ROLLED_BACK");
        verify(eventNotifier).notifyListeners(new CardServiceRollbackEvent(PAN, RRN, amount));
    }

    @Test
    void shouldThrowReservationNotFoundWhenRollbackWithoutReservation() {
        // Arrange
        when(cardRepository.findByPanForUpdate(PAN)).thenReturn(Optional.of(activeCard()));
        when(reservationRepository.findByRrnAndPanForUpdate(RRN, PAN)).thenReturn(Optional.empty());

        // Act + Assert
        assertThatThrownBy(() -> service.rollback(PAN, BigDecimal.TEN, RRN))
            .isInstanceOf(ReservationNotFoundException.class);
        verifyNoInteractions(reservationRollbackRepository);
    }

    @Test
    void shouldThrowAlreadySatisfiedWhenReservationAlreadyRolledBack() {
        // Arrange
        var reservation = new Reservation(PAN, BigDecimal.TEN, RRN);
        var rolledBack = reservation.rolledBack(reservation.startRollback(BigDecimal.TEN));
        when(cardRepository.findByPanForUpdate(PAN)).thenReturn(Optional.of(activeCard()));
        when(reservationRepository.findByRrnAndPanForUpdate(RRN, PAN)).thenReturn(Optional.of(rolledBack));

        // Act + Assert
        assertThatThrownBy(() -> service.rollback(PAN, BigDecimal.TEN, RRN))
            .isInstanceOf(RollbackAlreadySatisfiedException.class);
        verify(cardRepository, never()).update(any());
    }

    // ---------- bulkUpdateStatus ----------

    @Test
    void shouldUpdateStatusOfCardsFoundByBins() {
        // Arrange
        when(cardRepository.findCardsByBinsForUpdate(List.of(BIN)))
            .thenReturn(List.of(activeCard(), activeCard()));

        // Act
        var updated = service.bulkUpdateStatus(List.of(BIN), null, CardStatus.BLOCKED);

        // Assert
        assertThat(updated).isEqualTo(2);
        verify(cardRepository, times(2)).update(any(Card.class));
    }

    @Test
    void shouldUpdateStatusOfCardsFoundByPans() {
        // Arrange
        when(cardRepository.findCardsByPansForUpdate(List.of(PAN))).thenReturn(List.of(activeCard()));

        // Act
        var updated = service.bulkUpdateStatus(null, List.of(PAN), CardStatus.INACTIVE);

        // Assert
        var captor = ArgumentCaptor.forClass(Card.class);
        verify(cardRepository).update(captor.capture());
        assertThat(updated).isEqualTo(1);
        assertThat(captor.getValue().status()).isEqualTo(CardStatus.INACTIVE);
    }

    @Test
    void shouldThrowWhenNeitherBinsNorPansProvided() {
        // Arrange + Act + Assert
        assertThatThrownBy(() -> service.bulkUpdateStatus(null, null, CardStatus.BLOCKED))
            .isInstanceOf(IllegalArgumentException.class);
        verifyNoInteractions(cardRepository);
    }

    @Test
    void shouldThrowWhenBothBinsAndPansProvided() {
        // Arrange + Act + Assert
        assertThatThrownBy(() -> service.bulkUpdateStatus(List.of(BIN), List.of(PAN), CardStatus.BLOCKED))
            .isInstanceOf(IllegalArgumentException.class);
        verifyNoInteractions(cardRepository);
    }

    private record TestSettings(int cardValidityPeriod, int maxPageLimit, int maxCardCreationRetries)
        implements CardServiceSettings {
    }

    private record TestDefaults(int pageLimit, long pageOffset) implements CardServiceDefaults {
        @Override
        public String currencyCode() {
            return "643";
        }

        @Override
        public BigDecimal dailyLimit() {
            return DAILY_LIMIT;
        }

        @Override
        public BigDecimal monthlyLimit() {
            return MONTHLY_LIMIT;
        }

        @Override
        public BigDecimal balance() {
            return BALANCE;
        }
    }
}
