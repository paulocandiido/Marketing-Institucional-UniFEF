package com.mkservice.mkoperation;

import com.mkservice.mkoperation.domain.Course;
import com.mkservice.mkoperation.domain.InstagramAccount;
import com.mkservice.mkoperation.domain.InstagramAccountType;
import com.mkservice.mkoperation.domain.Role;
import com.mkservice.mkoperation.domain.User;
import com.mkservice.mkoperation.domain.UserCourse;
import com.mkservice.mkoperation.repository.CourseRepository;
import com.mkservice.mkoperation.repository.InstagramAccountRepository;
import com.mkservice.mkoperation.repository.UserCourseRepository;
import com.mkservice.mkoperation.repository.UserRepository;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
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
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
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
class InstagramAccountIntegrationTests {
    private static final String BASE = "/api/instagram-accounts";
    private static final AtomicInteger CLIENT_SEQUENCE = new AtomicInteger();
    @Autowired private MockMvc mvc;
    @Autowired private UserRepository users;
    @Autowired private CourseRepository courses;
    @Autowired private UserCourseRepository assignments;
    @Autowired private InstagramAccountRepository accounts;
    @Autowired private PasswordEncoder encoder;
    @Autowired private JdbcTemplate jdbc;
    private final JsonMapper json = JsonMapper.builder().build();

    @BeforeEach
    void clearOnlyAccountFixturesInTheIsolatedTestDatabase() {
        accounts.deleteAllInBatch();
    }

