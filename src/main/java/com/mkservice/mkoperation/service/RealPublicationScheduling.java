package com.mkservice.mkoperation.service;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/** Polls only already-confirmed containers; does not enable real scheduling of new publications. */
@Configuration
@EnableScheduling
@ConditionalOnProperty(name="mkoperation.real-publishing.enabled",havingValue="true")
public class RealPublicationScheduling { }
