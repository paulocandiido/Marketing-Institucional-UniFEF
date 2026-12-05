package com.mkservice.mkoperation.service;

import com.mkservice.mkoperation.domain.AuditLog;
import com.mkservice.mkoperation.domain.Role;
import com.mkservice.mkoperation.domain.User;
import com.mkservice.mkoperation.dto.CreateUserRequest;
import com.mkservice.mkoperation.repository.AuditLogRepository;
import com.mkservice.mkoperation.repository.CourseRepository;
import com.mkservice.mkoperation.repository.UserCourseRepository;
import com.mkservice.mkoperation.repository.UserRepository;
import com.mkservice.mkoperation.security.CurrentActor;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.core.env.Environment;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.never;

@ExtendWith(MockitoExtension.class)
class AccessServiceTest {

    @Mock private UserRepository users;
    @Mock private CourseRepository courses;
    @Mock private UserCourseRepository userCourses;
    @Mock private AuditLogRepository auditLogs;
    @Mock private CurrentActor currentActor;
    @Mock private PasswordEncoder passwordEncoder;
    @Mock private ApplicationEventPublisher events;
    @Mock private Environment environment;
    @InjectMocks private AccessService access;

    @Test
    void defaultDirectoryConfigurationIsLoadedAndFiltersTheApprovedOwnerAtTheRepository() {
        when(currentActor.requireManagement()).thenReturn(user(Role.MANAGEMENT));
        when(users.findTeamDirectory(any(),any(),any())).thenReturn(org.springframework.data.domain.Page.empty());
        try(var context=new org.springframework.context.annotation.AnnotationConfigApplicationContext()){
            context.registerBean(UserRepository.class,()->users);
            context.registerBean(CourseRepository.class,()->courses);
            context.registerBean(UserCourseRepository.class,()->userCourses);
            context.registerBean(AuditLogRepository.class,()->auditLogs);
            context.registerBean(CurrentActor.class,()->currentActor);
            context.registerBean(PasswordEncoder.class,()->passwordEncoder);
            context.register(AccessService.class);
            context.refresh();
            assertThat(context.getEnvironment().getProperty("mkoperation.directory.technical-usernames"))
                    .isEqualTo("paulo.candido");
            context.getBean(AccessService.class).listUsers(org.springframework.data.domain.Pageable.unpaged());
        }
        verify(users).findTeamDirectory(org.mockito.ArgumentMatchers.eq(Role.MANAGEMENT),
                org.mockito.ArgumentMatchers.eq(java.util.Set.of("paulo.candido")),any());
        verify(users,never()).findAll(any(org.springframework.data.domain.Pageable.class));
    }

    @Test
    void administrativeAccessIsCheckedBeforeReadingOrWritingUserData() {
        when(currentActor.requireManagement()).thenThrow(
                new ResponseStatusException(HttpStatus.FORBIDDEN, "Acesso restrito à Direção."));

        assertThatExceptionOfType(ResponseStatusException.class)
                .isThrownBy(() -> access.createUser(createRequest()))
                .satisfies(error -> assertThat(error.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN));

        assertThatExceptionOfType(ResponseStatusException.class)
                .isThrownBy(() -> access.changePublishingPermissions(UUID.randomUUID(),true,false))
                .satisfies(error -> assertThat(error.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN));
        assertThatExceptionOfType(ResponseStatusException.class)
                .isThrownBy(() -> access.marketingMembers(org.springframework.data.domain.Pageable.unpaged()))
                .satisfies(error -> assertThat(error.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN));

        verifyNoInteractions(users, courses, userCourses, auditLogs, passwordEncoder, events);
    }

    @Test
    void duplicateUsernameIsRejectedBeforeEncodingOrWriting() {
        CreateUserRequest request = createRequest();
        when(currentActor.requireManagement()).thenReturn(user(Role.MANAGEMENT));
        when(users.existsByUsername(request.getUsername())).thenReturn(true);

        assertThatExceptionOfType(ResponseStatusException.class)
                .isThrownBy(() -> access.createUser(request))
                .satisfies(error -> assertThat(error.getStatusCode()).isEqualTo(HttpStatus.CONFLICT));

        verifyNoInteractions(courses, userCourses, auditLogs, passwordEncoder, events);
        verify(users, never()).save(any(User.class));
    }

    @Test
    void duplicateEmailIsRejectedBeforeEncodingOrWriting() {
        CreateUserRequest request = createRequest();
        when(currentActor.requireManagement()).thenReturn(user(Role.MANAGEMENT));
        when(users.existsByEmailIgnoreCase(request.getEmail())).thenReturn(true);

        assertThatExceptionOfType(ResponseStatusException.class)
                .isThrownBy(() -> access.createUser(request))
                .satisfies(error -> assertThat(error.getStatusCode()).isEqualTo(HttpStatus.CONFLICT));

        verifyNoInteractions(courses, userCourses, auditLogs, passwordEncoder, events);
        verify(users, never()).save(any(User.class));
    }