    @Test
    void authenticationAndCsrfAreRequired() throws Exception {
        mvc.perform(get(BASE)).andExpect(status().isUnauthorized());
        MockHttpSession management = login(person(Role.MANAGEMENT));
        mvc.perform(post(BASE).session(management).contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(request(InstagramAccountType.COURSE, course().getId()))))
                .andExpect(status().isForbidden());
        assertEquals(0, accounts.count());
    }

    @Test
    void coordinatorCannotRegisterAnyProfileEvenForTheirAssignedCourse() throws Exception {
        Person coordinator = person(Role.COORDINATION);
        Course own = course();
        Course other = course();
        assignments.saveAndFlush(new UserCourse(coordinator.user(), own));
        MockHttpSession session = login(coordinator);
        Map<String, Object> input = request(InstagramAccountType.COURSE, own.getId());
        input.put("username", "CURSO.PERFIL");
        input.put("connectionStatus", "CONNECTED");
        MvcResult rejected = mvc.perform(write(post(BASE), session, input))
                .andExpect(status().isForbidden()).andReturn();
        assertRegistryResponseHasNoCredentials(rejected);
        mvc.perform(write(post(BASE), session, request(InstagramAccountType.COURSE, other.getId())))
                .andExpect(status().isForbidden());
        mvc.perform(write(post(BASE), session, request(InstagramAccountType.INSTITUTIONAL, null)))
                .andExpect(status().isForbidden());
        assertEquals(0, accounts.count());
    }

    @Test
    void managementRegistersCourseMetadataWithoutConnectingTheProfile() throws Exception {
        MockHttpSession session = login(person(Role.MANAGEMENT));
        Course course = course();
        Map<String, Object> input = request(InstagramAccountType.COURSE, course.getId());
        input.put("username", "CURSO.PERFIL");
        input.put("connectionStatus", "CONNECTED");
        MvcResult created = mvc.perform(write(post(BASE), session, input))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.username").value("curso.perfil"))
                .andExpect(jsonPath("$.courseId").value(course.getId().toString()))
                .andExpect(jsonPath("$.connectionStatus").value("NOT_CONNECTED"))
                .andExpect(jsonPath("$.version").value(0)).andReturn();
        assertRegistryResponseHasNoCredentials(created);
    }

    @Test
    void managementRegistersTheOfficialProfileWithoutACourseAndPreventsDuplicates() throws Exception {
        MockHttpSession session = login(person(Role.MANAGEMENT));
        Map<String, Object> official = request(InstagramAccountType.INSTITUTIONAL, null);
        mvc.perform(write(post(BASE), session, official)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.type").value("INSTITUTIONAL"))
                .andExpect(jsonPath("$.connectionStatus").value("NOT_CONNECTED"));
        mvc.perform(write(post(BASE), session, request(InstagramAccountType.INSTITUTIONAL, null)))
                .andExpect(status().isConflict());
        Map<String, Object> duplicateHandle = request(InstagramAccountType.COURSE, course().getId());
        duplicateHandle.put("username", official.get("username").toString().toUpperCase(java.util.Locale.ROOT));
        mvc.perform(write(post(BASE), session, duplicateHandle)).andExpect(status().isConflict());
        assertEquals(1, accounts.count());
    }

    @Test
    void accountTypeAndCourseMustAgreeAndInputIsValidated() throws Exception {
        MockHttpSession session = login(person(Role.MANAGEMENT));
        mvc.perform(write(post(BASE), session, request(InstagramAccountType.COURSE, null)))
                .andExpect(status().isBadRequest());
        mvc.perform(write(post(BASE), session, request(InstagramAccountType.INSTITUTIONAL, course().getId())))
                .andExpect(status().isBadRequest());
        mvc.perform(write(post(BASE), session, request(InstagramAccountType.COURSE, UUID.randomUUID())))
                .andExpect(status().isNotFound());
        Map<String, Object> invalid = request(InstagramAccountType.COURSE, course().getId());
        invalid.put("username", "https://example.invalid");
        mvc.perform(write(post(BASE), session, invalid)).andExpect(status().isBadRequest());
        assertEquals(0, accounts.count());
    }

    @Test
    void coordinatorCanListAndOpenOnlyLinkedActiveCoursesAndCannotEditOtherProfiles() throws Exception {
        Person manager = person(Role.MANAGEMENT);
        Person coordinator = person(Role.COORDINATION);
        Course own = course();
        Course other = course();
        assignments.saveAndFlush(new UserCourse(coordinator.user(), own));
        InstagramAccount visible = fixture(manager.user(), own);
        InstagramAccount hidden = fixture(manager.user(), other);
        InstagramAccount official = accounts.saveAndFlush(new InstagramAccount(
                InstagramAccountType.INSTITUTIONAL, null, handle(), "Institucional", manager.user()));
        MockHttpSession session = login(coordinator);
        mvc.perform(get(BASE).session(session)).andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(1))
                .andExpect(jsonPath("$.content[0].id").value(visible.getId().toString()));
        mvc.perform(get(BASE + "/{id}", visible.getId()).session(session)).andExpect(status().isOk());
        mvc.perform(write(put(BASE + "/{id}", visible.getId()), session,
                Map.of("username", handle(), "displayName", "Alterado", "version", 0)))
                .andExpect(status().isForbidden());
        mvc.perform(write(patch(BASE + "/{id}/status", visible.getId()), session,
                Map.of("active", false, "version", 0))).andExpect(status().isForbidden());
        InstagramAccount unchanged = accounts.findById(visible.getId()).orElseThrow();
        assertEquals(visible.getUsername(), unchanged.getUsername());
        assertEquals(0L, unchanged.getVersion());
        org.junit.jupiter.api.Assertions.assertTrue(unchanged.isActive());
        for (InstagramAccount inaccessible : List.of(hidden, official)) {
            mvc.perform(get(BASE + "/{id}", inaccessible.getId()).session(session)).andExpect(status().isForbidden());
            mvc.perform(write(put(BASE + "/{id}", inaccessible.getId()), session,
                    Map.of("username", handle(), "displayName", "Alterado", "version", 0)))
                    .andExpect(status().isForbidden());
            mvc.perform(write(patch(BASE + "/{id}/status", inaccessible.getId()), session,
                    Map.of("active", false, "version", 0))).andExpect(status().isForbidden());
        }
        assertEquals(hidden.getUsername(), accounts.findById(hidden.getId()).orElseThrow().getUsername());
    }

    @Test
    void marketingCanReadAndRegisterButCannotUpdateOrDeactivateExistingProfiles() throws Exception {
        Person manager = person(Role.MANAGEMENT);
        InstagramAccount account = fixture(manager.user(), course());
        MockHttpSession session = login(person(Role.MARKETING));
        mvc.perform(get(BASE).session(session)).andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(1));
        mvc.perform(get(BASE + "/{id}", account.getId()).session(session)).andExpect(status().isOk());
        mvc.perform(write(post(BASE), session, request(InstagramAccountType.COURSE, account.getCourse().getId())))
                .andExpect(status().isCreated());
        mvc.perform(write(put(BASE + "/{id}", account.getId()), session,
                Map.of("username", handle(), "displayName", "Alterado", "version", 0)))
                .andExpect(status().isForbidden());
        mvc.perform(write(patch(BASE + "/{id}/status", account.getId()), session,
                Map.of("active", false, "version", 0))).andExpect(status().isForbidden());
    }

    @Test
    void marketingRegistersCourseMetadataWithItsOwnAuditWithoutGainingPublishingPermission() throws Exception {
        Person marketing = person(Role.MARKETING);
        MockHttpSession session = login(marketing);
        Course course = course();
        Map<String, Object> input = request(InstagramAccountType.COURSE, course.getId());
        input.put("username", "CURSO.PERFIL");
        input.put("connectionStatus", "CONNECTED");
        input.put("registeredBy", UUID.randomUUID().toString());
        input.put("canPublish", true);
        MvcResult created = mvc.perform(write(post(BASE), session, input))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.username").value("curso.perfil"))
                .andExpect(jsonPath("$.courseId").value(course.getId().toString()))
                .andExpect(jsonPath("$.connectionStatus").value("NOT_CONNECTED"))
                .andExpect(jsonPath("$.version").value(0)).andReturn();
        UUID id = UUID.fromString(tree(created).path("id").asText());
        assertEquals(marketing.user().getId(), jdbc.queryForObject(
                "SELECT registered_by FROM access_test.instagram_accounts WHERE id=?", UUID.class, id));
        assertEquals(marketing.user().getId(), jdbc.queryForObject(
                "SELECT actor_id FROM access_test.audit_logs WHERE resource_id=? AND action='INSTAGRAM_ACCOUNT_REGISTERED'", UUID.class, id));
        assertFalse(users.findById(marketing.user().getId()).orElseThrow().canPublish());
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM access_test.instagram_connections WHERE account_id=?", Integer.class, id));
        assertRegistryResponseHasNoCredentials(created);
    }

    @Test
    void marketingCanRegisterTheOfficialProfileAndCannotDuplicateItOrAHandle() throws Exception {
        MockHttpSession session = login(person(Role.MARKETING));
        Map<String, Object> official = request(InstagramAccountType.INSTITUTIONAL, null);
        mvc.perform(write(post(BASE), session, official)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.type").value("INSTITUTIONAL"))
                .andExpect(jsonPath("$.connectionStatus").value("NOT_CONNECTED"));
        mvc.perform(write(post(BASE), session, request(InstagramAccountType.INSTITUTIONAL, null)))
                .andExpect(status().isConflict());
        Map<String, Object> duplicateHandle = request(InstagramAccountType.COURSE, course().getId());
        duplicateHandle.put("username", official.get("username").toString().toUpperCase(java.util.Locale.ROOT));
        mvc.perform(write(post(BASE), session, duplicateHandle)).andExpect(status().isConflict());
        assertEquals(1, accounts.count());
    }

    @Test
    void registeringAProfileDoesNotGiveMarketingPermissionToEditOrDeactivateIt() throws Exception {
        MockHttpSession session = login(person(Role.MARKETING));
        Map<String, Object> input = request(InstagramAccountType.COURSE, course().getId());
        MvcResult created = mvc.perform(write(post(BASE), session, input))
                .andExpect(status().isCreated()).andReturn();
        UUID id = UUID.fromString(tree(created).path("id").asText());
        mvc.perform(write(put(BASE + "/{id}", id), session,
                Map.of("username", handle(), "displayName", "Alterado", "version", 0)))
                .andExpect(status().isForbidden());
        mvc.perform(write(patch(BASE + "/{id}/status", id), session,
                Map.of("active", false, "version", 0))).andExpect(status().isForbidden());
        InstagramAccount unchanged = accounts.findById(id).orElseThrow();
        assertEquals(input.get("username"), unchanged.getUsername());
        assertEquals(input.get("displayName"), unchanged.getDisplayName());
        assertEquals(0L, unchanged.getVersion());
        org.junit.jupiter.api.Assertions.assertTrue(unchanged.isActive());
        assertEquals(1, jdbc.queryForObject(
                "SELECT count(*) FROM access_test.audit_logs WHERE resource_id=?", Integer.class, id));
    }

    @Test
    void marketingCreationStillRequiresCsrfValidMetadataAndAnExistingActiveCourse() throws Exception {
        MockHttpSession session = login(person(Role.MARKETING));
        Course inactive = course();
        inactive.deactivate();
        courses.saveAndFlush(inactive);
        mvc.perform(post(BASE).session(session).contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(request(InstagramAccountType.COURSE, course().getId()))))
                .andExpect(status().isForbidden());
        mvc.perform(write(post(BASE), session, request(InstagramAccountType.COURSE, inactive.getId())))
                .andExpect(status().isBadRequest());
        mvc.perform(write(post(BASE), session, request(InstagramAccountType.COURSE, UUID.randomUUID())))
                .andExpect(status().isNotFound());
        mvc.perform(write(post(BASE), session, request(InstagramAccountType.COURSE, null)))
                .andExpect(status().isBadRequest());
        mvc.perform(write(post(BASE), session, request(InstagramAccountType.INSTITUTIONAL, course().getId())))
                .andExpect(status().isBadRequest());
        Map<String, Object> invalid = request(InstagramAccountType.COURSE, course().getId());
        invalid.put("username", "https://example.invalid");
        mvc.perform(write(post(BASE), session, invalid)).andExpect(status().isBadRequest());
        assertEquals(0, accounts.count());
    }

    @Test
    void updatesUseTheVersionAndCannotChangeTheAccountTypeOrCourse() throws Exception {
        Person manager = person(Role.MANAGEMENT);
        Course own = course();
        InstagramAccount account = fixture(manager.user(), own);
        MockHttpSession session = login(manager);
        Map<String, Object> update = new HashMap<>(Map.of("username", handle(), "displayName", "Novo nome", "version", 0));
        update.put("type", "INSTITUTIONAL");
        update.put("courseId", UUID.randomUUID().toString());
        mvc.perform(write(put(BASE + "/{id}", account.getId()), session, update))
                .andExpect(status().isOk()).andExpect(jsonPath("$.version").value(1))
                .andExpect(jsonPath("$.type").value("COURSE"))
                .andExpect(jsonPath("$.courseId").value(own.getId().toString()));
        mvc.perform(write(put(BASE + "/{id}", account.getId()), session, update))
                .andExpect(status().isConflict());
        mvc.perform(write(patch(BASE + "/{id}/status", account.getId()), session,
                Map.of("active", false, "version", 0))).andExpect(status().isConflict());
        mvc.perform(write(patch(BASE + "/{id}/status", account.getId()), session,
                Map.of("active", false, "version", 1))).andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(false))
                .andExpect(jsonPath("$.version").value(2))
                .andExpect(jsonPath("$.connectionStatus").value("NOT_CONNECTED"));
    }

    @Test
    void removingACourseAssignmentTakesEffectInTheExistingSession() throws Exception {
        Person coordinator = person(Role.COORDINATION);
        Course own = course();
        assignments.saveAndFlush(new UserCourse(coordinator.user(), own));
        InstagramAccount account = fixture(coordinator.user(), own);
        MockHttpSession session = login(coordinator);
        mvc.perform(get(BASE + "/{id}", account.getId()).session(session)).andExpect(status().isOk());
        MockHttpSession management = login(person(Role.MANAGEMENT));
        mvc.perform(write(put("/api/users/{id}/courses", coordinator.user().getId()), management,
                Map.of("courseIds", List.of()))).andExpect(status().isOk());
        mvc.perform(get(BASE).session(session)).andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(0));
        mvc.perform(get(BASE + "/{id}", account.getId()).session(session)).andExpect(status().isForbidden());
        mvc.perform(write(patch(BASE + "/{id}/status", account.getId()), session,
                Map.of("active", false, "version", 0))).andExpect(status().isForbidden());
    }

    @Test
    void inactiveCoursesAreNotAvailableToTheirCoordinators() throws Exception {
        Person coordinator = person(Role.COORDINATION);
        Course inactive = course();
        assignments.saveAndFlush(new UserCourse(coordinator.user(), inactive));
        InstagramAccount account = fixture(coordinator.user(), inactive);
        inactive.deactivate();
        courses.saveAndFlush(inactive);
        MockHttpSession session = login(coordinator);
        mvc.perform(get(BASE).session(session)).andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(0));
        mvc.perform(get(BASE + "/{id}", account.getId()).session(session)).andExpect(status().isForbidden());
        mvc.perform(write(post(BASE), session, request(InstagramAccountType.COURSE, inactive.getId())))
                .andExpect(status().isForbidden());
        mvc.perform(write(post(BASE), login(person(Role.MANAGEMENT)), request(InstagramAccountType.COURSE, inactive.getId())))
                .andExpect(status().isBadRequest());
    }

    @Test
    void accountChangesAreAuditedAndRepeatedStatusDoesNotDuplicateTheAudit() throws Exception {
        Person manager = person(Role.MANAGEMENT);
        MockHttpSession session = login(manager);
        MvcResult created = mvc.perform(write(post(BASE), session, request(InstagramAccountType.COURSE, course().getId())))
                .andExpect(status().isCreated()).andReturn();
        UUID id = UUID.fromString(tree(created).path("id").asText());
        mvc.perform(write(put(BASE + "/{id}", id), session,
                Map.of("username", handle(), "displayName", "Atualizado", "version", 0)))
                .andExpect(status().isOk());
        mvc.perform(write(patch(BASE + "/{id}/status", id), session, Map.of("active", false, "version", 1)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.version").value(2));
        mvc.perform(write(patch(BASE + "/{id}/status", id), session, Map.of("active", false, "version", 2)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.version").value(2));
        List<Map<String, Object>> entries = jdbc.queryForList(
                "SELECT actor_id, action, details FROM access_test.audit_logs WHERE resource_type='INSTAGRAM_ACCOUNT' AND resource_id=?", id);
        assertEquals(3, entries.size());
        assertEquals(Set.of("INSTAGRAM_ACCOUNT_REGISTERED", "INSTAGRAM_ACCOUNT_UPDATED", "INSTAGRAM_ACCOUNT_STATUS_CHANGED"),
                entries.stream().map(row -> row.get("action")).collect(java.util.stream.Collectors.toSet()));
        for (Map<String, Object> entry : entries) {
            assertEquals(manager.user().getId(), entry.get("actor_id"));
            String details = entry.get("details").toString();
            assertFalse(details.contains(manager.password()), "A auditoria não deve conter a senha");
            assertFalse(details.contains(manager.user().getPasswordHash()), "A auditoria não deve conter o hash");
        }
    }

    @Test
    void registryRejectsUnsafeSortAndAccessAfterRevocation() throws Exception {
        Person target = person(Role.MARKETING);
        MockHttpSession session = login(target);
        mvc.perform(get(BASE).session(session).param("sort", "registeredBy.passwordHash"))
                .andExpect(status().isBadRequest());
        MockHttpSession management = login(person(Role.MANAGEMENT));
        mvc.perform(write(patch("/api/users/{id}/status", target.user().getId()), management, Map.of("active", false)))
                .andExpect(status().isOk());
        mvc.perform(get(BASE).session(session)).andExpect(status().isUnauthorized());
        mvc.perform(write(post(BASE), session, request(InstagramAccountType.COURSE, course().getId())))
                .andExpect(status().isUnauthorized());
        assertEquals(0, accounts.count());
    }

    private Person person(Role role) {
        String suffix = UUID.randomUUID().toString().replace("-", "");
        String password = UUID.randomUUID().toString();
        User user = users.saveAndFlush(new User("Pessoa " + suffix, "user_" + suffix,
                suffix + "@example.invalid", role, encoder.encode(password)));
        return new Person(user, password);
    }
    private MockHttpSession login(Person person) throws Exception {
        MvcResult result = mvc.perform(post("/api/auth/login").with(csrf()).with(request -> {
            int sequence = CLIENT_SEQUENCE.incrementAndGet();
            request.setRemoteAddr("198.51." + sequence / 250 + "." + (sequence % 250 + 1));
            return request;
        }).param("username", person.user().getUsername()).param("password", person.password()))
                .andExpect(status().isNoContent()).andReturn();
        MockHttpSession session = (MockHttpSession) result.getRequest().getSession(false);
        assertNotNull(session);
        return session;
    }
    private Course course() { return courses.saveAndFlush(new Course("Curso " + UUID.randomUUID())); }
    private InstagramAccount fixture(User registrant, Course course) {
        return accounts.saveAndFlush(new InstagramAccount(InstagramAccountType.COURSE, course, handle(), "Perfil", registrant));
    }
    private String handle() { return "perfil_" + UUID.randomUUID().toString().replace("-", ""); }
    private Map<String, Object> request(InstagramAccountType type, UUID courseId) {
        Map<String, Object> body = new HashMap<>();
        body.put("type", type.name());
        body.put("username", handle());
        body.put("displayName", "Perfil de teste");
        if (courseId != null) { body.put("courseId", courseId.toString()); }
        return body;
    }
    private MockHttpServletRequestBuilder write(MockHttpServletRequestBuilder builder, MockHttpSession session, Object body) {
        return builder.session(session).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
    }
    private JsonNode tree(MvcResult result) throws Exception { return json.readTree(result.getResponse().getContentAsString()); }
    private void assertRegistryResponseHasNoCredentials(MvcResult result) throws Exception {
        JsonNode body = tree(result);
        assertFalse(body.has("password"));
        assertFalse(body.has("passwordHash"));
        assertFalse(body.has("token"));
        assertFalse(body.has("accessToken"));
        assertFalse(body.has("registeredBy"));
    }
    private record Person(User user, String password) { }
}
