package com.mkservice.mkoperation;

import com.mkservice.mkoperation.domain.*;
import com.mkservice.mkoperation.dto.PasswordRecoveryDtos;
import com.mkservice.mkoperation.repository.UserRepository;
import com.mkservice.mkoperation.security.AccessPrincipal;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.*;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.*;
import tools.jackson.databind.json.JsonMapper;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@ActiveProfiles("test")
@AutoConfigureMockMvc(print=MockMvcPrint.NONE)
@EnabledIfEnvironmentVariable(named="MKOP_TEST_DB_URL",matches="jdbc:postgresql://(?:127\\.0\\.0\\.1|localhost):[0-9]+/mkoperation_test[A-Za-z0-9_]*")
class PasswordRecoveryIntegrationTests {
    @Autowired MockMvc mvc;@Autowired UserRepository users;@Autowired JdbcTemplate jdbc;@Autowired PasswordEncoder encoder;
    final JsonMapper json=JsonMapper.builder().build();static final AtomicInteger CLIENT=new AtomicInteger();
    record Account(User user,String password,MockHttpSession session) { }
    record Recovery(UUID userId,String token) { }
    @Test void unconfiguredEmailDoesNotPretendToSendOrInvalidateTheManualLink()throws Exception{
        var owner=account(Role.MANAGEMENT);var target=account(Role.MARKETING);var link=issue(owner,target);
        mvc.perform(post("/api/users/{id}/password-recovery/email",target.user().getId()).session(owner.session()).with(csrf()))
                .andExpect(status().isServiceUnavailable());
        inspect(link).andExpect(status().isOk());
        mvc.perform(get("/api/runtime")).andExpect(jsonPath("$.passwordRecoveryEmailEnabled").value(false));
    }

