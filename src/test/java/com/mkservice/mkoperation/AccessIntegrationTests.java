package com.mkservice.mkoperation;

import com.mkservice.mkoperation.domain.Course;
import com.mkservice.mkoperation.domain.Role;
import com.mkservice.mkoperation.domain.User;
import com.mkservice.mkoperation.domain.UserCourse;
import com.mkservice.mkoperation.repository.CourseRepository;
import com.mkservice.mkoperation.repository.UserCourseRepository;
import com.mkservice.mkoperation.repository.UserRepository;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@ActiveProfiles("test")
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@EnabledIfEnvironmentVariable(named = "MKOP_TEST_DB_URL",
        matches = "jdbc:postgresql://(?:127\\.0\\.0\\.1|localhost):[0-9]+/mkoperation_test[A-Za-z0-9_]*")
class AccessIntegrationTests {

    private static final AtomicInteger CLIENT_SEQUENCE = new AtomicInteger();
    private static final String SECURITY_CONTEXT_KEY =
            HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY;

    @Autowired private MockMvc mvc;
    @Autowired private UserRepository users;
    @Autowired private CourseRepository courses;
    @Autowired private UserCourseRepository userCourses;
    @Autowired private PasswordEncoder encoder;
    @Autowired private JdbcTemplate jdbc;

    private final JsonMapper json = JsonMapper.builder().build();

