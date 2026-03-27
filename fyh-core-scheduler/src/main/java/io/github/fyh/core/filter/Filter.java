package io.github.fyh.core.filter;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Filter condition for resource extraction
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
public class Filter {

    /**
     * Dimension name (must match annotation dimension)
     */
    private String dimension;

    /**
     * Filter type (EQ or RANGE)
     */
    private FilterType type;

    /**
     * Logical operator (AND, OR, NOT)
     */
    private OperatorType operatorType;

    /**
     * Sub-operator for tokenize filter
     */
    private OperatorType subOperatorType;

    /**
     * Value for equality filter
     */
    private Object value;

    /**
     * Minimum value for range filter
     */
    private Object minValue;

    /**
     * Maximum value for range filter
     */
    private Object maxValue;

    /**
     * Delimiter for multi-value fields
     */
    private String delimiter;

    /**
     * Create an equality filter
     */
    public static Filter eq(String dimension, Object value, OperatorType operatorType) {
        return new Filter(dimension, FilterType.EQ, operatorType, null, value, null, null, null);
    }

    /**
     * Create a range filter
     */
    public static Filter range(String dimension, Object min, Object max, OperatorType operatorType) {
        return new Filter(dimension, FilterType.RANGE, operatorType, null, null, min, max, null);
    }

    /**
     * Create a tokenize filter
     */
    public static Filter tokenize(String dimension, String value, String delimiter, OperatorType operatorType, OperatorType subOperatorType) {
        return new Filter(dimension, FilterType.TOKENIZE, operatorType, subOperatorType, value, null, null, delimiter);
    }
}
