package com.processing.authorization.events;

import com.processing.authorization.listeners.AuthorizationEventListener;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class AuthorizationEventNotifierImplTest {

    @Mock
    private AuthorizationEventListener firstListener;

    @Mock
    private AuthorizationEventListener secondListener;

    @Test
    void shouldDeliverEventToEveryListenerWhenNotifying() {
        // Arrange
        AuthorizationEventNotifierImpl notifier =
                new AuthorizationEventNotifierImpl(List.of(firstListener, secondListener));
        AuthorizationEvent event = new AuthServiceAuthorizeEvent("4000001234567890");

        // Act
        notifier.notify(event);

        // Assert
        verify(firstListener).onEvent(event);
        verify(secondListener).onEvent(event);
    }
}
