package com.mkservice.mkoperation.service;
import com.mkservice.mkoperation.domain.*;
import com.mkservice.mkoperation.repository.*;
import com.mkservice.mkoperation.security.*;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.crypto.password.PasswordEncoder;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
class AccountSecurityServiceTest {
    @Test void reauthenticationExpiresAndCannotSurviveAccessRevision(){
        var actor=mock(CurrentActor.class);var user=new User("Pessoa","pessoa","p@example.invalid",Role.MARKETING,"placeholder-test-hash");when(actor.requireUser()).thenReturn(user);
        var service=new AccountSecurityService(actor,mock(JdbcTemplate.class),mock(PasswordEncoder.class),mock(UserRepository.class),mock(AuditLogRepository.class),mock(ApplicationEventPublisher.class),new LoginAttemptLimiter(),"");
        var session=new MockHttpSession();assertFalse(service.recent(null));assertFalse(service.recent(session));session.setAttribute("reauth.version",user.getAccessVersion());session.setAttribute("reauth.time",Instant.now());assertTrue(service.recent(session));session.setAttribute("reauth.time",Instant.now().minusSeconds(301));assertFalse(service.recent(session));session.setAttribute("reauth.time",Instant.now());user.invalidateSessions();assertFalse(service.recent(session));
    }
}
