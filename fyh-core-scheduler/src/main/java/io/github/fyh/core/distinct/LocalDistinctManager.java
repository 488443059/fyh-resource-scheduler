package io.github.fyh.core.distinct;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import io.github.fyh.core.constans.RedisKeyConstants;
import io.github.fyh.core.utils.RedissonUtils;
import io.github.fyh.spring.config.FyhProperties;
import lombok.extern.slf4j.Slf4j;
import org.roaringbitmap.RoaringBitmap;

import javax.annotation.PostConstruct;
import javax.annotation.Resource;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Local memory deduplication manager with scheduled cleanup
 * 时间线：
 * T1: extract(userId=1)
 * ├─ synchronized(lock1)
 * └─ recordsExtracted(userId=1)
 * T2: load(userId=1)  ← 被阻塞，等待 T1 释放 lock1
 * └─ synchronized(lock1)
 * └─ recordsExtracted(userId=1)
 * T3: extract(userId=2)  ← 不被阻塞，使用的是 lock2
 * ├─ synchronized(lock2)
 * └─ recordsExtracted(userId=2)
 * T4: cleanup(userId=1)  ← 被阻塞，等待 T1/T2 释放 lock1
 * └─ synchronized(lock1)
 * └─ cleanupUserData(userId=1)
 */
@Slf4j
public class LocalDistinctManager {

    private Cache<Long, Object> userLocks;

    /**
     * User extracted resources bitmap
     * userId -> RoaringBitmap(distinctKeys)
     */
    private final ConcurrentHashMap<Long, RoaringBitmap> userExtractedMap = new ConcurrentHashMap<>();

    /**
     * Extract time records for cleanup
     * userId -> TreeMap<expireTime, RoaringBitmap<distinctKey>>
     */
    private final ConcurrentHashMap<Long, TreeMap<Long, RoaringBitmap>> userExtractTimeMap = new ConcurrentHashMap<>();

    @Resource
    private FyhProperties properties;

    @PostConstruct
    public void init() {
        userLocks = Caffeine.newBuilder()
                .expireAfterWrite(properties.getIdStorageTime() > 0
                        ? Duration.ofDays(properties.getIdStorageTime())
                        : Duration.ofDays(7))
                .recordStats()
                .build();
    }

    public Object getUserLock(Long userId) {
        return userLocks.get(userId, k -> new Object());
    }

    /**
     * Load full local distinct data from Redis for specified users
     * This is used for initial loading or full refresh
     * TODO 这一块最好是批量处理，别一次性拿所有数据
     *
     * @param userIds List of user IDs to load
     */
    public void loadLocalDistinct(List<Long> userIds) {
        if (userIds == null || userIds.isEmpty()) {
            log.warn("User IDs list is empty, skip loading local distinct data");
            return;
        }

        long currentTime = System.currentTimeMillis();
        long refreshInterval = Duration.ofSeconds(properties.getRefreshLocalDistinctTime()).toMillis();
        int totalLoaded = 0;
        int successCount = 0;
        int failedCount = 0;

        log.info("Start loading full local distinct data for {} users", userIds.size());

        for (Long userId : userIds) {
            try {
                String zsetKey = String.format(RedisKeyConstants.DISTINCT_ZSET_KEY_PREFIX, userId);

                // Get key expiration time from Redis (in seconds)
                long keyExpireSeconds = RedissonUtils.getTimeToLive(zsetKey);
                long expireTime;

                if (keyExpireSeconds > 0) {
                    // Convert to milliseconds
                    expireTime = currentTime + Duration.ofSeconds(keyExpireSeconds).toMillis();
                } else {
                    // Use default expiration time if key has no expiration or error occurred
                    expireTime = currentTime + refreshInterval;
                    log.debug("ZSET key {} has no expiration, using default: {} seconds",
                            zsetKey, properties.getRefreshLocalDistinctTime());
                }

                // Get ALL members from Redis ZSET (full load, no time range filter)
                Collection<Integer> sortedSet = RedissonUtils.getSortedSetRange(zsetKey, Long.MIN_VALUE, Long.MAX_VALUE);

                if (sortedSet != null && !sortedSet.isEmpty()) {
                    // Convert to int array
                    int[] ids = sortedSet.stream().mapToInt(Integer::intValue).toArray();

                    Object userLock = getUserLock(userId);
                    synchronized (userLock) {
                        // Batch record to local with the expire time from Redis key
                        recordsExtracted(userId, ids, Duration.ofMillis(expireTime - currentTime));
                    }

                    log.info("Refreshed {} local distinct entries for userId={}, keyExpireTime={}", ids.length, userId, new Date(expireTime));
                }
                successCount++;
            } catch (Exception e) {
                failedCount++;
                log.error("Failed to load local distinct data for userId={}", userId, e);
            }
        }

        log.info("Completed loading full local distinct data: totalUsers={}, success={}, failed={}, totalEntries={}",
                userIds.size(), successCount, failedCount, totalLoaded);
    }

