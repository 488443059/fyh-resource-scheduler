package io.github.fyh.core.idgenerator;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import io.github.fyh.core.constans.RedisKeyConstants;
import io.github.fyh.core.exception.LockAcquisitionException;
import io.github.fyh.core.utils.RedissonUtils;
import io.github.fyh.spring.config.FyhProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RLock;

import javax.annotation.PostConstruct;
import javax.annotation.Resource;
import java.time.Duration;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Redis-based distributed ID generator with dual-level cache
 * Inspired by production-proven design patterns
 * TODO 采用redis自增id主要是考虑roaringbitmap的压缩性能，这一块得考虑后续id的有效期问题，推荐永久不过期
 * TODO 有轻微的性能浪费 - 多个线程可能同时 put 相同的值到本地缓存
 */
@Slf4j
@RequiredArgsConstructor
public class DistributedIdGenerator {

    /**
     * L1 Cache: Local memory cache
     * Format: distinctKey -> internalId
     */
    private Cache<String, Integer> localCache;

    private final AtomicInteger localIdGenerator = new AtomicInteger(1);

    @Resource
    private FyhProperties properties;

    @PostConstruct
    public void init() {
        this.localCache = Caffeine.newBuilder()
                .expireAfterWrite(properties.getIdStorageTime() > 0
                        ? Duration.ofDays(properties.getIdStorageTime())
                        : Duration.ofDays(7))
                .maximumSize(1000000)
                .recordStats()
                .build();
    }

    /**
     * Get or generate internal ID for distinct key
     * Implements dual-level cache + DCL pattern
     *
     * @param distinctKey Distinct key value
     * @return Global unique internal ID
     */
    public int getOrCreateId(String distinctKey) {
        // ========== L1: Check local cache (fast path) ==========
        Integer cachedId = localCache.getIfPresent(distinctKey);
        if (cachedId != null) {
            log.debug("L1 cache hit for key: {}, id: {}", distinctKey, cachedId);
            return cachedId;
        }

        if (!properties.isDistributedDistinctEnabled()) {
            int andIncrement = localIdGenerator.getAndIncrement();
            localCache.put(distinctKey, andIncrement);
            log.debug("Generated new ID: {} for key: {}", andIncrement, distinctKey);
            return andIncrement;
        }

        // ========== L2: Check Redis cache ==========
        String redisKey = String.format(RedisKeyConstants.ID_G_MAP_KEY_PREFIX, distinctKey);
        Integer redisId = RedissonUtils.getCacheObject(redisKey);
        if (redisId != null && redisId != 0) {
            // Update local cache
            localCache.put(distinctKey, redisId);
            log.debug("L2 cache hit for key: {}, id: {}", distinctKey, redisId);
            return redisId;
        }

        // ========== DCL: Acquire distributed lock ==========
        String lockKey = String.format(RedisKeyConstants.LOCK_ID_G_KEY_PREFIX, distinctKey);
        RLock lock = RedissonUtils.getLock(lockKey);
        boolean locked = false;

        try {
            locked = lock.tryLock(properties.getWriteLockTimeout(), TimeUnit.SECONDS);
            if (!locked) {
                throw new LockAcquisitionException("Failed to acquire distributed lock for key: " + distinctKey);
            }

            // ========== Double check after acquiring lock ==========
            redisId = RedissonUtils.getCacheObject(redisKey);
            if (redisId != null && redisId != 0) {
                localCache.put(distinctKey, redisId);
                log.debug("L2 cache hit (after lock) for key: {}, id: {}", distinctKey, redisId);
                return redisId;
            }

            // ========== Generate new ID ==========
            long newId = generateAtomicId();
            int intId = (int) newId;

            // Ensure ID is not 0 (special meaning in RoaringBitmap)
            if (intId == 0) {
                newId = generateAtomicId();
                intId = (int) newId;
                log.warn("Generated ID 0, skipped to new ID: {}", intId);
            }

            int idStorageTime = properties.getIdStorageTime();
            if (idStorageTime == -1) {
                RedissonUtils.setCacheObject(redisKey, intId);
            } else {
                RedissonUtils.setCacheObject(redisKey, intId, Duration.ofDays(idStorageTime));
            }

            // Update local cache
            localCache.put(distinctKey, intId);

            log.info("Generated new ID: {} for key: {}", intId, distinctKey);
            return intId;

        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new LockAcquisitionException("ID generation interrupted for key: " + distinctKey, e);
        } finally {
            if (locked && lock.isHeldByCurrentThread()) {
                lock.unlock();
            }
        }
    }

    /**
     * Atomic ID generation using Redis INCR
     */
    private long generateAtomicId() {
        return RedissonUtils.incrAtomicValue(RedisKeyConstants.ID_G_COUNT_KEY);
    }

    /**
     * Clear local cache for specific key
     */
    public void clearCache(String distinctKey) {
        localCache.invalidate(distinctKey);
        log.debug("Cleared local cache for key: {}", distinctKey);
    }

    /**
     * Clear all local cache
     */
    public void clearAllCache() {
        localCache.invalidateAll();
        log.info("Cleared all local cache");
    }

    /**
     * Get cache size (for monitoring)
     */
    public int getCacheSize() {
        return (int) localCache.estimatedSize();
    }

    /**
     * Get counter value (for monitoring)
     */
    public long getCounterValue() {
        return RedissonUtils.getAtomicValue(RedisKeyConstants.ID_G_COUNT_KEY);
    }
}
