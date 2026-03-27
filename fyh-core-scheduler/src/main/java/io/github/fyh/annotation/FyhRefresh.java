package io.github.fyh.annotation;

import java.lang.annotation.*;

/**
 * Field refresh check marker
 * Used to determine if resource needs to be refreshed when comparing old and new versions
 */
@Target(ElementType.FIELD)
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface FyhRefresh {
}
