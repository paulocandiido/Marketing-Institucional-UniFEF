package com.mkservice.mkoperation.bootstrap;

import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;

/** Preparatory Windows profile; all publishing effects remain disabled. */
@Configuration
@Profile("windows-server")
public class WindowsServerConfiguration {
    @Bean
    static BeanFactoryPostProcessor windowsServerSafetyGate(Environment environment) {
        return factory -> validate(environment);
    }

    static void validate(Environment environment) {
        ServerSafetyChecks.validate(environment, false);
    }
}