    @Test void issuanceKeepsCurrentPasswordSessionsAndStoresOnlyDigest()throws Exception{
        var owner=account(Role.MANAGEMENT);var target=account(Role.MARKETING);var link=issue(owner,target);
        var saved=users.findById(target.user().getId()).orElseThrow();
        assertEquals(target.user().getPasswordHash(),saved.getPasswordHash());assertEquals(target.user().getAccessVersion(),saved.getAccessVersion());
        assertFalse(target.session().isInvalid());
        String digest=jdbc.queryForObject("SELECT token_hash FROM password_recovery_links WHERE user_id=?",String.class,link.userId());
        assertTrue(digest.matches("[a-f0-9]{64}"));assertFalse(digest.contains(link.token()));
        var preview=inspect(link).andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store"))
                .andExpect(header().string("Referrer-Policy","no-referrer")).andReturn().getResponse().getContentAsString();
        assertFalse(preview.contains("email"));assertFalse(preview.contains("password"));assertFalse(preview.contains(link.token()));
        assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM password_recovery_links WHERE user_id=? AND expires_at=issued_at+INTERVAL '1 hour'",Integer.class,link.userId()));
    }
    @Test void resetRevokesEveryOldSessionButDoesNotAuthenticateOrChangePermissions()throws Exception{
        var owner=account(Role.MANAGEMENT);var target=account(Role.MARKETING);var second=login(target.user(),target.password());
        var principal=new AccessPrincipal(target.user(),false);var forged=new MockHttpSession();var context=SecurityContextHolder.createEmptyContext();
        context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(principal,null,principal.getAuthorities()));
        forged.setAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY,context);
        var link=issue(owner,target);String password=UUID.randomUUID().toString().substring(0,8);
        var body=new HashMap<String,Object>(Map.of("token",link.token(),"password",password,"passwordConfirmation",password));
        body.put("role","MANAGEMENT");body.put("canPublish",true);body.put("userId",owner.user().getId());
        var response=reset(body).andExpect(status().isNoContent()).andExpect(header().string("Cache-Control","no-store")).andReturn();
        assertNull(response.getRequest().getSession(false));
        assertTrue(target.session().isInvalid());assertTrue(second.isInvalid());
        mvc.perform(get("/api/me").session(forged)).andExpect(status().isUnauthorized());
        var saved=users.findById(target.user().getId()).orElseThrow();
        assertTrue(encoder.matches(password,saved.getPasswordHash()));assertEquals(Role.MARKETING,saved.getRole());assertFalse(saved.canPublish());
        assertTrue(saved.getAccessVersion()>target.user().getAccessVersion());assertTrue(saved.hasSystemAccess());
        mvc.perform(post("/api/auth/login").with(csrf()).with(r->{r.setRemoteAddr(ip());return r;})
                .param("username",saved.getUsername()).param("password",target.password())).andExpect(status().isUnauthorized());
        assertNotNull(login(saved,password));
        reset(link,UUID.randomUUID().toString()).andExpect(status().isBadRequest());
        String details=jdbc.queryForObject("SELECT details FROM audit_logs WHERE action='USER_PASSWORD_RECOVERED' AND resource_id=?",String.class,saved.getId());
        assertFalse(details.contains(password));assertFalse(details.contains(link.token()));
    }
    @Test void onlyDirectionCanIssueAndAllWritesRequireCsrf()throws Exception{
        var owner=account(Role.MANAGEMENT);var target=account(Role.COORDINATION);
        for(Role role:List.of(Role.MARKETING,Role.COORDINATION)){
            var caller=account(role);mvc.perform(post("/api/users/{id}/password-recovery",target.user().getId()).session(caller.session()).with(csrf()))
                    .andExpect(status().isForbidden());
        }
        mvc.perform(post("/api/users/{id}/password-recovery",target.user().getId()).with(csrf())).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/users/{id}/password-recovery",target.user().getId()).session(owner.session())).andExpect(status().isForbidden());
        mvc.perform(post("/api/password-recovery").contentType(MediaType.APPLICATION_JSON).content("{}" )).andExpect(status().isForbidden());
        mvc.perform(post("/api/password-recovery/inspect").contentType(MediaType.APPLICATION_JSON).content("{}" )).andExpect(status().isForbidden());
        mvc.perform(get("/api/password-recovery/inspect")).andExpect(status().isUnauthorized());
    }
    @Test void pendingAndRevokedAccountsCannotReceiveRecoveryLinks()throws Exception{
        var owner=account(Role.MANAGEMENT);var target=account(Role.MARKETING);
        var user=users.findById(target.user().getId()).orElseThrow();user.requireInitialActivation();users.saveAndFlush(user);
        mvc.perform(post("/api/users/{id}/password-recovery",user.getId()).session(owner.session()).with(csrf())).andExpect(status().isConflict());
        var blocked=account(Role.COORDINATION);var saved=users.findById(blocked.user().getId()).orElseThrow();saved.deactivate();users.saveAndFlush(saved);
        mvc.perform(post("/api/users/{id}/password-recovery",saved.getId()).session(owner.session()).with(csrf())).andExpect(status().isConflict());
    }
    @Test void reissuingInvalidatesOldLinkWithoutChangingPassword()throws Exception{
        var owner=account(Role.MANAGEMENT);var target=account(Role.MARKETING);var old=issue(owner,target);var latest=issue(owner,target);
        inspect(old).andExpect(status().isBadRequest());reset(old,UUID.randomUUID().toString()).andExpect(status().isBadRequest());
        inspect(latest).andExpect(status().isOk());assertEquals(target.user().getPasswordHash(),users.findById(target.user().getId()).orElseThrow().getPasswordHash());
    }
    @Test void expiredMalformedAndUnknownLinksHaveSamePublicError()throws Exception{
        var link=issue(account(Role.MANAGEMENT),account(Role.MARKETING));
        jdbc.update("UPDATE password_recovery_links SET issued_at=CURRENT_TIMESTAMP-INTERVAL '2 hours',expires_at=CURRENT_TIMESTAMP-INTERVAL '1 hour' WHERE user_id=?",link.userId());
        String expected=null;
        for(String token:List.of(link.token(),"bad","x".repeat(43))){
            var response=inspect(new Recovery(link.userId(),token)).andExpect(status().isBadRequest()).andReturn().getResponse().getContentAsString();
            String detail=json.readTree(response).path("detail").asString();if(expected==null)expected=detail;else assertEquals(expected,detail);
            reset(new Recovery(link.userId(),token),UUID.randomUUID().toString()).andExpect(status().isBadRequest());
        }
    }
    @Test void weakMismatchedSameAndOversizedPasswordsDoNotConsumeLink()throws Exception{
        var target=account(Role.MARKETING);var link=issue(account(Role.MANAGEMENT),target);
        for(String password:List.of(UUID.randomUUID().toString().substring(0,7),target.password(),"á".repeat(37))){reset(link,password).andExpect(status().isBadRequest());}
        reset(Map.of("token",link.token(),"password",UUID.randomUUID().toString(),"passwordConfirmation","different" )).andExpect(status().isBadRequest());
        inspect(link).andExpect(status().isOk());assertFalse(target.session().isInvalid());
        reset(link,UUID.randomUUID().toString().substring(0,8)).andExpect(status().isNoContent());
    }
    @Test void recipientRevocationAndRestorationDoNotRevalidateOldLink()throws Exception{
        var target=account(Role.MARKETING);var link=issue(account(Role.MANAGEMENT),target);
        var user=users.findById(target.user().getId()).orElseThrow();user.deactivate();user=users.saveAndFlush(user);
        inspect(link).andExpect(status().isBadRequest());user.activate();users.saveAndFlush(user);
        reset(link,UUID.randomUUID().toString()).andExpect(status().isBadRequest());
    }
    @Test void issuerRevocationAndRestorationDoNotRevalidateOldLink()throws Exception{
        var owner=account(Role.MANAGEMENT);var target=account(Role.MARKETING);var link=issue(owner,target);
        var user=users.findById(owner.user().getId()).orElseThrow();user.deactivate();user=users.saveAndFlush(user);
        inspect(link).andExpect(status().isBadRequest());user.activate();users.saveAndFlush(user);
        reset(link,UUID.randomUUID().toString()).andExpect(status().isBadRequest());
    }
    @Test void anotherPasswordChangeInvalidatesAnOutstandingLink()throws Exception{
        var target=account(Role.COORDINATION);var link=issue(account(Role.MANAGEMENT),target);
        var user=users.findById(target.user().getId()).orElseThrow();user.changePasswordHash(encoder.encode(UUID.randomUUID().toString()));users.saveAndFlush(user);
        inspect(link).andExpect(status().isBadRequest());
    }
    @Test void concurrentConsumptionHasExactlyOneWinner()throws Exception{
        var link=issue(account(Role.MANAGEMENT),account(Role.COORDINATION));String password=UUID.randomUUID().toString();
        var first=CompletableFuture.supplyAsync(()->resetStatus(link,password));var second=CompletableFuture.supplyAsync(()->resetStatus(link,password));
        var results=new ArrayList<>(List.of(first.join(),second.join()));Collections.sort(results);assertEquals(List.of(204,400),results);
        assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM audit_logs WHERE action='USER_PASSWORD_RECOVERED' AND resource_id=?",Integer.class,link.userId()));
    }
    @Test void publicRecoveryRateLimitAndSecretRedaction()throws Exception{
        String ip=ip();for(int n=0;n<100;n++)mvc.perform(post("/api/password-recovery/inspect").with(csrf()).with(r->{r.setRemoteAddr(ip);return r;})
                .contentType(MediaType.APPLICATION_JSON).content("{\"token\":\"bad\"}")).andExpect(status().isBadRequest());
        mvc.perform(post("/api/password-recovery").with(csrf()).with(r->{r.setRemoteAddr(ip);return r;}).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isTooManyRequests()).andExpect(header().string("Retry-After","300"));
        String secret=UUID.randomUUID().toString();assertFalse(new PasswordRecoveryDtos.ResetRequest(secret,secret,secret).toString().contains(secret));
        assertFalse(new PasswordRecoveryDtos.InspectRequest(secret).toString().contains(secret));
        assertFalse(new PasswordRecoveryDtos.Issued(UUID.randomUUID(),secret,java.time.Instant.now()).toString().contains(secret));
    }

    private Account account(Role role)throws Exception{
        String suffix="recovery"+UUID.randomUUID().toString().replace("-","");String password=UUID.randomUUID().toString();
        var user=users.saveAndFlush(new User("Pessoa teste",suffix,suffix+"@example.invalid",role,encoder.encode(password)));
        return new Account(user,password,login(user,password));
    }

    @Test void authenticatedPasswordChangeRequiresCurrentPasswordAndRevokesSessions()throws Exception{
        var target=account(Role.COORDINATION);String password=UUID.randomUUID().toString().substring(0,8);
        String tooShort=UUID.randomUUID().toString().substring(0,7);
        mvc.perform(post("/api/me/password").session(target.session()).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("currentPassword",target.password(),"password",tooShort,"passwordConfirmation",tooShort))))
                .andExpect(status().isBadRequest());assertFalse(target.session().isInvalid());
        mvc.perform(post("/api/me/password").session(target.session()).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("currentPassword","wrong","password",password,"passwordConfirmation",password))))
                .andExpect(status().isBadRequest());assertFalse(target.session().isInvalid());
        mvc.perform(post("/api/me/password").session(target.session()).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("currentPassword",target.password(),"password",password,"passwordConfirmation",password,"role","MANAGEMENT"))))
                .andExpect(status().isNoContent());assertTrue(target.session().isInvalid());
        var saved=users.findById(target.user().getId()).orElseThrow();assertEquals(Role.COORDINATION,saved.getRole());assertTrue(encoder.matches(password,saved.getPasswordHash()));
        assertNotNull(login(saved,password));
    }
    @Test void ownPasswordAndEmergencyIssuanceRequireAuthenticationAndCsrf()throws Exception{
        mvc.perform(post("/api/me/password").with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isUnauthorized());
        var owner=account(Role.MANAGEMENT);
        mvc.perform(post("/api/me/password").session(owner.session()).contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isForbidden());
        mvc.perform(post("/api/me/recovery-key").session(owner.session()).contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isForbidden());
        for(Role role:List.of(Role.MARKETING,Role.COORDINATION)){
            var person=account(role);mvc.perform(post("/api/me/recovery-key").session(person.session()).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("currentPassword",person.password())))).andExpect(status().isForbidden());
        }
    }
    @Test void personalEmergencyKeyRecoversDirectionWithoutAnotherSignedInManager()throws Exception{
        var owner=account(Role.MANAGEMENT);var key=emergency(owner);assertFalse(owner.session().isInvalid());
        String digest=jdbc.queryForObject("SELECT token_hash FROM management_recovery_keys WHERE user_id=?",String.class,key.userId());assertTrue(digest.matches("[a-f0-9]{64}"));assertFalse(digest.contains(key.token()));
        assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM management_recovery_keys WHERE user_id=? AND expires_at=issued_at+INTERVAL '365 days'",Integer.class,key.userId()));
        String password=UUID.randomUUID().toString();reset(key,password).andExpect(status().isNoContent());
        assertTrue(owner.session().isInvalid());assertEquals(Role.MANAGEMENT,users.findById(key.userId()).orElseThrow().getRole());
        reset(key,UUID.randomUUID().toString()).andExpect(status().isBadRequest());assertNotNull(login(users.findById(key.userId()).orElseThrow(),password));
    }
    @Test void emergencyReissueAndPasswordChangeInvalidatePriorKeysAndLinks()throws Exception{
        var owner=account(Role.MANAGEMENT);var first=emergency(owner);var second=emergency(owner);inspect(first).andExpect(status().isBadRequest());inspect(second).andExpect(status().isOk());
        var normal=issue(owner,owner);String password=UUID.randomUUID().toString();
        mvc.perform(post("/api/me/password").session(owner.session()).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("currentPassword",owner.password(),"password",password,"passwordConfirmation",password)))).andExpect(status().isNoContent());
        inspect(second).andExpect(status().isBadRequest());inspect(normal).andExpect(status().isBadRequest());
    }
    @Test void emergencyKeyNeverRestoresRevokedAccess()throws Exception{
        var owner=account(Role.MANAGEMENT);var key=emergency(owner);var user=users.findById(owner.user().getId()).orElseThrow();user.deactivate();user=users.saveAndFlush(user);
        inspect(key).andExpect(status().isBadRequest());user.activate();users.saveAndFlush(user);inspect(key).andExpect(status().isBadRequest());
    }
    @Test void currentPasswordFailuresAreRateLimitedWithoutChangingAccount()throws Exception{
        var owner=account(Role.MANAGEMENT);
        for(int i=0;i<10;i++)mvc.perform(post("/api/me/recovery-key").session(owner.session()).with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{\"currentPassword\":\"wrong\"}")).andExpect(status().isBadRequest());
        mvc.perform(post("/api/me/recovery-key").session(owner.session()).with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{\"currentPassword\":\"wrong\"}")).andExpect(status().isTooManyRequests());
        assertFalse(owner.session().isInvalid());assertEquals(owner.user().getPasswordHash(),users.findById(owner.user().getId()).orElseThrow().getPasswordHash());
    }
    @Test void authenticatedSseCompletionAfterPasswordChangeDoesNotReauthorizeADeadSession()throws Exception{
        var owner=account(Role.MANAGEMENT);
        var stream=mvc.perform(get("/api/session/events").session(owner.session())).andExpect(request().asyncStarted()).andReturn();
        String password=UUID.randomUUID().toString();
        mvc.perform(post("/api/me/password").session(owner.session()).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("currentPassword",owner.password(),"password",password,"passwordConfirmation",password)))).andExpect(status().isNoContent());
        mvc.perform(asyncDispatch(stream)).andExpect(status().isOk());
        mvc.perform(get("/api/session/events")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/me").with(r->{r.setDispatcherType(jakarta.servlet.DispatcherType.ASYNC);r.setAttribute(com.mkservice.mkoperation.security.SessionAsyncContinuation.AUTHENTICATED_USER,owner.user().getId());return r;})).andExpect(status().isUnauthorized());
    }
    private Recovery emergency(Account owner)throws Exception{
        var response=mvc.perform(post("/api/me/recovery-key").session(owner.session()).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("currentPassword",owner.password()))))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store")).andReturn();
        var data=json.readTree(response.getResponse().getContentAsString());String path=data.path("recoveryPath").asString();return new Recovery(owner.user().getId(),path.substring(path.indexOf('=')+1));
    }
    @Test void operationalHealthIsRestrictedAndNeverExposesDatabaseOrVaultConfiguration()throws Exception{
        var owner=account(Role.MANAGEMENT);
        String response=mvc.perform(get("/api/operations/health").session(owner.session())).andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store")).andReturn().getResponse().getContentAsString();
        assertTrue(response.contains("usedBytes"));assertFalse(response.contains("jdbc:"));assertFalse(response.contains("token"));assertFalse(response.contains("secrets.xml"));
        for(Role role:List.of(Role.COORDINATION,Role.MARKETING)){var person=account(role);mvc.perform(get("/api/operations/health").session(person.session())).andExpect(status().isForbidden());}
        mvc.perform(get("/api/operations/health")).andExpect(status().isUnauthorized());
    }
    private MockHttpSession login(User user,String password)throws Exception{
        var response=mvc.perform(post("/api/auth/login").with(csrf()).with(r->{r.setRemoteAddr(ip());return r;}).param("username",user.getUsername()).param("password",password))
                .andExpect(status().isNoContent()).andReturn();return (MockHttpSession)response.getRequest().getSession(false);
    }
    private Recovery issue(Account issuer,Account target)throws Exception{
        var response=mvc.perform(post("/api/users/{id}/password-recovery",target.user().getId()).session(issuer.session()).with(csrf()))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store")).andReturn();
        var data=json.readTree(response.getResponse().getContentAsString());String path=data.path("recoveryPath").asString();
        assertTrue(path.startsWith("/#/recover-password?token="));String token=path.substring(path.indexOf('=')+1);assertTrue(token.matches("[A-Za-z0-9_-]{43}"));
        return new Recovery(UUID.fromString(data.path("userId").asString()),token);
    }
    private ResultActions inspect(Recovery link)throws Exception{return mvc.perform(post("/api/password-recovery/inspect").with(csrf()).with(r->{r.setRemoteAddr(ip());return r;})
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("token",link.token()))));}
    private ResultActions reset(Recovery link,String password)throws Exception{return reset(Map.of("token",link.token(),"password",password,"passwordConfirmation",password));}
    private ResultActions reset(Map<String,?> body)throws Exception{return mvc.perform(post("/api/password-recovery").with(csrf()).with(r->{r.setRemoteAddr(ip());return r;})
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)));}
    private int resetStatus(Recovery link,String password){try{return reset(link,password).andReturn().getResponse().getStatus();}catch(Exception ex){throw new IllegalStateException("Recovery test failed",ex);}}
    private static String ip(){int n=CLIENT.incrementAndGet();return "198.19."+(n/250)+"."+(n%250+1);}
}
