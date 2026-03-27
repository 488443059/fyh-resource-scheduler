package io.github.fyh.annotation;

import java.lang.annotation.*;

/**
 * Mark a class as a schedulable resource
 *
 * @author hyf23
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface FyhResource {

    String name() default "";

    String version() default "1.0";
}