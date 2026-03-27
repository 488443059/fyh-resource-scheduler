package io.github.fyh.annotation;

import java.lang.annotation.*;

/**
 * Equality filter annotation
 */
@Target(ElementType.FIELD)
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface FyhEq {

    String dimension();

    boolean index() default true;
}
