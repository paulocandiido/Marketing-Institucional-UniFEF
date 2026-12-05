package com.mkservice.mkoperation.security;

import com.mkservice.mkoperation.service.AccessRevokedEvent;
import jakarta.servlet.http.HttpSessionEvent;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpSession;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ActiveSessionsTest {
    @org.junit.jupiter.api.Test
    void sixthLoginEvictsOnlyTheOldestSessionOfThatPerson(){
        var sessions=new ActiveSessions();var person=java.util.UUID.randomUUID();var opened=new java.util.ArrayList<org.springframework.mock.web.MockHttpSession>();
        for(int i=0;i<6;i++){var session=new org.springframework.mock.web.MockHttpSession();opened.add(session);sessions.register(person,session);}
        assertTrue(opened.get(0).isInvalid());
        for(int i=1;i<6;i++)assertFalse(opened.get(i).isInvalid());
    }

    private final ActiveSessions registry = new ActiveSessions();

    @Test
    void changingUserInTheSameSessionTransfersRevocationOwnership() {
        UUID firstUser = UUID.randomUUID();
        UUID secondUser = UUID.randomUUID();
        MockHttpSession session = new MockHttpSession();
        registry.register(firstUser, session);
        session.changeSessionId();
        registry.register(secondUser, session);

        registry.revoke(new AccessRevokedEvent(firstUser));
        assertFalse(session.isInvalid(), "Revogar o usuário anterior não deve encerrar a sessão do usuário atual");

        registry.revoke(new AccessRevokedEvent(secondUser));
        assertTrue(session.isInvalid(), "O usuário atual deve continuar sujeito à revogação");
    }

    @Test
    void registeringTheChangedSessionIdRemovesItsPreviousEntry() {
        UUID userId = UUID.randomUUID();
        CountingSession session = new CountingSession();
        registry.register(userId, session);
        session.changeSessionId();
        registry.register(userId, session);

        registry.revoke(new AccessRevokedEvent(userId));

        assertTrue(session.isInvalid());
        assertEquals(1, session.invalidationAttempts,
                "O registro antigo do mesmo objeto não deve causar uma segunda invalidação");
    }

    @Test
    void destroyingASessionRemovesOnlyItsReferences() {
        UUID userId = UUID.randomUUID();
        CountingSession destroyed = new CountingSession();
        CountingSession remaining = new CountingSession();
        registry.register(userId, destroyed);
        registry.register(userId, remaining);
        destroyed.invalidate();
        registry.sessionDestroyed(new HttpSessionEvent(destroyed));

        registry.revoke(new AccessRevokedEvent(userId));

        assertEquals(1, destroyed.invalidationAttempts,
                "Uma sessão já removida pelo listener não deve ser invalidada novamente");
        assertTrue(remaining.isInvalid(), "Destruir uma sessão não deve remover as outras do registro");
    }

    @Test
    void revokingAnAccountInvalidatesAllItsSessionsAndPreservesOtherAccounts() {
        UUID firstUser = UUID.randomUUID();
        UUID secondUser = UUID.randomUUID();
        MockHttpSession firstSession = new MockHttpSession();
        MockHttpSession secondSession = new MockHttpSession();
        MockHttpSession otherUserSession = new MockHttpSession();
        registry.register(firstUser, firstSession);
        registry.register(firstUser, secondSession);
        registry.register(secondUser, otherUserSession);

        registry.revoke(new AccessRevokedEvent(firstUser));

        assertTrue(firstSession.isInvalid());
        assertTrue(secondSession.isInvalid());
        assertFalse(otherUserSession.isInvalid());
    }

    @Test
    void aRegistrationArrivingAfterInvalidationCannotRestoreTheSession() {
        UUID userId = UUID.randomUUID();
        CountingSession session = new CountingSession();
        registry.register(userId, session);
        registry.revoke(new AccessRevokedEvent(userId));

        registry.register(userId, session);
        registry.revoke(new AccessRevokedEvent(userId));

        assertEquals(1, session.invalidationAttempts,
                "Uma tentativa tardia de registro deve ignorar a sessão invalidada");
    }

    @Test
    void invalidationAllowsAnotherThreadToNotifySessionDestruction() {
        ExecutorService callbacks = Executors.newSingleThreadExecutor();
        try {
            UUID userId = UUID.randomUUID();
            MockHttpSession session = new MockHttpSession() {
                @Override
                public void invalidate() {
                    var callback = callbacks.submit(() ->
                            registry.sessionDestroyed(new HttpSessionEvent(this)));
                    assertDoesNotThrow(() -> callback.get(2, TimeUnit.SECONDS),
                            "O monitor do registro deve estar livre durante callbacks de invalidação");
                    super.invalidate();
                }
            };
            registry.register(userId, session);

            registry.revoke(new AccessRevokedEvent(userId));

            assertTrue(session.isInvalid());
        } finally {
            callbacks.shutdownNow();
        }
    }

    private static final class CountingSession extends MockHttpSession {
        private int invalidationAttempts;

        @Override
        public void invalidate() {
            invalidationAttempts++;
            super.invalidate();
        }
    }
}
