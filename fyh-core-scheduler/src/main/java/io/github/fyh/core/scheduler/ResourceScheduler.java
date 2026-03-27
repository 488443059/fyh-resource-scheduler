package io.github.fyh.core.scheduler;

import io.github.fyh.core.filter.Filter;

import java.util.Collection;
import java.util.List;

/**
 * Resource scheduler interface
 *
 * @param <T> Resource type
 */
public interface ResourceScheduler<T> {

    /**
     * Extract resources based on specification
     *
     * @param spec Extraction specification
     * @return List of extracted resources
     */
    List<T> extract(ExtractSpec<T> spec);

    /**
     * Load resources into scheduler
     *
     * @param resources Resources to load
     */
    void load(Collection<T> resources);

    /**
     * Refresh resources (incremental update)
     *
     * @param resources Resources to refresh
     */
    void refresh(Collection<T> resources);

    /**
     * Cleanup expired resources
     */
    void clean(List<Filter> filters);

    /**
     * Shuffle resources
     */
    void shuffle();

    /**
     * Load resources into scheduler (distinct update)
     */
    void loadLocalDistinct(List<Long> userIds);

    /**
     * Refresh resources (distinct update)
     */
    void refreshLocalDistinct();

    /**
     * Cleanup expired resources
     */
    void cleanLocalDistinct();
}
