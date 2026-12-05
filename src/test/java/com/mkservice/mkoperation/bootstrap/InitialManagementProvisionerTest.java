package com.mkservice.mkoperation.bootstrap;

import com.mkservice.mkoperation.domain.AuditLog;
import com.mkservice.mkoperation.domain.Role;
import com.mkservice.mkoperation.domain.User;
import com.mkservice.mkoperation.repository.AuditLogRepository;
import com.mkservice.mkoperation.repository.UserRepository;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.boot.ApplicationArguments;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class InitialManagementProvisionerTest {

    @Mock private Environment environment;
    @Mock private UserRepository users;
    @Mock private AuditLogRepository audit;
    @Mock private PasswordEncoder encoder;
    @Mock private JdbcTemplate jdbc;
    @InjectMocks private InitialManagementProvisioner provisioner;

    @Test
    void refusesToProvisionOverExistingUsersWithoutEncodingOrSaving() {
        when(users.count()).thenReturn(1L);

        assertThatIllegalStateException().isThrownBy(() -> provisioner.run(arguments()))
                .withMessageContaining("já existem usuários");

        var order = inOrder(jdbc, users);
        order.verify(jdbc).execute("SELECT pg_advisory_xact_lock(7913372401)");
        order.verify(users).count();
        verify(users, never()).save(any(User.class));
        verifyNoInteractions(environment, encoder, audit);
    }

    @Test
    void missingRequiredEnvironmentStopsProvisioningWithoutExposingSuppliedValues() {
        Map<String, String> settings = settings(UUID.randomUUID().toString());
        settings.remove("MKOP_BOOTSTRAP_PASSWORD");
        supplyEnvironment(settings);

        assertThatIllegalStateException().isThrownBy(() -> provisioner.run(arguments()))
                .withMessage("Variável obrigatória para provisionamento: MKOP_BOOTSTRAP_PASSWORD")
                .withMessageNotContaining(settings.get("MKOP_BOOTSTRAP_EMAIL"));

        verify(users, never()).save(any(User.class));
        verifyNoInteractions(encoder, audit);
    }

    @Test
    void invalidPasswordStopsProvisioningBeforeEncodingOrPersisting() {
        String generatedShortInput = UUID.randomUUID().toString().substring(0, 7);
        supplyEnvironment(settings(generatedShortInput));

        assertThatIllegalArgumentException().isThrownBy(() -> provisioner.run(arguments()))
                .withMessageNotContaining(generatedShortInput);

        verify(users, never()).save(any(User.class));
        verifyNoInteractions(encoder, audit);
    }

    @Test
    void createsManagementUserWithEncodedPasswordAndAuditWithoutCredentials() {
        String generatedInput = UUID.randomUUID().toString();
        String syntheticHash = "synthetic-hash-" + UUID.randomUUID();
        Map<String, String> settings = settings(generatedInput);
        supplyEnvironment(settings);
        when(encoder.encode(generatedInput)).thenReturn(syntheticHash);
        when(users.save(any(User.class))).thenAnswer(invocation -> invocation.getArgument(0));

        provisioner.run(arguments());

        ArgumentCaptor<User> saved = ArgumentCaptor.forClass(User.class);
        verify(users).save(saved.capture());
        User user = saved.getValue();
        assertThat(user.getRole()).isEqualTo(Role.MANAGEMENT);
        assertThat(user.isActive()).isTrue();
        assertThat(user.getUsername()).isEqualTo(settings.get("MKOP_BOOTSTRAP_USERNAME").strip()
                .toLowerCase(java.util.Locale.ROOT));
        assertThat(user.getPasswordHash()).isEqualTo(syntheticHash).isNotEqualTo(generatedInput);

        ArgumentCaptor<AuditLog> logged = ArgumentCaptor.forClass(AuditLog.class);
        verify(audit).save(logged.capture());
        assertThat(logged.getValue().getAction()).isEqualTo("INITIAL_MANAGEMENT_CREATED");
        assertThat(logged.getValue().getActorId()).isNull();
        assertThat(logged.getValue().getResourceId()).isEqualTo(user.getId());
        assertThat(logged.getValue().getDetails()).doesNotContain(generatedInput, syntheticHash);
        var order = inOrder(jdbc, users, encoder, audit);
        order.verify(jdbc).execute("SELECT pg_advisory_xact_lock(7913372401)");
        order.verify(users).count();
        order.verify(encoder).encode(generatedInput);
        order.verify(users).save(user);
        order.verify(audit).save(logged.getValue());
    }

    private void supplyEnvironment(Map<String, String> settings) {
        when(environment.getProperty(anyString())).thenAnswer(invocation -> settings.get(invocation.getArgument(0)));
    }

    private Map<String, String> settings(String generatedInput) {
        String identifier = UUID.randomUUID().toString().replace("-", "");
        Map<String, String> settings = new HashMap<>();
        settings.put("MKOP_BOOTSTRAP_NAME", "Test management");
        settings.put("MKOP_BOOTSTRAP_USERNAME", " MANAGER_" + identifier.toUpperCase(java.util.Locale.ROOT) + " ");
        settings.put("MKOP_BOOTSTRAP_EMAIL", identifier + "@example.invalid");
        settings.put("MKOP_BOOTSTRAP_PASSWORD", generatedInput);
        return settings;
    }

    private ApplicationArguments arguments() {
        return mock(ApplicationArguments.class);
    }
}
