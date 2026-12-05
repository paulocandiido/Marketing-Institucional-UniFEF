package com.mkservice.mkoperation.bootstrap;

import com.mkservice.mkoperation.security.PasswordPolicy;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import java.util.regex.Pattern;
import javax.sql.DataSource;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;

/** Separate database and process for owner-operated Instagram tests. Never exposes the demonstration database. */
@Configuration
@Profile("instagram-lab")
public class InstagramLabConfiguration {
    private static final Pattern DATABASE = Pattern.compile(
            "jdbc:postgresql://127\\.0\\.0\\.1:([0-9]{1,5})/mkoperation_instagram_lab");
    private static final String LOOPBACK_PROXY = "127\\.0\\.0\\.1";

    @Bean
    DataSource instagramLabDataSource(Environment environment) {
        validate(environment);
        var configuration = new HikariConfig();
        configuration.setJdbcUrl(environment.getRequiredProperty("spring.datasource.url"));
        configuration.setUsername("codex_lab");
        configuration.setPassword("");
        configuration.setMaximumPoolSize(5);
        return new HikariDataSource(configuration);
    }

    static void validate(Environment environment) {
        var database = DATABASE.matcher(environment.getProperty("spring.datasource.url", ""));
        if (!database.matches() || !"127.0.0.1".equals(environment.getProperty("server.address"))
                || !"codex_lab".equals(environment.getProperty("spring.datasource.username"))
                || !"MKOP_LAB_SESSION".equals(environment.getProperty("server.servlet.session.cookie.name"))
                || !environment.getProperty("spring.datasource.password", "").isEmpty()
                || environment.acceptsProfiles(Profiles.of("local-demo"))) {
            throw invalid();
        }
        int databasePort = Integer.parseInt(database.group(1));
        if (databasePort < 1024 || databasePort > 65535 || databasePort == 5432) { throw invalid(); }
        int httpPort = environment.getProperty("server.port", Integer.class, 8090);
        if (httpPort < 1024 || httpPort > 65535 || httpPort == 8088 || httpPort == 8089) { throw invalid(); }

        boolean meta = environment.getProperty("mkoperation.meta.enabled", Boolean.class, false);
        boolean real = environment.getProperty("mkoperation.real-publishing.enabled", Boolean.class, false);
        String forwarding = environment.getProperty("server.forward-headers-strategy", "none");
        if (environment.getProperty("mkoperation.simulation.enabled", Boolean.class, false)
                || environment.getProperty("mkoperation.scheduler.enabled", Boolean.class, false)
                || real && !meta) { throw invalid(); }
        if (meta) {
            if (!environment.getProperty("server.servlet.session.cookie.secure", Boolean.class, false)
                    || !"native".equalsIgnoreCase(forwarding)
                    || !LOOPBACK_PROXY.equals(environment.getProperty("server.tomcat.remoteip.internal-proxies"))) {
                throw invalid();
            }
        } else if (!"none".equalsIgnoreCase(forwarding)) {
            throw invalid();
        }
        if (environment.getProperty("mkoperation.bootstrap.enabled", Boolean.class, false)) {
            try { PasswordPolicy.validate(environment.getRequiredProperty("MKOP_BOOTSTRAP_PASSWORD")); }
            catch (IllegalArgumentException exception) { throw invalid(); }
        }
    }

    private static IllegalStateException invalid() {
        return new IllegalStateException("O laboratório Instagram exige banco próprio em loopback, acesso forte e proxy local explícito.");
    }
}
