package com.mkservice.mkoperation.bootstrap;

import com.mkservice.mkoperation.domain.AuditLog;
import com.mkservice.mkoperation.domain.Role;
import com.mkservice.mkoperation.domain.User;
import com.mkservice.mkoperation.repository.AuditLogRepository;
import com.mkservice.mkoperation.repository.UserRepository;
import com.mkservice.mkoperation.security.PasswordPolicy;
import java.util.Locale;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@ConditionalOnProperty(name = "mkoperation.bootstrap.enabled", havingValue = "true")
public class InitialManagementProvisioner implements ApplicationRunner {
    private final Environment environment;
    private final UserRepository users;
    private final AuditLogRepository audit;
    private final PasswordEncoder encoder;
    private final JdbcTemplate jdbc;

    public InitialManagementProvisioner(Environment environment, UserRepository users, AuditLogRepository audit,
            PasswordEncoder encoder, JdbcTemplate jdbc) {
        this.environment = environment;
        this.users = users;
        this.audit = audit;
        this.encoder = encoder;
        this.jdbc = jdbc;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        // Serialize one-time provisioning across instances without modifying existing users.
        jdbc.execute("SELECT pg_advisory_xact_lock(7913372401)");
        if (users.count() != 0) {
            throw new IllegalStateException("Provisionamento inicial recusado: já existem usuários. Desative MKOP_BOOTSTRAP_ENABLED.");
        }
        String name = required("MKOP_BOOTSTRAP_NAME");
        String username = required("MKOP_BOOTSTRAP_USERNAME").strip().toLowerCase(Locale.ROOT);
        String email = required("MKOP_BOOTSTRAP_EMAIL").strip();
        String password = required("MKOP_BOOTSTRAP_PASSWORD");
        if (!username.matches("[a-z0-9._-]{3,100}") || !email.matches("[^\\s@]+@[^\\s@]+\\.[^\\s@]+")) {
            throw new IllegalStateException("Dados de provisionamento inválidos.");
        }
        PasswordPolicy.validate(password);
        User user = users.save(new User(name, username, email, Role.MANAGEMENT, encoder.encode(password)));
        audit.save(new AuditLog(null, "INITIAL_MANAGEMENT_CREATED", "USER", user.getId(),
                "Provisionamento inicial explícito da Direção."));
    }

    private String required(String key) {
        String value = environment.getProperty(key);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("Variável obrigatória para provisionamento: " + key);
        }
        return value;
    }
}
