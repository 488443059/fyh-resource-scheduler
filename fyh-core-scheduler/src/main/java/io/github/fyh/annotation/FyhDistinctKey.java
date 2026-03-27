package io.github.fyh.annotation;

import java.lang.annotation.*;

/**
 * Deduplication key field marker
 */
@Target(ElementType.FIELD)
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface FyhDistinctKey {
}
