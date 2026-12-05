package com.mkservice.mkoperation.bootstrap;

import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;

/** Public presentation with authenticated users and simulated publishing only. */
@Configuration
@Profile("linux-preview")
public class LinuxPreviewConfiguration {
    @Bean
    static BeanFactoryPostProcessor linuxPreviewSafetyGate(Environment environment) {
        return factory -> validate(environment);
    }

    static void validate(Environment environment) {
        ServerSafetyChecks.validate(environment, true);
        if (!"jdbc:postgresql://127.0.0.1:5432/mkoperation_staging".equals(environment.getProperty("spring.datasource.url"))) {
            throw new IllegalStateException("A apresentação Linux exige seu banco exclusivo mkoperation_staging.");
        }
    }
}
