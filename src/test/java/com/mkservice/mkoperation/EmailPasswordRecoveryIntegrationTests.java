package com.mkservice.mkoperation;

import com.mkservice.mkoperation.domain.*;
import com.mkservice.mkoperation.repository.*;
import com.mkservice.mkoperation.security.*;
import com.mkservice.mkoperation.service.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Pattern;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.*;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.*;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.*;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties={"MKOP_MAIL_ENABLED=true","MKOP_SMTP_HOST=smtp.example.invalid","MKOP_SMTP_USERNAME=fixture@example.invalid","MKOP_SMTP_PASSWORD=only-a-test-fixture","MKOP_MAIL_FROM=fixture@example.invalid","MKOP_PUBLIC_ORIGIN=https://central.example.invalid","mkoperation.security.mfa-key=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=","mkoperation.recovery-mail.worker-enabled=false","mkoperation.simulation.enabled=false","mkoperation.scheduler.enabled=false"})
@ActiveProfiles("test") @AutoConfigureMockMvc(print=MockMvcPrint.NONE)
@EnabledIfEnvironmentVariable(named="MKOP_TEST_DB_URL",matches="jdbc:postgresql://(?:127\\.0\\.0\\.1|localhost):[0-9]+/mkoperation_test[A-Za-z0-9_]*")
class EmailPasswordRecoveryIntegrationTests {
    static final Path temporary=createDirectory();
    static Path createDirectory(){try{return Files.createTempDirectory("unifef-email-recovery-test-");}catch(Exception failure){throw new ExceptionInInitializerError(failure);}}
    @DynamicPropertySource static void properties(DynamicPropertyRegistry registry){registry.add("mkoperation.recovery-mail.directory",temporary::toString);}
    @Autowired MockMvc mvc;@Autowired UserRepository users;@Autowired JdbcTemplate jdbc;@Autowired PasswordEncoder encoder;
    @Autowired RecoveryMailOutbox queue;@Autowired RecoveryMailSettings settings;@Autowired CurrentActor actor;
    @MockitoBean RecoveryMailTransport transport;
    @org.springframework.test.context.bean.override.mockito.MockitoSpyBean AccountSecurityService security;
    final JsonMapper json=JsonMapper.builder().build();static final AtomicInteger IP=new AtomicInteger();
    record Person(User user,String password){}
    @BeforeEach @AfterEach void clean()throws Exception{try(var files=Files.list(temporary)){for(Path path:files.toList())Files.delete(path);}ReflectionTestUtils.setField(queue,"clock",Clock.systemUTC());}
    @AfterAll static void finish()throws Exception{Files.delete(temporary);}
    Person person(Role role){String suffix=UUID.randomUUID().toString().replace("-","");String password=UUID.randomUUID().toString();return new Person(users.saveAndFlush(new User("Pessoa "+suffix,"email_"+suffix,suffix+"@example.invalid",role,encoder.encode(password))),password);}
    String ip(){int i=IP.incrementAndGet();return "198.18."+(i/250)+"."+(i%250+1);}
    String endpoint(Person target){return "/api/users/"+target.user().getId()+"/password-recovery/email";}
    MvcResult request(Person issuer,Person target)throws Exception{return mvc.perform(post(endpoint(target)).with(user(new AccessPrincipal(issuer.user(),false))).with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{\"email\":\"attacker@example.invalid\"}")).andExpect(status().isAccepted()).andExpect(header().string("Cache-Control","no-store")).andReturn();}
    MvcResult request(Person target)throws Exception{return request(person(Role.MANAGEMENT),target);}
    String lastText()throws Exception{var body=ArgumentCaptor.forClass(String.class);verify(transport,atLeastOnce()).send(anyString(),anyString(),body.capture());return body.getValue();}
    String token(String text){var match=Pattern.compile("/#/recover-password\\?token=([A-Za-z0-9_-]{43})").matcher(text);assertTrue(match.find(),"Expected a recovery URL in the mock transport");return match.group(1);}
    void reset(String token,String password,int status)throws Exception{mvc.perform(post("/api/password-recovery").with(csrf()).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("token",token,"password",password,"passwordConfirmation",password)))).andExpect(status().is(status));}
    void advance(){ReflectionTestUtils.setField(queue,"clock",Clock.fixed(Instant.now().plusSeconds(301),ZoneOffset.UTC));}
    long count()throws Exception{try(var files=Files.list(temporary)){return files.count();}}
    @Test void directionQueuesDeliveryToRegisteredEmailWithoutReturningTokenOrSendingSynchronously()throws Exception{
        var issuer=person(Role.MANAGEMENT);var target=person(Role.MARKETING);
        assertEquals("",request(issuer,target).getResponse().getContentAsString());verifyNoInteractions(transport);assertEquals(1,count());
        assertEquals(issuer.user().getId(),jdbc.queryForObject("SELECT issued_by FROM password_recovery_links WHERE user_id=?",UUID.class,target.user().getId()));
        assertEquals(issuer.user().getId(),jdbc.queryForObject("SELECT actor_id FROM audit_logs WHERE resource_id=? AND action='PASSWORD_RECOVERY_LINK_ISSUED'",UUID.class,target.user().getId()));
        queue.drain();verify(transport).send(eq(target.user().getEmail()),anyString(),anyString());verify(transport,never()).send(eq("attacker@example.invalid"),anyString(),anyString());assertEquals(0,count());
        assertTrue(lastText().contains("https://central.example.invalid/#/recover-password?token="));
    }
    @Test void onlyActiveDirectionCanQueueAndCsrfIsRequired()throws Exception{
        var issuer=person(Role.MANAGEMENT);var target=person(Role.COORDINATION);
        mvc.perform(post(endpoint(target)).with(csrf())).andExpect(status().isUnauthorized());
        mvc.perform(post(endpoint(target)).with(user(new AccessPrincipal(issuer.user(),false)))).andExpect(status().isForbidden());
        for(Role role:List.of(Role.MARKETING,Role.COORDINATION)){
            var other=person(role);mvc.perform(post(endpoint(target)).with(user(new AccessPrincipal(other.user(),false))).with(csrf())).andExpect(status().isForbidden());
        }
        issuer.user().deactivate();users.saveAndFlush(issuer.user());
        mvc.perform(post(endpoint(target)).with(user(new AccessPrincipal(issuer.user(),false))).with(csrf())).andExpect(status().isUnauthorized());
        assertEquals(0,count());verifyNoInteractions(transport);
        mvc.perform(get("/api/runtime")).andExpect(jsonPath("$.passwordRecoveryEmailEnabled").value(true));
    }
    @Test void retiredPublicRouteDoesNotIssueLinksEvenForAnAuthenticatedPerson()throws Exception{
        var person=person(Role.MARKETING);
        mvc.perform(post("/api/password-recovery/request").with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/password-recovery/request").with(user(new AccessPrincipal(person.user(),false))).with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isNotFound());
        assertEquals(0,count());assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM password_recovery_links WHERE user_id=?",Integer.class,person.user().getId()));
    }
    @Test void revokedAndPendingAccountsAreNeverEmailedOrReactivated()throws Exception{
        var issuer=person(Role.MANAGEMENT);var blocked=person(Role.COORDINATION);var pending=person(Role.MARKETING);var user=blocked.user();user.deactivate();users.saveAndFlush(user);user=pending.user();user.requireInitialActivation();users.saveAndFlush(user);
        for(var target:List.of(blocked,pending))mvc.perform(post(endpoint(target)).with(user(new AccessPrincipal(issuer.user(),false))).with(csrf())).andExpect(status().isConflict());
        queue.drain();verifyNoInteractions(transport);assertEquals(0,count());
        assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM password_recovery_links WHERE user_id IN (?,?)",Integer.class,blocked.user().getId(),pending.user().getId()));
    }
    @Test void deliveryOnlyContainsAOneUseHttpsLinkAndResetPreservesRoleAndLogsNoSecrets()throws Exception{
        var person=person(Role.MARKETING);request(person);queue.drain();String token=token(lastText());String hash=jdbc.queryForObject("SELECT token_hash FROM password_recovery_links WHERE user_id=?",String.class,person.user().getId());assertTrue(hash.matches("[a-f0-9]{64}"));assertFalse(hash.contains(token));
        String password=UUID.randomUUID().toString();reset(token,password,204);reset(token,UUID.randomUUID().toString(),400);
        var saved=users.findById(person.user().getId()).orElseThrow();assertTrue(encoder.matches(password,saved.getPasswordHash()));assertEquals(Role.MARKETING,saved.getRole());assertFalse(saved.canPublish());
        queue.drain();assertTrue(lastText().contains("Sua senha foi alterada"));assertFalse(lastText().contains(password));assertFalse(lastText().contains(token));
        var details=jdbc.queryForList("SELECT details FROM audit_logs WHERE resource_id=?",String.class,saved.getId());for(String value:details){assertFalse(value.contains(token));assertFalse(value.contains(password));assertFalse(value.contains(saved.getEmail()));}
    }
    @Test void smtpFailureKeepsEncryptedDeliveryAndRetriesTheSameLinkAfterRestart()throws Exception{
        var person=person(Role.MARKETING);doThrow(new IllegalStateException("fixture failure")).when(transport).send(anyString(),anyString(),anyString());request(person);queue.drain();String original=token(lastText());assertEquals(1,count());
        try(var files=Files.list(temporary)){String bytes=new String(Files.readAllBytes(files.findFirst().orElseThrow()),StandardCharsets.ISO_8859_1);assertFalse(bytes.contains(original));assertFalse(bytes.contains(person.user().getEmail()));assertFalse(bytes.contains(person.user().getUsername()));}
        org.mockito.Mockito.reset(transport);var restarted=new RecoveryMailOutbox(settings,transport,queueRecovery(),users,queueAudit(),actor,temporary.toString(),false);
        try{ReflectionTestUtils.setField(restarted,"clock",Clock.fixed(Instant.now().plusSeconds(301),ZoneOffset.UTC));restarted.drain();assertEquals(original,token(lastText()));assertEquals(0,count());}finally{restarted.close();}
    }
    @Autowired PasswordRecoveryService recovery;@Autowired AuditLogRepository audit;
    PasswordRecoveryService queueRecovery(){return recovery;}AuditLogRepository queueAudit(){return audit;}
    @Test void supersededExpiredAndRevokedDeliveryIsDroppedBeforeRetry()throws Exception{
        var person=person(Role.MARKETING);doThrow(new IllegalStateException("fixture failure")).when(transport).send(anyString(),anyString(),anyString());request(person);queue.drain();assertEquals(1,count());
        var user=users.findById(person.user().getId()).orElseThrow();user.deactivate();users.saveAndFlush(user);clearInvocations(transport);advance();queue.drain();verifyNoInteractions(transport);assertEquals(0,count());
    }
    @Test void changingEmailInvalidatesOutstandingLink()throws Exception{
        var person=person(Role.COORDINATION);request(person);queue.drain();String token=token(lastText());var user=users.findById(person.user().getId()).orElseThrow();long version=user.getAccessVersion();user.updateProfile(user.getName(),"changed_"+UUID.randomUUID()+"@example.invalid");users.saveAndFlush(user);assertTrue(user.getAccessVersion()>version);reset(token,UUID.randomUUID().toString(),400);
    }
    @Test void aNewDirectionLinkSupersedesQueuedDeliveries()throws Exception{
        var issuer=person(Role.MANAGEMENT);var person=person(Role.MARKETING);request(issuer,person);request(issuer,person);request(issuer,person);queue.drain();verify(transport,times(1)).send(anyString(),anyString(),anyString());assertEquals(0,count());
    }
    @Test void revokedIssuerInvalidatesQueuedAndAlreadyDeliveredLinks()throws Exception{
        var issuer=person(Role.MANAGEMENT);var first=person(Role.MARKETING);var second=person(Role.COORDINATION);
        request(issuer,first);queue.drain();String token=token(lastText());request(issuer,second);
        issuer.user().deactivate();users.saveAndFlush(issuer.user());clearInvocations(transport);
        queue.drain();verifyNoInteractions(transport);assertEquals(0,count());reset(token,UUID.randomUUID().toString(),400);
    }
    @Test void oldSelfIssuedLinksCannotBeConsumed()throws Exception{
        var person=person(Role.MARKETING);request(person);queue.drain();String token=token(lastText());
        jdbc.update("UPDATE password_recovery_links SET issued_by=user_id,issuer_access_version=user_access_version WHERE user_id=?",person.user().getId());
        reset(token,UUID.randomUUID().toString(),400);
    }
    @Test void legacyQueuedSelfServiceJobsAreDiscarded()throws Exception{
        UUID id=UUID.randomUUID();long now=Instant.now().toEpochMilli();
        for(String kind:List.of("REQUEST","DELIVERY")){
            byte[] plain=json.writeValueAsBytes(Map.of("id",id,"kind",kind,"identifier","ignored","created",now,"expires",now+600000,"attempts",0,"next",now));
            byte[] encrypted=(byte[])ReflectionTestUtils.invokeMethod(queue,"crypt",id,plain,true);
            Files.write(temporary.resolve(id+".mail"),encrypted);
            queue.drain();assertEquals(0,count());
        }
        verifyNoInteractions(transport);
    }
    @Autowired org.springframework.transaction.PlatformTransactionManager transactions;
    @Test void workerWaitsForDirectionIssuanceCommitAndRollbackDiscardsTheJob()throws Exception{
        var issuer=person(Role.MANAGEMENT);var target=person(Role.MARKETING);
        var entered=new java.util.concurrent.CountDownLatch(1);var release=new java.util.concurrent.CountDownLatch(1);
        var executor=java.util.concurrent.Executors.newSingleThreadExecutor();
        var issuing=executor.submit(()->{
            var principal=new AccessPrincipal(issuer.user(),false);var context=org.springframework.security.core.context.SecurityContextHolder.createEmptyContext();
            context.setAuthentication(org.springframework.security.authentication.UsernamePasswordAuthenticationToken.authenticated(principal,null,principal.getAuthorities()));
            org.springframework.security.core.context.SecurityContextHolder.setContext(context);
            try{new org.springframework.transaction.support.TransactionTemplate(transactions).executeWithoutResult(tx->{
                queue.sendByManagement(target.user().getId());entered.countDown();
                try{assertTrue(release.await(5,java.util.concurrent.TimeUnit.SECONDS));}catch(InterruptedException failure){throw new IllegalStateException(failure);}
                tx.setRollbackOnly();
            });}finally{org.springframework.security.core.context.SecurityContextHolder.clearContext();}
        });
        try{assertTrue(entered.await(5,java.util.concurrent.TimeUnit.SECONDS));assertEquals(1,count());queue.drain();verifyNoInteractions(transport);assertEquals(1,count());}
        finally{release.countDown();try{issuing.get(6,java.util.concurrent.TimeUnit.SECONDS);}finally{executor.shutdownNow();}}
        assertEquals(0,count());assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM password_recovery_links WHERE user_id=?",Integer.class,target.user().getId()));
    }
    @Test void corruptEncryptedFilesAreDiscardedWithoutContactingSmtp()throws Exception{
        Files.writeString(temporary.resolve(UUID.randomUUID()+".mail"),"broken");queue.drain();assertEquals(0,count());verifyNoInteractions(transport);
    }
    @Test void slowSmtpDoesNotBlockSchedulerOrCentral()throws Exception{
        var person=person(Role.MARKETING);request(person);
        var started=new java.util.concurrent.CountDownLatch(1);var release=new java.util.concurrent.CountDownLatch(1);
        doAnswer(call->{started.countDown();release.await(5,java.util.concurrent.TimeUnit.SECONDS);return null;}).when(transport).send(anyString(),anyString(),anyString());
        var asynchronous=new RecoveryMailOutbox(settings,transport,recovery,users,audit,actor,temporary.toString(),true);
        try{asynchronous.scheduled();assertTrue(started.await(5,java.util.concurrent.TimeUnit.SECONDS));request(person(Role.COORDINATION));mvc.perform(get("/api/runtime")).andExpect(status().isOk());}
        finally{release.countDown();((java.util.concurrent.ExecutorService)ReflectionTestUtils.getField(asynchronous,"executor")).submit(()->{}).get(6,java.util.concurrent.TimeUnit.SECONDS);asynchronous.close();}
    }
    @Test void secondFactorChallengeFollowsCorrectPasswordAndDoesNotAuthenticateOrDisableMfa()throws Exception{
        var person=person(Role.MARKETING);var session=(MockHttpSession)mvc.perform(post("/api/auth/login").with(csrf()).param("username",person.user().getUsername()).param("password",person.password())).andExpect(status().isNoContent()).andReturn().getRequest().getSession(false);
        var enrollment=json.readTree(mvc.perform(post("/api/me/security/enrollment").session(session).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("currentPassword",person.password())))).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        String otp=Totp.code(PublicationWorkflowIntegrationTests.decodeBase32(enrollment.path("secret").asText()),Instant.now().getEpochSecond()/30,6);
        var codes=json.readTree(mvc.perform(post("/api/me/security/activate").session(session).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("code",otp)))).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        var result=mvc.perform(post("/api/auth/login").with(csrf()).with(r->{r.setRemoteAddr(ip());return r;}).param("username",person.user().getUsername()).param("password",person.password())).andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("MFA_REQUIRED")).andReturn();assertNull(result.getRequest().getSession(false));
        mvc.perform(get("/api/me")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/auth/login").with(csrf()).with(r->{r.setRemoteAddr(ip());return r;}).param("username",person.user().getUsername()).param("password","wrong")).andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").doesNotExist());
        request(person);queue.drain();String password=UUID.randomUUID().toString().substring(0,8);reset(token(lastText()),password,204);
        assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM user_second_factors WHERE user_id=?",Integer.class,person.user().getId()));
        mvc.perform(post("/api/auth/login").with(csrf()).with(r->{r.setRemoteAddr(ip());return r;}).param("username",person.user().getUsername()).param("password",password)).andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("MFA_REQUIRED"));
        mvc.perform(post("/api/auth/login").with(csrf()).with(r->{r.setRemoteAddr(ip());return r;}).param("username",person.user().getUsername()).param("password",password).param("otp",codes.path("codes").get(0).asText())).andExpect(status().isNoContent());
    }
    @Test void parallelRequestCannotUsePasswordAuthenticationBeforeFactorValidation()throws Exception{
        var person=person(Role.MARKETING);jdbc.update("INSERT INTO user_second_factors(user_id,secret_ciphertext,last_counter,recovery_hashes) VALUES(?,?,?,?)",person.user().getId(),new byte[64],-1L,"");
        var entered=new java.util.concurrent.CountDownLatch(1);var release=new java.util.concurrent.CountDownLatch(1);var session=new MockHttpSession();
        doAnswer(call->{entered.countDown();assertTrue(release.await(5,java.util.concurrent.TimeUnit.SECONDS));return call.callRealMethod();}).when(security).enabled(person.user().getId());
        var executor=java.util.concurrent.Executors.newSingleThreadExecutor();
        var login=executor.submit(()->mvc.perform(post("/api/auth/login").session(session).with(csrf()).with(r->{r.setRemoteAddr(ip());return r;}).param("username",person.user().getUsername()).param("password",person.password())).andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("MFA_REQUIRED")));
        try{assertTrue(entered.await(5,java.util.concurrent.TimeUnit.SECONDS));mvc.perform(get("/api/me").session(session)).andExpect(status().isUnauthorized());assertNull(session.getAttribute(org.springframework.security.web.context.HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY));}
        finally{release.countDown();try{login.get(6,java.util.concurrent.TimeUnit.SECONDS);}finally{executor.shutdownNow();}}
    }
}


