package io.github.fyh.core.filter;

/**
 * Filter type enumeration
 */
public enum FilterType {
    
    /**
     * Equality filter (exact match)
     */
    EQ,
    
    /**
     * Range filter (greater than, less than, between)
     */
    RANGE,

    /**
     * Tokenize filter (tokenize and match)
     */
    TOKENIZE
}
