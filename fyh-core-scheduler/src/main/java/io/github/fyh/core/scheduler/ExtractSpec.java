package io.github.fyh.core.scheduler;

import io.github.fyh.core.filter.Filter;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Duration;
import java.util.List;

/**
 * Extraction specification defining how to extract resources
 *
 * @param <T> Resource type
 */
@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor
public class ExtractSpec<T> {

    /**
     * User identifier (for deduplication)
     */
    private Long userId;

    /**
     * Number of resources to extract
     */
    private int count;

    /**
     * Whether to enable deduplication
     */
    private boolean localDistinct;

    private boolean distinct;

    /**
     * Deduplication time window
     */
    private Duration distinctWindow;

    /**
     * Filter conditions
     */
    private List<Filter> filters;

    /**
     * Resource type class
     */
    private Class<T> resourceType;
}
