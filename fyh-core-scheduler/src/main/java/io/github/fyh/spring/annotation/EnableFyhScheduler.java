package io.github.fyh.spring.annotation;

import io.github.fyh.spring.config.FyhSchedulerAutoConfiguration;
import org.springframework.context.annotation.Import;

import java.lang.annotation.*;

/**
 * Enable FYH Resource Scheduler
 * 
 * Add this annotation to your Spring Boot application configuration class
 * to enable automatic configuration of the FYH scheduler.
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Documented
@Import(FyhSchedulerAutoConfiguration.class)
public @interface EnableFyhScheduler {
}
