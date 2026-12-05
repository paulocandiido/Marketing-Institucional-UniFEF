package com.mkservice.mkoperation.bootstrap;

import com.mkservice.mkoperation.integration.meta.InstagramTestScope;
import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;

/** Explicit online rehearsal limited to the two owner-approved Instagram accounts. */
@Configuration
@Profile(InstagramTestScope.PROFILE)
public class LinuxInstagramTestConfiguration {
    @Bean
    static BeanFactoryPostProcessor linuxInstagramTestSafetyGate(Environment environment) {
        return factory -> validate(environment);
    }

    static void validate(Environment environment) {
        ServerSafetyChecks.validateLinuxInstagramTest(environment);
    }
}