    /**
     * Refresh local distinct data from Redis and batch record
     * Called periodically to sync distributed state to local cache
     */
    public void refreshLocalDistinct() {
        if (userExtractTimeMap.isEmpty()) {
            return;
        }

        long currentTime = System.currentTimeMillis();
        long refreshInterval = Duration.ofSeconds(properties.getRefreshLocalDistinctTime()).toMillis();
        long rangeStartTime = currentTime - refreshInterval;

        userExtractTimeMap.keySet().forEach(userId -> {
            try {
                String zsetKey = String.format(RedisKeyConstants.DISTINCT_ZSET_KEY_PREFIX, userId);

                // Get key expiration time from Redis (in seconds)
                long keyExpireSeconds = RedissonUtils.getTimeToLive(zsetKey);
                long expireTime;

                if (keyExpireSeconds > 0) {
                    // Convert to milliseconds
                    expireTime = System.currentTimeMillis() + Duration.ofSeconds(keyExpireSeconds).toMillis();
                } else {
                    // Use default expiration time if key has no expiration or error occurred
                    expireTime = currentTime + refreshInterval;
                    log.warn("ZSET key {} has no expiration or error, using default: {} seconds", zsetKey, properties.getRefreshLocalDistinctTime());
                }

                // Get all IDs from Redis ZSET within the time range
                // Score represents the timestamp when the resource was added
                Collection<Integer> sortedSet = RedissonUtils.getSortedSetRange(zsetKey, rangeStartTime, currentTime);

                if (sortedSet != null && !sortedSet.isEmpty()) {
                    // Convert to int array
                    int[] ids = sortedSet.stream().mapToInt(Integer::intValue).toArray();

                    Object userLock = getUserLock(userId);
                    synchronized (userLock) {
                        // Batch record to local with the expire time from Redis key
                        recordsExtracted(userId, ids, Duration.ofMillis(expireTime - currentTime));
                    }

                    log.info("Refreshed {} local distinct entries for userId={}, keyExpireTime={}", ids.length, userId, new Date(expireTime));
                }
            } catch (Exception e) {
                log.error("Failed to refresh local distinct for userId={}", userId, e);
            }
        });
    }

    /**
     * Cleanup expired data (called by scheduler)
     */
    public void cleanupExpiredData() {
        long currentTime = System.currentTimeMillis();
        AtomicInteger totalCleaned = new AtomicInteger();
        List<Long> emptyUserIds = Collections.synchronizedList(new ArrayList<>());

        userExtractTimeMap.forEach((userId, timeMap) -> {
            try {
                int cleanedCount = cleanupUserData(userId, timeMap, currentTime);
                totalCleaned.addAndGet(cleanedCount);

                if (timeMap.isEmpty()) {
                    emptyUserIds.add(userId);
                }
            } catch (Exception e) {
                log.error("Error cleaning up user data: userId={}", userId, e);
            }
        });

        // Remove empty time maps
        emptyUserIds.forEach(userExtractTimeMap::remove);

        if (totalCleaned.get() > 0) {
            log.debug("LocalDistinctManager cleaned up {} expired entries at {}", totalCleaned.get(), currentTime);
        }
    }

    /**
     * Cleanup expired data for a single user
     *
     * @param userId      user ID
     * @param timeMap     user's extraction time map
     * @param currentTime current timestamp
     * @return number of cleaned entries
     */
    private int cleanupUserData(Long userId, NavigableMap<Long, RoaringBitmap> timeMap, long currentTime) {
        int cleanedCount = 0;

        Object userLock = userLocks.get(userId, k -> new Object());
        synchronized (userLock) {
            // Get all expired entries (copy to avoid concurrent modification)
            NavigableMap<Long, RoaringBitmap> expiredEntries = timeMap.headMap(currentTime, true);
            if (expiredEntries.isEmpty()) {
                return 0;
            }

            RoaringBitmap userBitmap = userExtractedMap.get(userId);
            if (userBitmap != null) {
                // Remove expired keys from bitmap one by one
                RoaringBitmap allExpiredKeys = new RoaringBitmap();
                for (RoaringBitmap expiredBitmap : expiredEntries.values()) {
                    allExpiredKeys.or(expiredBitmap);
                    cleanedCount += (int) expiredBitmap.getLongCardinality();
                }

                userBitmap.andNot(allExpiredKeys);

                // Remove empty bitmap
                if (userBitmap.isEmpty()) {
                    userExtractedMap.remove(userId);
                }
            }

            // Clear expired entries
            expiredEntries.clear();

            return cleanedCount;
        }
    }

    /**
     * Get user bitmap (for testing/debugging)
     */
    public RoaringBitmap getUserBitmap(Long userId) {
        return userExtractedMap.get(userId);
    }

    /**
     * Record extracted resource
     */
    public void recordsExtracted(Long userId, int[] distinctKeys, Duration window) {
        if (distinctKeys == null || distinctKeys.length == 0) {
            return;
        }

        long extractTime = System.currentTimeMillis();
        long expireTime = extractTime + window.toMillis();

        // Update deduplication bitmap
        RoaringBitmap userBitmap = userExtractedMap.computeIfAbsent(userId, k -> new RoaringBitmap());
        userBitmap.add(distinctKeys);

        // Record extract time for cleanup
        TreeMap<Long, RoaringBitmap> timeMap = userExtractTimeMap.computeIfAbsent(userId, k -> new TreeMap<>());
        timeMap.computeIfAbsent(expireTime, k -> new RoaringBitmap()).add(distinctKeys);

        log.debug("Recorded extracted resource: userId={}, distinctKey={}, expireTime={}",
                userId, distinctKeys, expireTime);
    }
}
