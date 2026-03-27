package io.github.fyh.annotation;

import java.lang.annotation.*;

/**
 * Range filter annotation using TreeMap internally
 */
@Target(ElementType.FIELD)
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface FyhRange {

    String dimension();

    RangeType type() default RangeType.LONG;

    enum RangeType {
        LONG, DOUBLE, DATE
    }
}
