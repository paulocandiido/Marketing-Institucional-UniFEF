package com.mkservice.mkoperation.bootstrap;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import javax.sql.DataSource;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;

@Configuration
@Profile("local-demo")
public class LocalDemoConfiguration {
    @Bean
    DataSource localDemoDataSource(Environment env) {
        String url=env.getRequiredProperty("MKOP_DEMO_DB_URL");
        if(!url.matches("jdbc:postgresql://127\\.0\\.0\\.1:[0-9]+/mkoperation_demo(?:_[a-z0-9]+)?")
                ||!"127.0.0.1".equals(env.getProperty("server.address"))) {
            throw new IllegalStateException("A demonstração exige loopback e banco mkoperation_demo isolado.");
        }
        var config=new HikariConfig();config.setJdbcUrl(url);config.setUsername("codex_demo");
        config.setPassword("");config.setMaximumPoolSize(5);return new HikariDataSource(config);
    }
}
