package io.github.fyh.spring.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * FYH Scheduler Configuration Properties
 */
@Data
@ConfigurationProperties(prefix = "fyh.scheduler")
public class FyhProperties {

    /**
     * Enable distributed deduplication
     */
    private boolean distributedDistinctEnabled = true;

    /**
     * ID storage time (days)
     */
    private int idStorageTime = 7;

    /**
     * Refresh local deduplication time (seconds)
     */
    private int refreshLocalDistinctTime = 60;

    /**
     * Read lock timeout (seconds)
     */
    private int readLockTimeout = 5;

    /**
     * Write lock timeout (seconds)
     */
    private int writeLockTimeout = 20;

    /**
     * Lua batch size
     */
    private int luaBatchSize = 1000;

    /**
     * Lua max batches
     */
    private int luaMaxBatches = 5;
}