    @Test
    void anonymousRequestsRequireAuthentication() throws Exception {
        mvc.perform(get("/api/me")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/users")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/courses")).andExpect(status().isUnauthorized());
    }

    @Test
    void rejectsInvalidCredentialsAndInactiveAccounts() throws Exception {
        Account account = account(Role.MARKETING);
        String incorrectPassword = UUID.randomUUID().toString();
        MvcResult rejected = mvc.perform(post("/api/auth/login").with(csrf()).with(request -> {
                    request.setRemoteAddr(clientAddress());
                    return request;
                }).param("username", account.user().getUsername()).param("password", incorrectPassword))
                .andExpect(status().isUnauthorized()).andReturn();
        assertNoCredentials(rejected, incorrectPassword, account.password(), account.user().getPasswordHash());

        account.user().deactivate();
        users.saveAndFlush(account.user());
        MvcResult inactive = mvc.perform(post("/api/auth/login").with(csrf()).with(request -> {
                    request.setRemoteAddr(clientAddress());
                    return request;
                }).param("username", account.user().getUsername()).param("password", account.password()))
                .andExpect(status().isUnauthorized()).andReturn();
        assertNoCredentials(inactive, account.password(), account.user().getPasswordHash());
    }

    @Test
    void authenticatedProfileContainsPersonalIdentityWithoutCredentials() throws Exception {
        Account account = account(Role.MARKETING);
        MockHttpSession session = login(account);

        MvcResult result = mvc.perform(get("/api/me").session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(account.user().getId().toString()))
                .andExpect(jsonPath("$.name").value(account.user().getName()))
                .andExpect(jsonPath("$.username").value(account.user().getUsername()))
                .andExpect(jsonPath("$.role").value("MARKETING"))
                .andExpect(jsonPath("$.active").value(true))
                .andReturn();
        assertNoCredentials(result, account.password(), account.user().getPasswordHash());
    }

    @Test
    // csrf() used by other MockMvc tests replaces the shared token repository.
    // A fresh context is required when exercising the production repository itself.
    @org.springframework.test.annotation.DirtiesContext(methodMode = org.springframework.test.annotation.DirtiesContext.MethodMode.BEFORE_METHOD)
    void loginAndLogoutFollowTheRealCsrfContract() throws Exception {
        Account account = account(Role.MARKETING);
        MvcResult csrfResult = mvc.perform(get("/api/auth/csrf"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.headerName").isNotEmpty())
                .andExpect(jsonPath("$.token").isNotEmpty()).andReturn();
        assertTrue(csrfResult.getRequest().getSession(false)==null,"CSRF anônimo não deve criar sessão no servidor");
        jakarta.servlet.http.Cookie csrfCookie=csrfResult.getResponse().getCookie("MKOP_CSRF");
        assertNotNull(csrfCookie);assertTrue(csrfCookie.isHttpOnly());
        JsonNode firstCsrf = tree(csrfResult);

        mvc.perform(post("/api/auth/login").cookie(csrfCookie)
                        .param("username", account.user().getUsername()).param("password", account.password()))
                .andExpect(status().isForbidden());

        MvcResult authenticated = mvc.perform(post("/api/auth/login").cookie(csrfCookie)
                        .header(firstCsrf.path("headerName").asText(), firstCsrf.path("token").asText())
                        .with(request -> {
                            request.setRemoteAddr(clientAddress());
                            return request;
                        }).param("username", account.user().getUsername()).param("password", account.password()))
                .andExpect(status().isNoContent()).andReturn();
        MockHttpSession authenticatedSession = session(authenticated);
        mvc.perform(get("/api/me").session(authenticatedSession)).andExpect(status().isOk());

        MvcResult refreshed = mvc.perform(get("/api/auth/csrf").session(authenticatedSession))
                .andExpect(status().isOk()).andReturn();
        JsonNode nextCsrf = tree(refreshed);
        mvc.perform(post("/api/auth/logout").session(authenticatedSession)
                        .cookie(refreshed.getResponse().getCookie("MKOP_CSRF"))
                        .header(nextCsrf.path("headerName").asText(), nextCsrf.path("token").asText()))
                .andExpect(status().isNoContent());
        assertTrue(authenticatedSession.isInvalid(), "Logout deve invalidar a sessão");
        mvc.perform(get("/api/me").session(authenticatedSession)).andExpect(status().isUnauthorized());
    }

    @Test
    void marketingAndCoordinationCannotManageUsersOrCreateCourses() throws Exception {
        for (Role role : List.of(Role.MARKETING, Role.COORDINATION)) {
            MockHttpSession session = login(account(role));
            UserInput input = newUser(Role.MARKETING);
            mvc.perform(get("/api/users").session(session)).andExpect(status().isForbidden());
            MvcResult rejected = mvc.perform(post("/api/users").session(session).with(csrf())
                            .contentType(MediaType.APPLICATION_JSON).content(userJson(input)))
                    .andExpect(status().isForbidden()).andReturn();
            assertNoCredentials(rejected, input.password());
            mvc.perform(post("/api/courses").session(session).with(csrf())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(json.writeValueAsString(Map.of("name", "Curso " + UUID.randomUUID()))))
                    .andExpect(status().isForbidden());
        }
    }

    @Test
    void managementCreatesUsersWithHashedPasswordsAndTheyCanLogIn() throws Exception {
        Account management = account(Role.MANAGEMENT);
        MockHttpSession session = login(management);
        UserInput input = newUser(Role.MARKETING);
        MvcResult created = createUser(session, input);
        assertNoCredentials(created, input.password());
        User stored = users.findById(UUID.fromString(tree(created).path("id").asText())).orElseThrow();
        assertFalse(input.password().equals(stored.getPasswordHash()), "A senha deve ser armazenada como hash");
        assertTrue(encoder.matches(input.password(), stored.getPasswordHash()), "O hash deve validar a senha recebida");
        assertTrue(stored.getPasswordHash().matches("\\$2[aby]\\$12\\$.{53}"),
                "A codificação deve usar BCrypt com custo 12");

        MockHttpSession newUserSession = login(new Account(stored, input.password()));
        mvc.perform(get("/api/me").session(newUserSession))
                .andExpect(status().isOk()).andExpect(jsonPath("$.username").value(input.username()));
    }

    @Test
    void shortPasswordRemainsRejectedByApiOutsideLocalDemo() throws Exception {
        MockHttpSession session = login(account(Role.MANAGEMENT));
        UserInput generated = newUser(Role.MARKETING);
        UserInput input = new UserInput(generated.name(), generated.username(), generated.email(),
                generated.role(), generated.password().substring(0, 4));

        MvcResult rejected = mvc.perform(post("/api/users").session(session).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(userJson(input)))
                .andExpect(status().isBadRequest()).andReturn();

        assertNoCredentials(rejected, input.password());
        assertFalse(users.existsByUsername(input.username()));
    }

    @Test
    void coordinatorSeesOnlyAssignedCoursesAndCannotAccessAnotherCourseById() throws Exception {
        Account coordinator = account(Role.COORDINATION);
        Course allowed = course();
        Course other = course();
        userCourses.saveAndFlush(new UserCourse(coordinator.user(), allowed));
        MockHttpSession session = login(coordinator);

        mvc.perform(get("/api/courses").session(session))
                .andExpect(status().isOk()).andExpect(jsonPath("$.content.length()").value(1))
                .andExpect(jsonPath("$.content[0].id").value(allowed.getId().toString()));
        mvc.perform(get("/api/courses/{courseId}", allowed.getId()).session(session)).andExpect(status().isOk());
        mvc.perform(get("/api/courses/{courseId}", other.getId()).session(session)).andExpect(status().isForbidden());
    }

    @Test
    void managementReplacesCourseScopeForAnAlreadyAuthenticatedCoordinator() throws Exception {
        MockHttpSession managementSession = login(account(Role.MANAGEMENT));
        Account coordinator = account(Role.COORDINATION);
        Course first = course();
        Course second = course();
        replaceCourses(managementSession, coordinator.user().getId(), Set.of(first.getId()));
        MockHttpSession coordinatorSession = login(coordinator);
        mvc.perform(get("/api/courses/{courseId}", first.getId()).session(coordinatorSession))
                .andExpect(status().isOk());

        replaceCourses(managementSession, coordinator.user().getId(), Set.of(second.getId()));

        mvc.perform(get("/api/courses").session(coordinatorSession))
                .andExpect(status().isOk()).andExpect(jsonPath("$.content.length()").value(1))
                .andExpect(jsonPath("$.content[0].id").value(second.getId().toString()));
        mvc.perform(get("/api/courses/{courseId}", first.getId()).session(coordinatorSession))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/courses/{courseId}", second.getId()).session(coordinatorSession))
                .andExpect(status().isOk());
    }

    @Test
    void deactivationInvalidatesAllSessionsAndReactivationDoesNotRestoreOldAuthentication() throws Exception {
        MockHttpSession managementSession = login(account(Role.MANAGEMENT));
        Account target = account(Role.MARKETING);
        MockHttpSession firstSession = login(target);
        MockHttpSession secondSession = login(target);
        SecurityContext storedContext = (SecurityContext) firstSession.getAttribute(SECURITY_CONTEXT_KEY);
        assertNotNull(storedContext);
        SecurityContext oldContext = SecurityContextHolder.createEmptyContext();
        oldContext.setAuthentication(storedContext.getAuthentication());

        changeStatus(managementSession, target.user().getId(), false);

        assertTrue(firstSession.isInvalid(), "A revogação deve invalidar a primeira sessão após commit");
        assertTrue(secondSession.isInvalid(), "A revogação deve invalidar todas as sessões após commit");
        mvc.perform(get("/api/me").session(firstSession)).andExpect(status().isUnauthorized());

        changeStatus(managementSession, target.user().getId(), true);
        MockHttpSession copiedSession = new MockHttpSession();
        copiedSession.setAttribute(SECURITY_CONTEXT_KEY, oldContext);
        mvc.perform(get("/api/me").session(copiedSession)).andExpect(status().isUnauthorized());
        assertTrue(copiedSession.isInvalid(), "O contexto anterior à revogação deve continuar inválido");

        MockHttpSession freshSession = login(target);
        mvc.perform(get("/api/me").session(freshSession)).andExpect(status().isOk());
    }

    @Test
    void creationRejectsPasswordsOver72Utf8BytesAndDuplicateUsersWithoutEchoingSecrets() throws Exception {
        MockHttpSession managementSession = login(account(Role.MANAGEMENT));
        UserInput generated = newUser(Role.MARKETING);
        String oversized = UUID.randomUUID().toString().replace("-", "").chars().limit(25)
                .mapToObj(value -> "é" + (char) value).collect(Collectors.joining());
        UserInput invalid = new UserInput(generated.name(), generated.username(), generated.email(),
                generated.role(), oversized);
        MvcResult rejected = mvc.perform(post("/api/users").session(managementSession).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(userJson(invalid)))
                .andExpect(status().isBadRequest()).andReturn();
        assertNoCredentials(rejected, oversized);

        createUser(managementSession, generated);
        UserInput duplicateUsername = newUser(Role.MARKETING);
        duplicateUsername = new UserInput(duplicateUsername.name(), generated.username(), duplicateUsername.email(),
                duplicateUsername.role(), duplicateUsername.password());
        MvcResult usernameConflict = mvc.perform(post("/api/users").session(managementSession).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(userJson(duplicateUsername)))
                .andExpect(status().isConflict()).andReturn();
        assertNoCredentials(usernameConflict, generated.password(), duplicateUsername.password());

        UserInput duplicateEmail = newUser(Role.MARKETING);
        duplicateEmail = new UserInput(duplicateEmail.name(), duplicateEmail.username(), generated.email(),
                duplicateEmail.role(), duplicateEmail.password());
        MvcResult emailConflict = mvc.perform(post("/api/users").session(managementSession).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(userJson(duplicateEmail)))
                .andExpect(status().isConflict()).andReturn();
        assertNoCredentials(emailConflict, generated.password(), duplicateEmail.password());
    }

    @Test
    void sensitiveOperationsWriteAuditRecordsWithoutPasswordsOrHashes() throws Exception {
        Account management = account(Role.MANAGEMENT);
        MockHttpSession managementSession = login(management);
        UserInput coordinator = newUser(Role.COORDINATION);
        MvcResult created = createUser(managementSession, coordinator);
        UUID userId = UUID.fromString(tree(created).path("id").asText());
        MvcResult courseCreated = mvc.perform(post("/api/courses").session(managementSession).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("name", "Curso " + UUID.randomUUID()))))
                .andExpect(status().isCreated()).andReturn();
        UUID courseId = UUID.fromString(tree(courseCreated).path("id").asText());
        replaceCourses(managementSession, userId, Set.of(courseId));
        replaceCourses(managementSession, userId, Set.of());
        changeStatus(managementSession, userId, false);

        List<Map<String, Object>> entries = jdbc.queryForList(
                "SELECT action, details FROM access_test.audit_logs WHERE actor_id = ?", management.user().getId());
        Set<String> actions = entries.stream().map(entry -> (String) entry.get("action")).collect(Collectors.toSet());
        assertEquals(Set.of("LOGIN_SUCCEEDED", "USER_CREATED", "COURSE_CREATED", "USER_COURSE_LINKED", "USER_COURSE_UNLINKED",
                "USER_STATUS_CHANGED"), actions);
        assertEquals(6, entries.size());
        String createdHash = users.findById(userId).orElseThrow().getPasswordHash();
        for (Map<String, Object> entry : entries) {
            String details = (String) entry.get("details");
            assertFalse(details.contains(coordinator.password()), "Auditoria não deve conter senha");
            assertFalse(details.contains(management.password()), "Auditoria não deve conter senha do ator");
            assertFalse(details.contains(createdHash), "Auditoria não deve conter hash");
            assertFalse(details.toLowerCase().contains("password"), "Auditoria não deve conter campos de credencial");
        }
    }

    private Account account(Role role) {
        UserInput input = newUser(role);
        User user = users.saveAndFlush(new User(input.name(), input.username(), input.email(), role,
                encoder.encode(input.password())));
        return new Account(user, input.password());
    }

    private UserInput newUser(Role role) {
        String suffix = UUID.randomUUID().toString().replace("-", "");
        return new UserInput("Pessoa " + suffix, "user_" + suffix, suffix + "@example.invalid", role,
                UUID.randomUUID().toString());
    }

    private Course course() {
        return courses.saveAndFlush(new Course("Curso " + UUID.randomUUID()));
    }

    @Test
    void administrativeCreationAlsoAcceptsSpacedUsernamesWithoutChangingExistingLogin() throws Exception {
        Account manager=account(Role.MANAGEMENT);
        MockHttpSession managementSession=login(manager);
        String suffix=UUID.randomUUID().toString(), password=UUID.randomUUID().toString().substring(0,8);
        var input=new UserInput("Guilherme Moraes","  Guilherme   Moraes_"+suffix+"  ",
                suffix+"@example.invalid",Role.MARKETING,password);
        MvcResult created=createUser(managementSession,input);
        String username=json.readTree(created.getResponse().getContentAsString()).path("username").asString();
        assertEquals("guilherme moraes_"+suffix,username);
        mvc.perform(post("/api/auth/login").with(csrf()).with(request->{request.setRemoteAddr(clientAddress());return request;})
                .param("username","GUILHERME    MORAES_"+suffix).param("password",password))
                .andExpect(status().isNoContent());
        assertNotNull(login(manager));
    }

    private MockHttpSession login(Account account) throws Exception {
        MvcResult authenticated = mvc.perform(post("/api/auth/login").with(csrf()).with(request -> {
                    request.setRemoteAddr(clientAddress());
                    return request;
                }).param("username", account.user().getUsername()).param("password", account.password()))
                .andExpect(status().isNoContent()).andReturn();
        return session(authenticated);
    }

    private MvcResult createUser(MockHttpSession session, UserInput input) throws Exception {
        return mvc.perform(post("/api/users").session(session).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(userJson(input)))
                .andExpect(status().isCreated()).andReturn();
    }

    private void replaceCourses(MockHttpSession session, UUID userId, Set<UUID> courseIds) throws Exception {
        mvc.perform(put("/api/users/{userId}/courses", userId).session(session).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("courseIds", courseIds))))
                .andExpect(status().isOk());
    }

    private void changeStatus(MockHttpSession session, UUID userId, boolean active) throws Exception {
        mvc.perform(patch("/api/users/{userId}/status", userId).session(session).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("active", active))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.active").value(active));
    }

    private String userJson(UserInput input) {
        return json.writeValueAsString(Map.of("name", input.name(), "username", input.username(),
                "email", input.email(), "role", input.role().name(), "password", input.password()));
    }

    private JsonNode tree(MvcResult result) throws Exception {
        return json.readTree(result.getResponse().getContentAsString());
    }

    private MockHttpSession session(MvcResult result) {
        MockHttpSession session = (MockHttpSession) result.getRequest().getSession(false);
        assertNotNull(session, "A autenticação deve criar ou manter uma sessão");
        return session;
    }

    private void assertNoCredentials(MvcResult result, String... secrets) throws Exception {
        String body = result.getResponse().getContentAsString();
        for (String secret : secrets) {
            assertFalse(body.contains(secret), "A resposta não deve conter credenciais");
        }
        assertFalse(body.contains("password"), "A resposta não deve conter campo de senha");
        assertFalse(body.contains("passwordHash"), "A resposta não deve conter campo de hash");
        assertFalse(body.contains("$2a$") || body.contains("$2b$") || body.contains("$2y$"),
                "A resposta não deve conter hash BCrypt");
    }

    private String clientAddress() {
        int sequence = CLIENT_SEQUENCE.incrementAndGet();
        return "192.0." + sequence / 250 + "." + (sequence % 250 + 1);
    }

    private record Account(User user, String password) { }
    private record UserInput(String name, String username, String email, Role role, String password) { }
}
