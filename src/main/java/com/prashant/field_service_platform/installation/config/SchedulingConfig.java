package com.prashant.field_service_platform.installation.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/** Turns on {@code @Scheduled} (the evidence cleanup). */
@Configuration
@EnableScheduling
class SchedulingConfig {}