    @Test
    void creatingUserStoresEncodedPasswordAndAuditsWithoutIncludingIt() {
        User manager = user(Role.MANAGEMENT);
        CreateUserRequest request = createRequest();
        when(currentActor.requireManagement()).thenReturn(manager);
        when(passwordEncoder.encode(request.getPassword())).thenReturn("synthetic-encoded-hash");
        when(users.save(any(User.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(userCourses.findByUserId(any(UUID.class))).thenReturn(List.of());

        var response = access.createUser(request);

        ArgumentCaptor<User> saved = ArgumentCaptor.forClass(User.class);
        verify(users).save(saved.capture());
        assertThat(saved.getValue().getPasswordHash()).isEqualTo("synthetic-encoded-hash")
                .isNotEqualTo(request.getPassword());
        assertThat(response.username()).isEqualTo(request.getUsername());
        ArgumentCaptor<AuditLog> logged = ArgumentCaptor.forClass(AuditLog.class);
        verify(auditLogs).save(logged.capture());
        assertThat(logged.getValue().getDetails()).doesNotContain(request.getPassword(),
                saved.getValue().getPasswordHash());
        assertThat(logged.getValue().getActorId()).isEqualTo(manager.getId());
        assertThat(logged.getValue().getAction()).isEqualTo("USER_CREATED");
    }

    @Test
    void passwordPolicyFailureIsReturnedWithoutEchoingThePassword() {
        CreateUserRequest request = createRequest();
        request.setPassword(UUID.randomUUID().toString().substring(0, 7));
        when(currentActor.requireManagement()).thenReturn(user(Role.MANAGEMENT));

        assertThatExceptionOfType(ResponseStatusException.class)
                .isThrownBy(() -> access.createUser(request))
                .satisfies(error -> {
                    assertThat(error.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
                    assertThat(error.getReason()).doesNotContain(request.getPassword());
                });

        verifyNoInteractions(courses, userCourses, auditLogs, passwordEncoder, events);
        verify(users, never()).save(any(User.class));
    }

    @Test
    void shortPasswordIsAllowedOnlyInLocalDemoAndStillEncoded() {
        MockEnvironment demoEnvironment = new MockEnvironment();
        demoEnvironment.setActiveProfiles("local-demo");
        AccessService demo = new AccessService(users, courses, userCourses, auditLogs,
                currentActor, passwordEncoder, events, demoEnvironment);
        CreateUserRequest request = createRequest();
        request.setPassword(UUID.randomUUID().toString().substring(0, 4));
        when(currentActor.requireManagement()).thenReturn(user(Role.MANAGEMENT));
        when(passwordEncoder.encode(request.getPassword())).thenReturn("synthetic-encoded-hash");
        when(users.save(any(User.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(userCourses.findByUserId(any(UUID.class))).thenReturn(List.of());

        assertThat(demo.createUser(request).username()).isEqualTo(request.getUsername());
        verify(passwordEncoder).encode(request.getPassword());
    }

    @Test
    void statusChangeRevokesAccessAndRecordsItsActor() {
        User manager = user(Role.MANAGEMENT);
        User target = user(Role.MARKETING);
        long previousAccessVersion = target.getAccessVersion();
        when(currentActor.requireManagement()).thenReturn(manager);
        when(users.findLockedById(target.getId())).thenReturn(Optional.of(target));
        when(userCourses.findByUserId(target.getId())).thenReturn(List.of());

        var response = access.changeUserStatus(target.getId(), false);

        assertThat(response.active()).isFalse();
        assertThat(target.getAccessVersion()).isGreaterThan(previousAccessVersion);
        verify(events).publishEvent(new AccessRevokedEvent(target.getId()));
        ArgumentCaptor<AuditLog> logged = ArgumentCaptor.forClass(AuditLog.class);
        verify(auditLogs).save(logged.capture());
        assertThat(logged.getValue().getActorId()).isEqualTo(manager.getId());
        assertThat(logged.getValue().getResourceId()).isEqualTo(target.getId());
        assertThat(logged.getValue().getAction()).isEqualTo("USER_STATUS_CHANGED");
        assertThat(logged.getValue().getDetails()).isEqualTo("active=false");
    }

    @Test
    void repeatedStatusDoesNotInvalidateAccessOrRecordAnUnchangedAction() {
        User target = user(Role.MARKETING);
        long previousAccessVersion = target.getAccessVersion();
        when(currentActor.requireManagement()).thenReturn(user(Role.MANAGEMENT));
        when(users.findLockedById(target.getId())).thenReturn(Optional.of(target));
        when(userCourses.findByUserId(target.getId())).thenReturn(List.of());

        access.changeUserStatus(target.getId(), true);

        assertThat(target.getAccessVersion()).isEqualTo(previousAccessVersion);
        verifyNoInteractions(auditLogs, events);
    }

    @Test
    void coordinatorCannotInspectACourseOutsideTheirLinks() {
        User coordinator = user(Role.COORDINATION);
        UUID unrelatedCourse = UUID.randomUUID();
        when(currentActor.requireUser()).thenReturn(coordinator);

        assertThatExceptionOfType(ResponseStatusException.class)
                .isThrownBy(() -> access.getCourse(unrelatedCourse))
                .satisfies(error -> assertThat(error.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN));

        verify(userCourses).existsByUserIdAndCourseId(coordinator.getId(), unrelatedCourse);
        verifyNoInteractions(courses, auditLogs, events);
    }

    private static CreateUserRequest createRequest() {
        CreateUserRequest request = new CreateUserRequest();
        request.setName("Test user");
        request.setUsername("user_" + UUID.randomUUID().toString().replace("-", ""));
        request.setEmail(UUID.randomUUID() + "@example.invalid");
        request.setRole(Role.MARKETING);
        request.setPassword(UUID.randomUUID().toString());
        return request;
    }

    private static User user(Role role) {
        String identifier = UUID.randomUUID().toString().replace("-", "");
        return new User("Test user", "user_" + identifier, identifier + "@example.invalid",
                role, "synthetic-hash");
    }
}
