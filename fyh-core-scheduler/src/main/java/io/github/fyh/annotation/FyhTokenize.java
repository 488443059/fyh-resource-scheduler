package io.github.fyh.annotation;

import java.lang.annotation.*;

/**
 * Tokenize filter annotation for multi-value fields
 */
@Target(ElementType.FIELD)
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface FyhTokenize {

    String dimension();

    String delimiter() default ",";

    boolean trim() default true;
}
