package com.mkservice.mkoperation;

import com.mkservice.mkoperation.domain.Course;
import com.mkservice.mkoperation.domain.InstagramAccount;
import com.mkservice.mkoperation.domain.InstagramAccountType;
import com.mkservice.mkoperation.domain.Role;
import com.mkservice.mkoperation.domain.User;
import com.mkservice.mkoperation.domain.UserCourse;
import com.mkservice.mkoperation.integration.meta.MetaGateway;
import com.mkservice.mkoperation.integration.meta.MetaGatewayException;
import com.mkservice.mkoperation.integration.meta.MetaTokenVault;
import com.mkservice.mkoperation.integration.meta.InstagramTestScope;
import com.mkservice.mkoperation.repository.CourseRepository;
import com.mkservice.mkoperation.repository.InstagramAccountRepository;
import com.mkservice.mkoperation.repository.UserCourseRepository;
import com.mkservice.mkoperation.repository.UserRepository;
import com.mkservice.mkoperation.service.RealPublishingSettings;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Exercises the real security, database and vault with a fully fake Meta gateway. */
@SpringBootTest
@ActiveProfiles("test")
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@EnabledIfEnvironmentVariable(named = "MKOP_TEST_DB_URL",
        matches = "jdbc:postgresql://(?:127\\.0\\.0\\.1|localhost):[0-9]+/mkoperation_test[A-Za-z0-9_]*")
class MetaConnectionIntegrationTests {
    private static final String CALLBACK = "/api/meta/instagram/callback";
    private static final String REDIRECT = "/?instagram_connection=";
    private static final Set<String> SCOPES = Set.of(
            "instagram_business_basic", "instagram_business_content_publish");
    private static final AtomicInteger SEQUENCE = new AtomicInteger();
    private static final String SYNTHETIC_APP_SECRET = UUID.randomUUID().toString();
    private static final String TEST_KEY = randomKey();

    @Autowired private MockMvc mvc;
    @Autowired private UserRepository users;
    @Autowired private CourseRepository courses;
    @Autowired private InstagramAccountRepository accounts;
    @Autowired private UserCourseRepository assignments;
    @Autowired private PasswordEncoder encoder;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private MetaTokenVault vault;
    @MockitoBean private MetaGateway gateway;
    @MockitoSpyBean private RealPublishingSettings realPublishing;

    private final JsonMapper json = JsonMapper.builder().build();
    private final List<UUID> fixtureIds = new ArrayList<>();

    @DynamicPropertySource
    static void configureOnlySyntheticMetaCredentials(DynamicPropertyRegistry properties) {
        properties.add("mkoperation.meta.enabled", () -> "true");
        properties.add("mkoperation.meta.instagram-app-id", () -> "12345");
        properties.add("mkoperation.meta.instagram-app-secret", () -> SYNTHETIC_APP_SECRET);
        properties.add("mkoperation.meta.redirect-uri", () -> "https://mkoperation.example" + CALLBACK);
        properties.add("mkoperation.meta.graph-version", () -> "v25.0");
        properties.add("mkoperation.meta.token-key", () -> TEST_KEY);
    }

    @BeforeEach
    void removeOnlyConnectionFixturesFromTheIsolatedTestDatabase() {
        jdbc.update("DELETE FROM instagram_oauth_states");
        jdbc.update("DELETE FROM instagram_connections");
        reset(gateway);
        reset(realPublishing);
    }

    @AfterEach
    void removeCreatedConnectionFixtures() {
        jdbc.update("DELETE FROM instagram_oauth_states");
        jdbc.update("DELETE FROM instagram_connections");
        accounts.deleteAllByIdInBatch(fixtureIds);
    }

    @Test
    void connectionMutationsRequireAuthenticationCsrfAndManagement() throws Exception {
        Person manager = person(Role.MANAGEMENT);
        InstagramAccount account = fixture(manager.user());
        String base = connection(account);
        mvc.perform(get("/api/meta/instagram/config")).andExpect(status().isUnauthorized());
        mvc.perform(get(base)).andExpect(status().isUnauthorized());
        mvc.perform(origin(post(base + "/authorize")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"version\":0}"))
                .andExpect(status().isUnauthorized());
        MockHttpSession management = login(manager);
        mvc.perform(origin(post(base + "/authorize")).session(management)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"version\":0}"))
                .andExpect(status().isForbidden());
        mvc.perform(origin(delete(base)).session(management)).andExpect(status().isForbidden());

