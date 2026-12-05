package com.mkservice.mkoperation;

import com.mkservice.mkoperation.domain.Role;
import com.mkservice.mkoperation.domain.User;
import com.mkservice.mkoperation.repository.CourseRepository;
import com.mkservice.mkoperation.repository.UserRepository;
import com.mkservice.mkoperation.security.AccessPrincipal;
import com.mkservice.mkoperation.dto.UserInvitationDtos;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@ActiveProfiles("test")
@AutoConfigureMockMvc(print=MockMvcPrint.NONE)
@EnabledIfEnvironmentVariable(named="MKOP_TEST_DB_URL",matches="jdbc:postgresql://(?:127\\.0\\.0\\.1|localhost):[0-9]+/mkoperation_test[A-Za-z0-9_]*")
class UserInvitationIntegrationTests {
    @Autowired MockMvc mvc;
    @Autowired UserRepository users;
    @Autowired CourseRepository courses;
    @Autowired PasswordEncoder encoder;
    @Autowired JdbcTemplate jdbc;
    final JsonMapper json=JsonMapper.builder().build();
    static final AtomicInteger CLIENT=new AtomicInteger();
    record Account(User user,String password,MockHttpSession session) { }
    record Invitation(UUID userId,String token) { }

    @Test void invitationIsPendingAndOnlyItsHashIsStored() throws Exception {
        var invite=invite(account(Role.MANAGEMENT),Role.MARKETING,Set.of(),false);
        var user=users.findById(invite.userId()).orElseThrow();
        assertTrue(user.isActivationPending());assertFalse(user.hasSystemAccess());
        String stored=jdbc.queryForObject("SELECT token_hash FROM user_invitations WHERE user_id=?",String.class,user.getId());
        assertTrue(stored!=null&&stored.matches("[a-f0-9]{64}")&&!stored.contains(invite.token()));
        String preview=mvc.perform(post("/api/account-activation/inspect").with(csrf()).with(r->{r.setRemoteAddr(ip());return r;})
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("token",invite.token()))))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertFalse(preview.contains(invite.token()));assertFalse(preview.contains("email"));
        assertFalse(preview.contains("password"));
    }

    @Test void activationSetsOwnPasswordWithoutAutomaticallyAuthenticatingOrChoosingRole() throws Exception {
        var invite=invite(account(Role.MANAGEMENT),Role.MARKETING,Set.of(),false);
        String password=UUID.randomUUID().toString().substring(0,8);
        var body=new HashMap<String,Object>(Map.of("token",invite.token(),"password",password,"passwordConfirmation",password));
        body.put("role","MANAGEMENT");body.put("canPublish",true);body.put("courseIds",List.of(UUID.randomUUID()));
        var result=activation(body).andExpect(status().isNoContent()).andReturn();
        var session=(MockHttpSession)result.getRequest().getSession(false);
        if(session!=null)mvc.perform(get("/api/me").session(session)).andExpect(status().isUnauthorized());
        User user=users.findById(invite.userId()).orElseThrow();
        assertFalse(user.isActivationPending());assertTrue(encoder.matches(password,user.getPasswordHash()));
        assertEquals(Role.MARKETING,user.getRole());assertFalse(user.canPublish());
        assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM user_second_factors WHERE user_id=?",Integer.class,user.getId()));
        mvc.perform(post("/api/auth/login").with(csrf()).with(r->{r.setRemoteAddr(ip());return r;})
                .param("username",user.getUsername()).param("password",password)).andExpect(status().isNoContent());
        String audit=jdbc.queryForObject("SELECT string_agg(details,' ') FROM audit_logs WHERE resource_id=?",String.class,user.getId());
        assertFalse(audit.contains(password));assertFalse(audit.contains(invite.token()));
    }

    @Test void pendingAccountCannotLoginEvenWithAMatchingHashOrForgedSession() throws Exception {
        var invite=invite(account(Role.MANAGEMENT),Role.MARKETING,Set.of(),false);
        var user=users.findById(invite.userId()).orElseThrow();String password=UUID.randomUUID().toString();
        user.changePasswordHash(encoder.encode(password));users.saveAndFlush(user);
        mvc.perform(post("/api/auth/login").with(csrf()).with(r->{r.setRemoteAddr(ip());return r;})
                .param("username",user.getUsername()).param("password",password)).andExpect(status().isUnauthorized());
        var context=SecurityContextHolder.createEmptyContext();var principal=new AccessPrincipal(user,false);
        context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(principal,null,principal.getAuthorities()));
        var session=new MockHttpSession();session.setAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY,context);
        mvc.perform(get("/api/me").session(session)).andExpect(status().isUnauthorized());
    }

    @Test void onlyManagementCanCreateOrReissueAndCsrfIsRequired() throws Exception {
        var manager=account(Role.MANAGEMENT);var invite=invite(manager,Role.MARKETING,Set.of(),false);
        var body=request(Role.MARKETING,Set.of(),false);
        mvc.perform(post("/api/users/invitations").with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isUnauthorized());
        for(Role role:List.of(Role.MARKETING,Role.COORDINATION)){
            var session=account(role).session();
            mvc.perform(post("/api/users/invitations").session(session).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isForbidden());
            mvc.perform(post("/api/users/"+invite.userId()+"/invitation").session(session).with(csrf())).andExpect(status().isForbidden());
        }
        mvc.perform(post("/api/users/invitations").session(manager.session()).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isForbidden());
        mvc.perform(post("/api/account-activation").contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isForbidden());
        mvc.perform(post("/api/account-activation/inspect").contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isForbidden());
    }

    @Test void courseAssignmentIsAtomicAndOnlyCoordinationMayReceiveCourses() throws Exception {
        var manager=account(Role.MANAGEMENT);
        for(var body:List.of(request(Role.COORDINATION,Set.of(),false),request(Role.MARKETING,Set.of(UUID.randomUUID()),false),
                request(Role.MANAGEMENT,Set.of(),true),request(Role.COORDINATION,Set.of(UUID.randomUUID()),false))){
            String username=json.readTree(body).path("username").asString();
            mvc.perform(post("/api/users/invitations").session(manager.session()).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isBadRequest());
            assertFalse(users.existsByUsername(username));
        }
        var course=courses.saveAndFlush(new com.mkservice.mkoperation.domain.Course("Curso "+UUID.randomUUID()));
        var invited=invite(manager,Role.COORDINATION,Set.of(course.getId()),false);
        assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM user_courses WHERE user_id=? AND course_id=?",Integer.class,invited.userId(),course.getId()));
    }

    @Test void invalidPasswordDoesNotConsumeAndValidActivationCannotBeReplayed() throws Exception {
        var invite=invite(account(Role.MANAGEMENT),Role.MARKETING,Set.of(),false);
        String shortPassword=UUID.randomUUID().toString().substring(0,7);
        activation(Map.of("token",invite.token(),"password",shortPassword,"passwordConfirmation",shortPassword)).andExpect(status().isBadRequest());
        String password=UUID.randomUUID().toString().substring(0,8);
        activation(Map.of("token",invite.token(),"password",password,"passwordConfirmation",password+"different")).andExpect(status().isBadRequest());
        var good=Map.of("token",invite.token(),"password",password,"passwordConfirmation",password);
        activation(good).andExpect(status().isNoContent());activation(good).andExpect(status().isBadRequest());
        assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM audit_logs WHERE resource_id=? AND action='USER_ACCOUNT_ACTIVATED'",Integer.class,invite.userId()));
    }

    @Test void expiredTokenIsRejected() throws Exception {
        var invite=invite(account(Role.MANAGEMENT),Role.MARKETING,Set.of(),false);
        jdbc.update("UPDATE user_invitations SET issued_at=now()-interval '2 days',expires_at=now()-interval '1 day' WHERE user_id=?",invite.userId());
        activate(invite).andExpect(status().isBadRequest());assertTrue(users.findById(invite.userId()).orElseThrow().isActivationPending());
    }

    @Test void reissueInvalidatesPreviousTokenAndActivatedAccountsCannotBeReissued() throws Exception {
        var manager=account(Role.MANAGEMENT);var old=invite(manager,Role.MARKETING,Set.of(),true);
        var result=mvc.perform(post("/api/users/"+old.userId()+"/invitation").session(manager.session()).with(csrf())).andExpect(status().isOk()).andReturn();
        var renewed=parse(result);activate(old).andExpect(status().isBadRequest());activate(renewed).andExpect(status().isNoContent());
        assertTrue(users.findById(old.userId()).orElseThrow().canPublish());
        mvc.perform(post("/api/users/"+old.userId()+"/invitation").session(manager.session()).with(csrf())).andExpect(status().isConflict());
    }

    @Test void revokedRecipientCannotActivateAndReactivationDoesNotRestoreOldLink() throws Exception {
        var manager=account(Role.MANAGEMENT);var invite=invite(manager,Role.MARKETING,Set.of(),false);
        for(boolean active:List.of(false,true)){
            mvc.perform(patch("/api/users/"+invite.userId()+"/status").session(manager.session()).with(csrf())
                    .contentType(MediaType.APPLICATION_JSON).content("{\"active\":"+active+"}")).andExpect(status().isOk());
            activate(invite).andExpect(status().isBadRequest());
        }
    }

    @Test void revokedIssuerAlsoInvalidatesOutstandingLinks() throws Exception {
        var manager=account(Role.MANAGEMENT);var invite=invite(manager,Role.MARKETING,Set.of(),false);
        var issuer=users.findById(manager.user().getId()).orElseThrow();issuer.deactivate();issuer=users.saveAndFlush(issuer);
        activate(invite).andExpect(status().isBadRequest());issuer.activate();users.saveAndFlush(issuer);
        activate(invite).andExpect(status().isBadRequest());
    }

    @Test void simultaneousActivationHasExactlyOneWinner() throws Exception {
        var invite=invite(account(Role.MANAGEMENT),Role.MARKETING,Set.of(),false);
        var first=CompletableFuture.supplyAsync(()->activateStatus(invite));
        var second=CompletableFuture.supplyAsync(()->activateStatus(invite));
        var results=new ArrayList<>(List.of(first.join(),second.join()));Collections.sort(results);
        assertEquals(List.of(204,400),results);
    }

    @Test void publicActivationIsRateLimitedAndDtosDoNotPrintSecrets() throws Exception {
        String address=ip(),token="x".repeat(43),password=UUID.randomUUID().toString();
        for(int i=0;i<101;i++){
            var result=mvc.perform(post("/api/account-activation/inspect").with(csrf()).with(r->{r.setRemoteAddr(address);return r;})
                    .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("token",token)))).andReturn();
            assertEquals(i<100?400:429,result.getResponse().getStatus());
            assertFalse(result.getResponse().getContentAsString().contains(token));
        }
        assertFalse(new UserInvitationDtos.ActivateRequest(token,password,password).toString().contains(password));
        assertFalse(new UserInvitationDtos.InspectRequest(token).toString().contains(token));
    }

    @Test void spacedUsernameCanBeInvitedActivatedAuthenticatedAndRevoked() throws Exception {
        var manager=account(Role.MANAGEMENT);
        String suffix=UUID.randomUUID().toString(), canonical="guilherme moraes_"+suffix;
        var body=Map.of("name","Guilherme Moraes","username","  Guilherme   Moraes_"+suffix+"  ",
                "email",suffix+"@example.invalid","role","MARKETING","courseIds",List.of(),"canPublish",false);
        var invitation=parse(mvc.perform(post("/api/users/invitations").session(manager.session()).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)))
                .andExpect(status().isCreated()).andReturn());
        assertEquals(canonical,users.findById(invitation.userId()).orElseThrow().getUsername());
        var duplicate=new HashMap<String,Object>(body);
        duplicate.put("username","GUILHERME MORAES_"+suffix.toUpperCase(Locale.ROOT));
        duplicate.put("email",UUID.randomUUID()+"@example.invalid");
        mvc.perform(post("/api/users/invitations").session(manager.session()).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(duplicate)))
                .andExpect(status().isConflict());
        String password=UUID.randomUUID().toString();
        activation(Map.of("token",invitation.token(),"password",password,"passwordConfirmation",password))
                .andExpect(status().isNoContent());
        for(String login:List.of(canonical,"  GUILHERME    MORAES_"+suffix+"  ")){
            mvc.perform(post("/api/auth/login").with(csrf()).with(r->{r.setRemoteAddr(ip());return r;})
                    .param("username",login).param("password",password+"wrong")).andExpect(status().isUnauthorized());
            var result=mvc.perform(post("/api/auth/login").with(csrf()).with(r->{r.setRemoteAddr(ip());return r;})
                    .param("username",login).param("password",password)).andExpect(status().isNoContent()).andReturn();
            var session=(MockHttpSession)result.getRequest().getSession(false);
            var profile=mvc.perform(get("/api/me").session(session)).andExpect(status().isOk()).andReturn();
            assertEquals(canonical,json.readTree(profile.getResponse().getContentAsString()).path("username").asString());
            assertEquals(invitation.userId().toString(),json.readTree(profile.getResponse().getContentAsString()).path("id").asString());
            mvc.perform(post("/api/auth/logout").session(session).with(csrf())).andExpect(status().isNoContent());
        }
        var signedIn=mvc.perform(post("/api/auth/login").with(csrf()).with(r->{r.setRemoteAddr(ip());return r;})
                .param("username",canonical).param("password",password)).andExpect(status().isNoContent()).andReturn();
        var activeSession=(MockHttpSession)signedIn.getRequest().getSession(false);
        mvc.perform(patch("/api/users/"+invitation.userId()+"/status").session(manager.session()).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"active\":false}")).andExpect(status().isOk());
        mvc.perform(get("/api/me").session(activeSession)).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/auth/login").with(csrf()).with(r->{r.setRemoteAddr(ip());return r;})
                .param("username",canonical).param("password",password)).andExpect(status().isUnauthorized());
    }

    @Test void invitationStillRejectsControlsInvalidCharactersAndTooShortNormalizedUsernames() throws Exception {
        var manager=account(Role.MANAGEMENT);long before=users.count();
        for(String username:List.of("  ab  ","    ","Nome\tSobrenome","Nome\nSobrenome","<script>","a".repeat(101))){
            mvc.perform(post("/api/users/invitations").session(manager.session()).with(csrf())
                    .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of(
                            "name","Pessoa teste","username",username,"email",UUID.randomUUID()+"@example.invalid",
                            "role","MARKETING","courseIds",List.of(),"canPublish",false))))
                    .andExpect(status().isBadRequest());
        }
        assertEquals(before,users.count());
    }

    private Account account(Role role) throws Exception {
        String suffix=UUID.randomUUID().toString(),password=UUID.randomUUID().toString();
        var user=users.saveAndFlush(new User("Pessoa teste","i"+suffix,suffix+"@example.invalid",role,encoder.encode(password)));
        var result=mvc.perform(post("/api/auth/login").with(csrf()).with(r->{r.setRemoteAddr(ip());return r;})
                .param("username",user.getUsername()).param("password",password)).andExpect(status().isNoContent()).andReturn();
        return new Account(user,password,(MockHttpSession)result.getRequest().getSession(false));
    }
    private String request(Role role,Set<UUID> courses,boolean publish) {
        String name="new"+UUID.randomUUID();
        return json.writeValueAsString(Map.of("name","Pessoa convidada","username",name,"email",name+"@example.invalid",
                "role",role.name(),"courseIds",courses,"canPublish",publish));
    }
    private Invitation invite(Account manager,Role role,Set<UUID> courses,boolean publish) throws Exception {
        return parse(mvc.perform(post("/api/users/invitations").session(manager.session()).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(request(role,courses,publish))).andExpect(status().isCreated()).andReturn());
    }
    private Invitation parse(MvcResult result) throws Exception {
        JsonNode data=json.readTree(result.getResponse().getContentAsString());
        String path=data.path("activationPath").asString();assertTrue(path.startsWith("/#/activate?token="));
        String token=path.substring(path.indexOf('=')+1);assertTrue(token.matches("[A-Za-z0-9_-]{43}"));
        return new Invitation(UUID.fromString(data.path("userId").asString()),token);
    }
    private org.springframework.test.web.servlet.ResultActions activation(Map<String,?> body) throws Exception {
        return mvc.perform(post("/api/account-activation").with(csrf()).with(r->{r.setRemoteAddr(ip());return r;})
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)));
    }
    private org.springframework.test.web.servlet.ResultActions activate(Invitation invite) throws Exception {
        String password=UUID.randomUUID().toString();return activation(Map.of("token",invite.token(),"password",password,"passwordConfirmation",password));
    }
    private int activateStatus(Invitation invite) { try { return activate(invite).andReturn().getResponse().getStatus(); } catch(Exception ex){throw new IllegalStateException("Activation test failed",ex);} }
    private static String ip() { int n=CLIENT.incrementAndGet();return "192.168."+(n/250)+"."+(n%250+1); }
}