        for (Role role : List.of(Role.MARKETING, Role.COORDINATION)) {
            MockHttpSession session = login(person(role));
            mvc.perform(write(post(base + "/authorize"), session, Map.of("version", 0)))
                    .andExpect(status().isForbidden());
            mvc.perform(write(post(base + "/refresh"), session, Map.of()))
                    .andExpect(status().isForbidden());
            mvc.perform(origin(delete(base)).session(session).with(csrf()))
                    .andExpect(status().isForbidden());
        }
        verifyNoInteractions(gateway);
    }

    @Test
    void insecureOrUnexpectedOriginCannotBeginOrConsumeAnAuthorization() throws Exception {
        Person manager = person(Role.MANAGEMENT);
        MockHttpSession session = login(manager);
        InstagramAccount account = fixture(manager.user());
        for (String difference : List.of("http", "host", "port")) {
            mvc.perform(wrongOrigin(post(connection(account) + "/authorize"), difference).session(session)
                            .with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{\"version\":0}"))
                    .andExpect(status().isForbidden());
        }
        assertEquals(0, stateCount(account));
        stubGrant(account);
        String state = authorize(account, session);
        for (String difference : List.of("http", "host", "port")) {
            mvc.perform(wrongOrigin(get(CALLBACK), difference).session(session)
                            .param("state", state).param("code", UUID.randomUUID().toString()))
                    .andExpect(status().isSeeOther()).andExpect(redirectedUrl(result("failed")));
            assertEquals(1, stateCount(account));
        }
        verifyNoInteractions(gateway);
        callback(session, state).andExpect(status().isSeeOther())
                .andExpect(redirectedUrl(result("connected")));
    }

    @Test
    void connectsOnlyTheAuthorizedIdentityAndKeepsSecretsOutOfResponsesAndAudit() throws Exception {
        Person manager = person(Role.MANAGEMENT);
        MockHttpSession session = login(manager);
        InstagramAccount account = fixture(manager.user());
        MetaGateway.Grant grant = stubGrant(account);
        String state = authorize(account, session);

        Map<String, Object> storedState = jdbc.queryForMap(
                "SELECT state_hash, session_hash FROM instagram_oauth_states WHERE account_id=?", account.getId());
        assertNotEquals(state, storedState.get("state_hash"));
        assertNotEquals(session.getId(), storedState.get("session_hash"));
        callback(session, state).andExpect(status().isSeeOther())
                .andExpect(redirectedUrl(result("connected")));

        MvcResult details = mvc.perform(get(connection(account)).session(session))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CONNECTED"))
                .andExpect(jsonPath("$.username").value(account.getUsername()))
                .andExpect(jsonPath("$.instagramUserId").isNotEmpty())
                .andExpect(jsonPath("$.expiresAt").isNotEmpty())
                .andExpect(jsonPath("$.lastVerifiedAt").isNotEmpty())
                .andExpect(jsonPath("$.canRefresh").value(false)).andReturn();
        MvcResult registry = mvc.perform(get("/api/instagram-accounts/{id}", account.getId()).session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.connectionStatus").value("CONNECTED")).andReturn();
        byte[] ciphertext = ciphertext(account);
        assertNotNull(ciphertext);
        assertTrue(ciphertext.length > 28);
        assertFalse(new String(ciphertext, StandardCharsets.UTF_8).contains(grant.accessToken()));
        assertPrivateValuesAbsent(details, grant.accessToken(), manager.password(), TEST_KEY, SYNTHETIC_APP_SECRET);
        assertPrivateValuesAbsent(registry, grant.accessToken(), manager.password(), TEST_KEY, SYNTHETIC_APP_SECRET);
        assertAuditOmits(account, grant.accessToken(), state, session.getId(), TEST_KEY, SYNTHETIC_APP_SECRET);
        assertEquals(0, stateCount(account));
    }

    @Test
    void rejectsAnotherProfileEvenWhenTheMetaGrantIsOtherwiseValid() throws Exception {
        Person manager = person(Role.MANAGEMENT);
        MockHttpSession session = login(manager);
        InstagramAccount account = fixture(manager.user());
        MetaGateway.Grant grant = stubGrant(account);
        when(gateway.identity(grant.accessToken())).thenReturn(
                new MetaGateway.Identity(instagramId(), "another.profile", "BUSINESS"));
        failedCallback(account, session);
        assertEquals(0, connectionCount(account));
    }

    @Test
    void linuxConnectionScopeBlocksAnUnlistedProfileBeforeCreatingOAuthState() throws Exception {
        Person manager = person(Role.MANAGEMENT);
        MockHttpSession session = login(manager);
        InstagramAccount account = fixture(manager.user());
        restrictConnectionsToTheLinuxRehearsal();

        mvc.perform(write(post(connection(account) + "/authorize"), session, Map.of("version", account.getVersion())))
                .andExpect(status().isForbidden());
        assertEquals(0, stateCount(account));
        assertEquals(0, connectionCount(account));
        verifyNoInteractions(gateway);
    }

    @Test
    void officialCourseHandleCanConnectOnlyForItsOwnCourse() throws Exception {
        Person manager = person(Role.MANAGEMENT);
        MockHttpSession session = login(manager);
        restrictConnectionsToTheLinuxRehearsal();
        InstagramAccount account = fixture(manager.user(), "sistemas.unifef", InstagramAccountType.COURSE);
        mvc.perform(write(post(connection(account) + "/authorize"), session, Map.of("version", account.getVersion())))
                .andExpect(status().isForbidden());
        assertEquals(0, stateCount(account));
        Course course = courses.findById(account.getCourse().getId()).orElseThrow();
        course.rename("Sistemas de Informação");
        courses.saveAndFlush(course);
        stubGrant(account);
        connect(account, session);
        assertEquals(1, connectionCount(account));
        assertFalse(realPublishing.allowedUsername(account.getUsername()));
    }

    @Test
    void linuxConnectionScopeConsumesAnOldUnlistedStateWithoutExchangingItsCode() throws Exception {
        Person manager = person(Role.MANAGEMENT);
        MockHttpSession session = login(manager);
        InstagramAccount account = fixture(manager.user());
        String state = authorize(account, session);
        restrictConnectionsToTheLinuxRehearsal();

        callback(session, state).andExpect(status().isSeeOther())
                .andExpect(redirectedUrl(result("failed")));
        assertEquals(0, stateCount(account));
        assertEquals(0, connectionCount(account));
        verifyNoInteractions(gateway);
    }

    @Test
    void linuxConnectionScopeBlocksRefreshingAnUnlistedExistingConnectionBeforeMeta() throws Exception {
        Person manager = person(Role.MANAGEMENT);
        MockHttpSession session = login(manager);
        InstagramAccount account = fixture(manager.user());
        MetaGateway.Grant grant = stubGrant(account);
        when(gateway.exchangeCode(anyString())).thenReturn(new MetaGateway.Grant(grant.accessToken(),
                Instant.now().minus(2, ChronoUnit.DAYS), grant.expiresAt(), SCOPES));
        connect(account, session);
        byte[] originalCiphertext = ciphertext(account);
        reset(gateway);
        restrictConnectionsToTheLinuxRehearsal();

        mvc.perform(write(post(connection(account) + "/refresh"), session, Map.of()))
                .andExpect(status().isForbidden());
        assertArrayEquals(originalCiphertext, ciphertext(account));
        verifyNoInteractions(gateway);
    }

    @Test
    void linuxConnectionScopeAllowsBothApprovedIdentitiesIncludingTheInstitutionalTestType() throws Exception {
        Person manager = person(Role.MANAGEMENT);
        MockHttpSession session = login(manager);
        restrictConnectionsToTheLinuxRehearsal();
        for (String username : InstagramTestScope.USERNAMES) {
            InstagramAccount account = fixture(manager.user(), username,
                    username.equals("instituicaofef") ? InstagramAccountType.INSTITUTIONAL : InstagramAccountType.COURSE);
            stubGrant(account);
            connect(account, session);
            assertEquals(1, connectionCount(account));
        }
        verify(gateway, times(2)).exchangeCode(anyString());
        verify(gateway, times(2)).identity(anyString());
    }

    @Test
    void linuxConnectionScopeStillRejectsAnotherApprovedOrUnlistedIdentityReturnedByMeta() throws Exception {
        Person manager = person(Role.MANAGEMENT);
        MockHttpSession session = login(manager);
        InstagramAccount account = fixture(manager.user(), "curso.sistemas", InstagramAccountType.COURSE);
        restrictConnectionsToTheLinuxRehearsal();
        MetaGateway.Grant grant = stubGrant(account);
        for (String returnedUsername : List.of("instituicaofef", "another.profile")) {
            when(gateway.identity(grant.accessToken())).thenReturn(
                    new MetaGateway.Identity(instagramId(), returnedUsername, "BUSINESS"));
            failedCallback(account, session);
            assertEquals(0, connectionCount(account));
        }
        verify(gateway, times(2)).exchangeCode(anyString());
        verify(gateway, times(2)).identity(grant.accessToken());
    }

    @Test
    void linuxConnectionScopeIsRecheckedBeforePersistingAnExchangedGrant() throws Exception {
        Person manager = person(Role.MANAGEMENT);
        MockHttpSession session = login(manager);
        InstagramAccount account = fixture(manager.user(), "curso.sistemas", InstagramAccountType.COURSE);
        restrictConnectionsToTheLinuxRehearsal();
        MetaGateway.Grant grant = stubGrant(account);
        when(gateway.exchangeCode(anyString())).thenAnswer(invocation -> {
            doReturn(false).when(realPublishing).allowedUsername(account.getUsername());
            return grant;
        });

        failedCallback(account, session);
        assertEquals(0, connectionCount(account));
        verify(gateway, times(1)).exchangeCode(anyString());
        verify(gateway, times(1)).identity(grant.accessToken());
    }

    @Test
    void rejectsPersonalAccountsAndMissingPublicationPermission() throws Exception {
        Person manager = person(Role.MANAGEMENT);
        MockHttpSession session = login(manager);
        InstagramAccount account = fixture(manager.user());
        MetaGateway.Grant grant = stubGrant(account);
        when(gateway.identity(grant.accessToken())).thenReturn(
                new MetaGateway.Identity(instagramId(), account.getUsername(), "PERSONAL"));
        failedCallback(account, session);
        assertEquals(0, connectionCount(account));

        when(gateway.exchangeCode(anyString())).thenReturn(new MetaGateway.Grant(grant.accessToken(),
                grant.issuedAt(), grant.expiresAt(), Set.of("instagram_business_basic")));
        when(gateway.identity(grant.accessToken())).thenReturn(
                new MetaGateway.Identity(instagramId(), account.getUsername(), "BUSINESS"));
        failedCallback(account, session);
        assertEquals(0, connectionCount(account));
    }

    @Test
    void expiredGrantCannotBecomeAConnectedAccount() throws Exception {
        Person manager = person(Role.MANAGEMENT);
        MockHttpSession session = login(manager);
        InstagramAccount account = fixture(manager.user());
        MetaGateway.Grant grant = stubGrant(account);
        when(gateway.exchangeCode(anyString())).thenReturn(new MetaGateway.Grant(grant.accessToken(),
                Instant.now().minus(2, ChronoUnit.DAYS), Instant.now().minusSeconds(1), SCOPES));
        failedCallback(account, session);
        assertEquals(0, connectionCount(account));
    }

    @Test
    void missingAndUnknownStateCannotContactMeta() throws Exception {
        MockHttpSession session = login(person(Role.MANAGEMENT));
        mvc.perform(origin(get(CALLBACK)).session(session).param("code", UUID.randomUUID().toString()))
                .andExpect(status().isSeeOther()).andExpect(redirectedUrl(result("failed")));
        callback(session, UUID.randomUUID().toString())
                .andExpect(status().isSeeOther()).andExpect(redirectedUrl(result("failed")));
        verifyNoInteractions(gateway);
    }

    @Test
    void stateBelongsToTheOriginalSessionAndCannotBeReplayed() throws Exception {
        Person manager = person(Role.MANAGEMENT);
        MockHttpSession original = login(manager);
        MockHttpSession anotherSession = login(manager);
        InstagramAccount account = fixture(manager.user());
        stubGrant(account);
        String state = authorize(account, original);
        callback(anotherSession, state).andExpect(status().isSeeOther())
                .andExpect(redirectedUrl(result("failed")));
        verifyNoInteractions(gateway);
        callback(original, state).andExpect(status().isSeeOther())
                .andExpect(redirectedUrl(result("connected")));
        callback(original, state).andExpect(status().isSeeOther())
                .andExpect(redirectedUrl(result("failed")));
        verify(gateway, times(1)).exchangeCode(anyString());
    }

    @Test
    void expiredStateCannotContactMeta() throws Exception {
        Person manager = person(Role.MANAGEMENT);
        MockHttpSession session = login(manager);
        InstagramAccount account = fixture(manager.user());
        String state = authorize(account, session);
        jdbc.update("UPDATE instagram_oauth_states SET expires_at=? WHERE account_id=?",
                Timestamp.from(Instant.now().minusSeconds(1)), account.getId());
        callback(session, state).andExpect(status().isSeeOther())
                .andExpect(redirectedUrl(result("failed")));
        verifyNoInteractions(gateway);
    }

    @Test
    void cancellationConsumesStateWithoutEchoingProviderText() throws Exception {
        Person manager = person(Role.MANAGEMENT);
        MockHttpSession session = login(manager);
        InstagramAccount account = fixture(manager.user());
        String state = authorize(account, session);
        String untrustedText = "<script>" + UUID.randomUUID() + "</script>";
        MvcResult cancelled = mvc.perform(origin(get(CALLBACK)).session(session).param("state", state)
                        .param("error", "access_denied").param("error_description", untrustedText))
                .andExpect(status().isSeeOther()).andExpect(redirectedUrl(result("cancelled"))).andReturn();
        assertPrivateValuesAbsent(cancelled, untrustedText, state);
        callback(session, state).andExpect(status().isSeeOther())
                .andExpect(redirectedUrl(result("failed")));
        assertEquals(0, stateCount(account));
        verifyNoInteractions(gateway);
    }

    @Test
    void changedAccountMetadataInvalidatesAnOutstandingAuthorization() throws Exception {
        Person manager = person(Role.MANAGEMENT);
        MockHttpSession session = login(manager);
        InstagramAccount account = fixture(manager.user());
        String state = authorize(account, session);
        mvc.perform(write(put("/api/instagram-accounts/{id}", account.getId()), session,
                        Map.of("username", handle(), "displayName", "Perfil alterado", "version", 0)))
                .andExpect(status().isOk());
        callback(session, state).andExpect(status().isSeeOther())
                .andExpect(redirectedUrl(result("failed")));
        verifyNoInteractions(gateway);
    }

    @Test
    void inactiveAccountOrCourseCannotBeginAnAuthorization() throws Exception {
        Person manager = person(Role.MANAGEMENT);
        MockHttpSession session = login(manager);
        InstagramAccount inactiveAccount = fixture(manager.user());
        mvc.perform(write(patch("/api/instagram-accounts/{id}/status", inactiveAccount.getId()), session,
                        Map.of("active", false, "version", 0))).andExpect(status().isOk());
        mvc.perform(write(post(connection(inactiveAccount) + "/authorize"), session, Map.of("version", 1)))
                .andExpect(status().is4xxClientError());
        InstagramAccount inactiveCourseAccount = fixture(manager.user());
        Course course = courses.findById(inactiveCourseAccount.getCourse().getId()).orElseThrow();
        course.deactivate();
        courses.saveAndFlush(course);
        mvc.perform(write(post(connection(inactiveCourseAccount) + "/authorize"), session, Map.of("version", 0)))
                .andExpect(status().is4xxClientError());
        verifyNoInteractions(gateway);
    }

    @Test
    void accessRevokedWhileOnInstagramDeniesTheCallback() throws Exception {
        Person manager = person(Role.MANAGEMENT);
        MockHttpSession session = login(manager);
        InstagramAccount account = fixture(manager.user());
        String state = authorize(account, session);
        manager.user().deactivate();
        users.saveAndFlush(manager.user());
        callback(session, state).andExpect(status().isUnauthorized());
        verifyNoInteractions(gateway);
        assertEquals(0, connectionCount(account));
    }

    @Test
    void connectionReadsRespectCoordinatorCourseScope() throws Exception {
        Person manager = person(Role.MANAGEMENT);
        InstagramAccount own = fixture(manager.user());
        InstagramAccount another = fixture(manager.user());
        Person coordinator = person(Role.COORDINATION);
        assignments.saveAndFlush(new UserCourse(coordinator.user(), own.getCourse()));
        MockHttpSession session = login(coordinator);
        mvc.perform(get(connection(own)).session(session)).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("NOT_CONNECTED"));
        mvc.perform(get(connection(another)).session(session)).andExpect(status().isForbidden());
        verifyNoInteractions(gateway);
    }

    @Test
    void disconnectErasesTheTokenAndOutstandingAuthorization() throws Exception {
        Person manager = person(Role.MANAGEMENT);
        MockHttpSession session = login(manager);
        InstagramAccount account = fixture(manager.user());
        stubGrant(account);
        connect(account, session);
        String pendingState = authorize(account, session);
        mvc.perform(origin(delete(connection(account))).session(session).with(csrf()))
                .andExpect(status().isNoContent());
        assertEquals(0, connectionCount(account));
        assertEquals(0, stateCount(account));
        mvc.perform(get(connection(account)).session(session)).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("NOT_CONNECTED"));
        callback(session, pendingState).andExpect(status().isSeeOther())
                .andExpect(redirectedUrl(result("failed")));
        verify(gateway, times(1)).exchangeCode(anyString());
    }

    @Test
    void disconnectDuringTheFirstCodeExchangePreventsAConnectionFromBeingCreated() throws Exception {
        Person manager = person(Role.MANAGEMENT);
        MockHttpSession session = login(manager);
        MockHttpSession anotherManager = login(person(Role.MANAGEMENT));
        InstagramAccount account = fixture(manager.user());
        MetaGateway.Grant grant = stubGrant(account);
        String state = authorize(account, session);
        AtomicBoolean disconnected = new AtomicBoolean();
        when(gateway.exchangeCode(anyString())).thenAnswer(invocation -> {
            onAnotherRequestThread(() -> {
                mvc.perform(origin(delete(connection(account))).session(anotherManager).with(csrf()))
                        .andExpect(status().isNoContent());
                disconnected.set(true);
                return null;
            });
            return grant;
        });

        callback(session, state).andExpect(status().isSeeOther())
                .andExpect(redirectedUrl(result("failed")));
        assertTrue(disconnected.get(), "A desconexão concorrente deve ter sido concluída.");
        assertEquals(0, connectionCount(account));
        mvc.perform(get(connection(account)).session(session)).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("NOT_CONNECTED"));
        Long currentVersion = jdbc.queryForObject("SELECT version FROM instagram_accounts WHERE id=?",
                Long.class, account.getId());
        assertTrue(currentVersion > account.getVersion(), "Desconectar deve invalidar autorizações já em processamento.");
    }

    @Test
    void revokingAccessDuringTheCodeExchangePreventsCredentialsFromBeingStored() throws Exception {
        Person manager = person(Role.MANAGEMENT);
        MockHttpSession session = login(manager);
        MockHttpSession anotherManager = login(person(Role.MANAGEMENT));
        InstagramAccount account = fixture(manager.user());
        MetaGateway.Grant grant = stubGrant(account);
        String state = authorize(account, session);
        AtomicBoolean revoked = new AtomicBoolean();
        when(gateway.exchangeCode(anyString())).thenAnswer(invocation -> {
            onAnotherRequestThread(() -> {
                mvc.perform(write(patch("/api/users/{id}/status", manager.user().getId()), anotherManager,
                                Map.of("active", false))).andExpect(status().isOk());
                revoked.set(true);
                return null;
            });
            return grant;
        });

        callback(session, state).andExpect(status().isSeeOther())
                .andExpect(redirectedUrl(result("failed")));
        assertTrue(revoked.get(), "A revogação concorrente deve ter sido concluída.");
        assertTrue(session.isInvalid(), "A revogação deve invalidar também a sessão que iniciou o OAuth.");
        assertEquals(0, connectionCount(account));
        verify(gateway, times(1)).exchangeCode(anyString());
    }

    @Test
    void renamingAConnectedProfileClearsItsCredentials() throws Exception {
        Person manager = person(Role.MANAGEMENT);
        MockHttpSession session = login(manager);
        InstagramAccount account = fixture(manager.user());
        stubGrant(account);
        connect(account, session);
        mvc.perform(write(put("/api/instagram-accounts/{id}", account.getId()), session,
                        Map.of("username", handle(), "displayName", account.getDisplayName(), "version", 0)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.connectionStatus").value("NOT_CONNECTED"));
        assertEquals(0, connectionCount(account));
    }

    @Test
    void tokensUnderTwentyFourHoursOldCannotBeRefreshed() throws Exception {
        Person manager = person(Role.MANAGEMENT);
        MockHttpSession session = login(manager);
        InstagramAccount account = fixture(manager.user());
        stubGrant(account);
        connect(account, session);
        mvc.perform(write(post(connection(account) + "/refresh"), session, Map.of()))
                .andExpect(status().is4xxClientError());
        verify(gateway, never()).refresh(anyString());
    }

    @Test
    void expiredConnectionIsReportedAndCannotBeRefreshed() throws Exception {
        Person manager = person(Role.MANAGEMENT);
        MockHttpSession session = login(manager);
        InstagramAccount account = fixture(manager.user());
        stubGrant(account);
        connect(account, session);
        jdbc.update("UPDATE instagram_connections SET token_issued_at=?, token_expires_at=? WHERE account_id=?",
                Timestamp.from(Instant.now().minus(61, ChronoUnit.DAYS)),
                Timestamp.from(Instant.now().minusSeconds(1)), account.getId());
        mvc.perform(get(connection(account)).session(session)).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("EXPIRED"))
                .andExpect(jsonPath("$.canRefresh").value(false));
        mvc.perform(write(post(connection(account) + "/refresh"), session, Map.of()))
                .andExpect(status().is4xxClientError());
        verify(gateway, never()).refresh(anyString());
    }

    @Test
    void eligibleRefreshReplacesTheCiphertextAndPreservesTheConnectionIdentity() throws Exception {
        Person manager = person(Role.MANAGEMENT);
        MockHttpSession session = login(manager);
        InstagramAccount account = fixture(manager.user());
        MetaGateway.Grant original = stubGrant(account);
        when(gateway.exchangeCode(anyString())).thenReturn(new MetaGateway.Grant(original.accessToken(),
                Instant.now().minus(2, ChronoUnit.DAYS), original.expiresAt(), SCOPES));
        connect(account, session);
        byte[] previousCiphertext = ciphertext(account);
        String refreshedToken = "synthetic-" + UUID.randomUUID();
        when(gateway.refresh(original.accessToken())).thenReturn(new MetaGateway.Grant(refreshedToken,
                Instant.now(), Instant.now().plus(60, ChronoUnit.DAYS), Set.of()));
        MetaGateway.Identity identity = gateway.identity(original.accessToken());
        when(gateway.identity(refreshedToken)).thenReturn(identity);

        MvcResult refreshed = mvc.perform(write(post(connection(account) + "/refresh"), session, Map.of()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CONNECTED"))
                .andExpect(jsonPath("$.username").value(account.getUsername()))
                .andExpect(jsonPath("$.canRefresh").value(false)).andReturn();
        assertFalse(Arrays.equals(previousCiphertext, ciphertext(account)));
        assertPrivateValuesAbsent(refreshed, original.accessToken(), refreshedToken, TEST_KEY);
        assertAuditOmits(account, original.accessToken(), refreshedToken, TEST_KEY);
        verify(gateway).refresh(original.accessToken());
    }

    @Test
    void oldRefreshCannotOverwriteAnAuthorizationCreatedAfterDisconnecting() throws Exception {
        Person manager = person(Role.MANAGEMENT);
        MockHttpSession session = login(manager);
        MockHttpSession anotherManager = login(person(Role.MANAGEMENT));
        InstagramAccount account = fixture(manager.user());
        MetaGateway.Grant original = stubGrant(account);
        MetaGateway.Identity identity = gateway.identity(original.accessToken());
        when(gateway.exchangeCode(anyString())).thenReturn(new MetaGateway.Grant(original.accessToken(),
                Instant.now().minus(2, ChronoUnit.DAYS), original.expiresAt(), SCOPES));
        connect(account, session);

        String newAuthorizationToken = "synthetic-" + UUID.randomUUID();
        String outdatedRefreshToken = "synthetic-" + UUID.randomUUID();
        when(gateway.exchangeCode(anyString())).thenReturn(new MetaGateway.Grant(newAuthorizationToken,
                Instant.now(), Instant.now().plus(60, ChronoUnit.DAYS), SCOPES));
        when(gateway.identity(newAuthorizationToken)).thenReturn(identity);
        when(gateway.identity(outdatedRefreshToken)).thenReturn(identity);
        AtomicBoolean reconnected = new AtomicBoolean();
        when(gateway.refresh(original.accessToken())).thenAnswer(invocation -> {
            onAnotherRequestThread(() -> {
                mvc.perform(origin(delete(connection(account))).session(anotherManager).with(csrf()))
                        .andExpect(status().isNoContent());
                long version = jdbc.queryForObject("SELECT version FROM instagram_accounts WHERE id=?",
                        Long.class, account.getId());
                String newState = authorize(account, anotherManager, version);
                callback(anotherManager, newState).andExpect(status().isSeeOther())
                        .andExpect(redirectedUrl(result("connected")));
                reconnected.set(true);
                return null;
            });
            return new MetaGateway.Grant(outdatedRefreshToken,
                    Instant.now(), Instant.now().plus(60, ChronoUnit.DAYS), Set.of());
        });

        mvc.perform(write(post(connection(account) + "/refresh"), session, Map.of()))
                .andExpect(status().isConflict());
        assertTrue(reconnected.get(), "A nova autorização deve ter concluído durante a renovação anterior.");
        mvc.perform(get(connection(account)).session(session)).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CONNECTED"));
        String storedToken = vault.decrypt(account.getId(), identity.userId(), ciphertext(account));
        assertTrue(newAuthorizationToken.equals(storedToken), "A autorização mais recente deve prevalecer.");
        assertFalse(outdatedRefreshToken.equals(storedToken), "A renovação antiga não pode substituir uma nova autorização.");
    }

    @Test
    void revokedTokenCannotRemainConnectedAfterARefreshAttempt() throws Exception {
        Person manager = person(Role.MANAGEMENT);
        MockHttpSession session = login(manager);
        InstagramAccount account = fixture(manager.user());
        MetaGateway.Grant grant = stubGrant(account);
        when(gateway.exchangeCode(anyString())).thenReturn(new MetaGateway.Grant(grant.accessToken(),
                Instant.now().minus(2, ChronoUnit.DAYS), grant.expiresAt(), SCOPES));
        connect(account, session);
        when(gateway.refresh(grant.accessToken())).thenThrow(
                new MetaGatewayException(MetaGatewayException.Reason.AUTHORIZATION));
        mvc.perform(write(post(connection(account) + "/refresh"), session, Map.of()))
                .andExpect(status().is4xxClientError());
        mvc.perform(get(connection(account)).session(session)).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REAUTH_REQUIRED"));
        assertNull(ciphertext(account));
    }

    @Test
    void providerFailureConsumesTheStateWithoutDisclosingTheCode() throws Exception {
        Person manager = person(Role.MANAGEMENT);
        MockHttpSession session = login(manager);
        InstagramAccount account = fixture(manager.user());
        when(gateway.exchangeCode(anyString())).thenThrow(
                new MetaGatewayException(MetaGatewayException.Reason.UNAVAILABLE));
        String state = authorize(account, session);
        String code = UUID.randomUUID().toString();
        MvcResult failed = mvc.perform(origin(get(CALLBACK)).session(session).param("state", state).param("code", code))
                .andExpect(status().isSeeOther()).andExpect(redirectedUrl(result("failed"))).andReturn();
        assertPrivateValuesAbsent(failed, code, state, SYNTHETIC_APP_SECRET);
        callback(session, state).andExpect(status().isSeeOther())
                .andExpect(redirectedUrl(result("failed")));
        verify(gateway, times(1)).exchangeCode(anyString());
        assertEquals(0, connectionCount(account));
    }

    private MetaGateway.Grant stubGrant(InstagramAccount account) {
        String token = "synthetic-" + UUID.randomUUID();
        MetaGateway.Grant grant = new MetaGateway.Grant(token, Instant.now(),
                Instant.now().plus(60, ChronoUnit.DAYS), SCOPES);
        when(gateway.exchangeCode(anyString())).thenReturn(grant);
        when(gateway.identity(token)).thenReturn(new MetaGateway.Identity(instagramId(),
                account.getUsername(), "BUSINESS"));
        return grant;
    }

    private String authorize(InstagramAccount account, MockHttpSession session) throws Exception {
        return authorize(account, session, account.getVersion());
    }

    private String authorize(InstagramAccount account, MockHttpSession session, long version) throws Exception {
        MvcResult result = mvc.perform(write(post(connection(account) + "/authorize"), session,
                        Map.of("version", version)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.expiresAt").isNotEmpty()).andReturn();
        URI url = URI.create(tree(result).path("authorizationUrl").asText());
        assertEquals("https", url.getScheme());
        assertEquals("www.instagram.com", url.getHost());
        assertEquals("/oauth/authorize", url.getPath());
        return Arrays.stream(url.getRawQuery().split("&"))
                .map(parameter -> parameter.split("=", 2))
                .filter(pair -> pair[0].equals("state"))
                .map(pair -> URLDecoder.decode(pair[1], StandardCharsets.UTF_8))
                .findFirst().orElseThrow();
    }

    private org.springframework.test.web.servlet.ResultActions callback(MockHttpSession session, String state) throws Exception {
        return mvc.perform(origin(get(CALLBACK)).session(session)
                .param("state", state).param("code", UUID.randomUUID().toString()));
    }

    private void connect(InstagramAccount account, MockHttpSession session) throws Exception {
        callback(session, authorize(account, session)).andExpect(status().isSeeOther())
                .andExpect(redirectedUrl(result("connected")));
    }

    private void failedCallback(InstagramAccount account, MockHttpSession session) throws Exception {
        callback(session, authorize(account, session)).andExpect(status().isSeeOther())
                .andExpect(redirectedUrl(result("failed")));
    }

    private Person person(Role role) {
        String suffix = UUID.randomUUID().toString().replace("-", "");
        String password = UUID.randomUUID().toString();
        User user = users.saveAndFlush(new User("Pessoa " + suffix, "meta_" + suffix,
                suffix + "@example.invalid", role, encoder.encode(password)));
        return new Person(user, password);
    }

    private MockHttpSession login(Person person) throws Exception {
        MvcResult result = mvc.perform(post("/api/auth/login").with(csrf()).with(request -> {
            int number = SEQUENCE.incrementAndGet();
            request.setRemoteAddr("198.19." + number / 250 + "." + (number % 250 + 1));
            return request;
        }).param("username", person.user().getUsername()).param("password", person.password()))
                .andExpect(status().isNoContent()).andReturn();
        MockHttpSession session = (MockHttpSession) result.getRequest().getSession(false);
        assertNotNull(session);
        return session;
    }

    private InstagramAccount fixture(User registrant) {
        return fixture(registrant, handle(), InstagramAccountType.COURSE);
    }

    private InstagramAccount fixture(User registrant, String username, InstagramAccountType type) {
        Course course = type == InstagramAccountType.COURSE
                ? courses.saveAndFlush(new Course("Curso Meta " + UUID.randomUUID())) : null;
        InstagramAccount account = accounts.saveAndFlush(new InstagramAccount(type,
                course, username, "Perfil de teste", registrant));
        fixtureIds.add(account.getId());
        return account;
    }

    private void restrictConnectionsToTheLinuxRehearsal() {
        // The profile/allowlist configuration itself is exercised in RealPublishingSettingsTest.
        // Keep this context on its isolated test datasource and exercise the actual OAuth transactions.
        doReturn(true).when(realPublishing).connectionScopeRestricted();
        doReturn(false).when(realPublishing).allowedUsername(anyString());
        for (String username : InstagramTestScope.USERNAMES) {
            doReturn(true).when(realPublishing).allowedUsername(username);
        }
    }

    private String handle() { return "meta_" + UUID.randomUUID().toString().replace("-", ""); }
    private String instagramId() { return Long.toString(17841400000000000L + SEQUENCE.incrementAndGet()); }
    private String connection(InstagramAccount account) { return "/api/instagram-accounts/" + account.getId() + "/connection"; }
    private String result(String status) { return REDIRECT + status + "#/profiles"; }

    private MockHttpServletRequestBuilder origin(MockHttpServletRequestBuilder builder) {
        return builder.secure(true).with(request -> {
            request.setScheme("https");
            request.setServerName("mkoperation.example");
            request.setServerPort(443);
            return request;
        });
    }

    private MockHttpServletRequestBuilder wrongOrigin(MockHttpServletRequestBuilder builder, String difference) {
        return origin(builder).with(request -> {
            switch (difference) {
                case "http" -> { request.setScheme("http"); request.setSecure(false); }
                case "host" -> request.setServerName("another.example");
                case "port" -> request.setServerPort(8443);
                default -> throw new IllegalArgumentException("Origem de teste desconhecida.");
            }
            return request;
        });
    }

    private <T> T onAnotherRequestThread(Callable<T> request) throws Exception {
        ExecutorService executor = Executors.newSingleThreadExecutor();
        try {
            return executor.submit(request).get(10, TimeUnit.SECONDS);
        } finally {
            executor.shutdownNow();
            executor.awaitTermination(2, TimeUnit.SECONDS);
        }
    }

    private MockHttpServletRequestBuilder write(MockHttpServletRequestBuilder builder, MockHttpSession session, Object body) {
        return origin(builder).session(session).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(body));
    }

    private JsonNode tree(MvcResult result) throws Exception { return json.readTree(result.getResponse().getContentAsString()); }

    private int connectionCount(InstagramAccount account) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM instagram_connections WHERE account_id=?", Integer.class, account.getId());
    }

    private int stateCount(InstagramAccount account) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM instagram_oauth_states WHERE account_id=?", Integer.class, account.getId());
    }

    private byte[] ciphertext(InstagramAccount account) {
        return jdbc.queryForObject("SELECT token_ciphertext FROM instagram_connections WHERE account_id=?", byte[].class, account.getId());
    }

    private void assertPrivateValuesAbsent(MvcResult result, String... values) throws Exception {
        String response = result.getResponse().getContentAsString() + result.getResponse().getHeader("Location");
        for (String value : values) { assertFalse(response.contains(value), "A resposta deve omitir credenciais e dados do callback."); }
    }

    private void assertAuditOmits(InstagramAccount account, String... values) {
        List<String> details = jdbc.queryForList("SELECT details FROM audit_logs WHERE resource_id=?", String.class, account.getId());
        assertFalse(details.isEmpty(), "A conexão deve ser auditada.");
        for (String entry : details) {
            for (String value : values) { assertFalse(entry.contains(value), "A auditoria deve omitir credenciais e valores do callback."); }
        }
    }

    private static String randomKey() {
        byte[] bytes = new byte[32];
        new SecureRandom().nextBytes(bytes);
        return Base64.getEncoder().encodeToString(bytes);
    }

    private record Person(User user, String password) { }
}
