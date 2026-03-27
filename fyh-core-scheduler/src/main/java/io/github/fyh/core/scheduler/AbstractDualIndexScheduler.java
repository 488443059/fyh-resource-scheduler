package io.github.fyh.core.scheduler;

import io.github.fyh.core.distinct.DistributedDistinctManager;
import io.github.fyh.core.distinct.LocalDistinctManager;
import io.github.fyh.core.exception.LockAcquisitionException;
import io.github.fyh.core.exception.ResourceAccessException;
import io.github.fyh.core.filter.Filter;
import io.github.fyh.core.idgenerator.DistributedIdGenerator;
import io.github.fyh.core.index.GenericIndexBuilder;
import io.github.fyh.core.metadata.ResourceMetadata;
import io.github.fyh.core.parser.AnnotationParser;
import io.github.fyh.spring.config.FyhProperties;
import lombok.extern.slf4j.Slf4j;
import org.roaringbitmap.PeekableIntIterator;
import org.roaringbitmap.RoaringBitmap;

import javax.annotation.Resource;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.ReentrantReadWriteLock;

/**
 * Dual-index coordinator for read-write separation
 * Implements three-phase loading for high concurrency scenarios
 *
 * @param <T> Resource type
 */
@Slf4j
public abstract class AbstractDualIndexScheduler<T> implements ResourceScheduler<T> {

    private final ResourceMetadata metadata;

    private final ReentrantReadWriteLock swapLock = new ReentrantReadWriteLock(true);
    private final ReentrantReadWriteLock writeLock = new ReentrantReadWriteLock(true);

    private final AtomicInteger sharedCursor = new AtomicInteger(1);

    private volatile GenericIndexBuilder<T> readIndex;
    private GenericIndexBuilder<T> writeIndex;

    @Resource
    private FyhProperties properties;

    @Resource
    private DistributedIdGenerator idGenerator;

    @Resource
    private DistributedDistinctManager distributedDistinctManager;

    @Resource
    private LocalDistinctManager localDistinctManager;

    protected AbstractDualIndexScheduler(Class<T> resourceClass, AnnotationParser parser) {
        this.metadata = parser.parseMetadata(resourceClass);
        this.readIndex = new GenericIndexBuilder<>(metadata);
        this.writeIndex = new GenericIndexBuilder<>(metadata);
    }

    /**
     * Three-phase load (dual-index mode)
     * TODO 推荐分别环境下放入数据时先进行打乱 Collections.shuffle(resources);
     */
    @Override
    public void load(Collection<T> resources) {
        boolean canReleaseLock = false;
        try {
            canReleaseLock = writeLock.writeLock().tryLock(properties.getWriteLockTimeout(), TimeUnit.SECONDS);
            if (!canReleaseLock) {
                throw new LockAcquisitionException("load write");
            }

            Field distinctKeyField = metadata.getDistinctKeyField();

            // Phase 1: Load new data on writeIndex
            for (T resource : resources) {
                String distinctKey = distinctKeyField.get(resource).toString();
                int internalId = idGenerator.getOrCreateId(distinctKey);
                writeIndex.indexResource(resource, internalId);
            }

            // Phase 2: Atomically swap indexes
            swapIndexes();

            // Phase 3: Sync writeIndex (ensure consistency)
            for (T resource : resources) {
                String distinctKey = distinctKeyField.get(resource).toString();
                int internalId = idGenerator.getOrCreateId(distinctKey);
                writeIndex.indexResource(resource, internalId);
            }

        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new LockAcquisitionException("load write", e);
        } catch (IllegalAccessException e) {
            throw new ResourceAccessException("Failed to access resource distinct key field", e);
        } finally {
            if (canReleaseLock) {
                writeLock.writeLock().unlock();
            }
        }
    }

    /**
     * Refresh resources (incremental update)
     */
    @Override
    public void refresh(Collection<T> resources) {
        // For simplicity, reload all resources
        // In production, implement incremental refresh logic
        load(resources);
    }

    @Override
    public void clean(List<Filter> filters) {
        if (filters == null || filters.isEmpty()) {
            return;
        }
        boolean canReleaseLock = false;
        try {
            canReleaseLock = writeLock.writeLock().tryLock(properties.getWriteLockTimeout(), TimeUnit.SECONDS);
            if (!canReleaseLock) {
                throw new LockAcquisitionException("clean write");
            }

            // Phase 1: Load new data on writeIndex
            RoaringBitmap base = writeIndex.applyFilters(filters);
            for (Integer i : base) {
                writeIndex.removeResource(i);
            }

            // Phase 2: Atomically swap indexes
            swapIndexes();

            // Phase 3: Sync writeIndex (ensure consistency)
            RoaringBitmap base1 = writeIndex.applyFilters(filters);
            for (Integer i : base1) {
                writeIndex.removeResource(i);
            }

        } catch (InterruptedException e) {
            log.error("Load operation interrupted", e);
            throw new LockAcquisitionException("clean write", e);
        } finally {
            if (canReleaseLock) {
                writeLock.writeLock().unlock();
            }
        }
    }

    @Override
    public void shuffle() {
        throw new UnsupportedOperationException("Shuffle operation is not implemented yet");
    }

    @Override
    public void loadLocalDistinct(List<Long> userIds) {
        try {
            localDistinctManager.loadLocalDistinct(userIds);
            log.debug("Loaded local distinct data for users: {}", userIds);
        } catch (Exception e) {
            throw new ResourceAccessException("Failed to load local distinct data", e);
        }
    }

    @Override
    public void refreshLocalDistinct() {
        try {
            localDistinctManager.refreshLocalDistinct();
            log.debug("Refreshed local distinct data");
        } catch (Exception e) {
            throw new ResourceAccessException("Failed to refresh local distinct data", e);
        }
    }

    /**
     * Cleanup expired resources
     */
    @Override
    public void cleanLocalDistinct() {
        try {
            localDistinctManager.cleanupExpiredData();
            log.debug("Cleaned up expired local distinct data");
        } catch (Exception e) {
            throw new ResourceAccessException("Failed to clean local distinct data", e);
        }
    }

    /**
     * Extract resources with filtering and deduplication
     */
    @Override
    public List<T> extract(ExtractSpec<T> spec) {
        boolean locked = false;
        try {
            locked = swapLock.readLock().tryLock(properties.getReadLockTimeout(), TimeUnit.SECONDS);
            if (!locked) {
                throw new LockAcquisitionException("extract read");
            }

            GenericIndexBuilder<T> currentIndex = readIndex;

            // Apply filters
            RoaringBitmap base = currentIndex.applyFilters(spec.getFilters());
            if (base.isEmpty()) {
                log.debug("No resources match filters: {}", spec.getFilters());
                return List.of();
            }

            // Deduplication handling
            if (spec.isDistinct() || spec.isLocalDistinct()) {
                Object userLock = localDistinctManager.getUserLock(spec.getUserId());
                synchronized (userLock) {
                    if (spec.isDistinct() && properties.isDistributedDistinctEnabled()) {
                        // Strong consistency: local filter -> redis lua -> record local
                        return extractDistributedDeduplication(currentIndex, base, spec);
                    }

                    // Local deduplication only
                    return extractLocalDeduplication(currentIndex, base, spec);
                }
            }

            // No deduplication
            return extract0(currentIndex, base, spec);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new LockAcquisitionException("extract read", e);
        } finally {
            if (locked) {
                swapLock.readLock().unlock();
            }
        }
    }

    /**
     * Extract without deduplication
     */
    private List<T> extract0(GenericIndexBuilder<T> index,
                             RoaringBitmap base,
                             ExtractSpec<T> spec) {

        int totalCount = (int) base.getLongCardinality();
        if (totalCount == 0) {
            return List.of();
        }

        int count = Math.min(spec.getCount(), totalCount);
        List<T> result = new ArrayList<>(count);

        int startPosition = sharedCursor.getAndUpdate(pos -> (pos + count) % totalCount);

        PeekableIntIterator iterator = base.getIntIterator();

        // Skip to start position
        skipIterator(iterator, startPosition);

        // Collect resources with wrap-around
        collectResources(iterator, index, count, result);

        // If we need more (due to null resources), wrap around
        if (result.size() < count) {
            iterator = base.getIntIterator();
            collectResources(iterator, index, count - result.size(), result);
        }

        log.debug("Extracted {} resources without deduplication", result.size());
        return result;
    }

    /**
     * Extract with local deduplication
     */
    private List<T> extractLocalDeduplication(GenericIndexBuilder<T> index,
                                              RoaringBitmap base,
                                              ExtractSpec<T> spec) {
        Long userId = spec.getUserId() != null ? spec.getUserId() : null;
        if (userId == null) {
            log.warn("Local distinct requires userId, falling back to no deduplication");
            return extract0(index, base, spec);
        }

        RoaringBitmap userBitmap = localDistinctManager.getUserBitmap(userId);

        // Efficient bitmap operation: base = base - userBitmap
        if (userBitmap != null && !userBitmap.isEmpty()) {
            base.andNot(userBitmap);
        }

        // Extract using iterator (avoid toArray allocation)
        int count = Math.min(spec.getCount(), (int) base.getLongCardinality());
        List<T> result = new ArrayList<>(count);
        int[] ids = new int[count];
        int idx = 0;

        PeekableIntIterator iterator = base.getIntIterator();
        while (iterator.hasNext() && idx < count) {
            int id = iterator.next();
            T resource = index.getResource(id);

            if (resource != null) {
                result.add(resource);
                ids[idx++] = id;
            } else {
                ids[idx++] = -1;
            }
        }

        // Batch record to local distinct manager
        localDistinctManager.recordsExtracted(userId, ids, spec.getDistinctWindow());

        log.debug("Extracted {} resources with local deduplication for userId={}", result.size(), userId);
        return result;
    }

    /**
     * Extract with strong consistency deduplication (local + redis)
     */
    private List<T> extractDistributedDeduplication(GenericIndexBuilder<T> index,
                                                    RoaringBitmap base,
                                                    ExtractSpec<T> spec) {
        Long userId = spec.getUserId() != null ? spec.getUserId() : null;
        if (userId == null) {
            log.warn("Distinct extraction requires userId, falling back to no deduplication");
            return extract0(index, base, spec);
        }

        // Step 1: Local pre-filtering using bitmap operation
        RoaringBitmap userBitmap = localDistinctManager.getUserBitmap(userId);
        if (userBitmap != null && !userBitmap.isEmpty()) {
            base.andNot(userBitmap);
        }

        if (base.isEmpty()) {
            log.debug("All resources already extracted locally for userId={}", userId);
            return List.of();
        }

        // Step 2: Redis Lua script batch deduplication
        List<Integer> redisDistinctIds = distributedDistinctManager.deduplicateWithBatch(
                userId,
                base,
                spec.getDistinctWindow(),
                spec.getCount(),
                properties.getLuaBatchSize(),
                properties.getLuaMaxBatches()
        );

        if (redisDistinctIds.isEmpty()) {
            log.debug("No new resources after redis deduplication for userId={}", userId);
            return List.of();
        }

        // Step 3: Convert to resources and record locally
        List<T> result = new ArrayList<>(redisDistinctIds.size());
        int[] ids = new int[redisDistinctIds.size()];
        int i = 0;

        for (Integer id : redisDistinctIds) {
            T resource = index.getResource(id);
            if (resource != null) {
                result.add(resource);
                ids[i++] = id;
            } else {
                ids[i++] = -1;
            }
        }
        localDistinctManager.recordsExtracted(userId, ids, spec.getDistinctWindow());

        log.debug("Extracted {} resources with strong distinct deduplication for userId={}", result.size(), userId);
        return result;
    }

    /**
     * Atomically swap indexes
     */
    private void swapIndexes() {
        boolean locked = false;
        try {
            locked = swapLock.writeLock().tryLock(properties.getWriteLockTimeout(), TimeUnit.SECONDS);
            if (!locked) {
                throw new LockAcquisitionException("swap");
            }

            GenericIndexBuilder<T> temp = readIndex;
            readIndex = writeIndex;
            writeIndex = temp;

            log.info("Index swapped successfully");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new LockAcquisitionException("swap", e);
        } finally {
            if (locked) {
                swapLock.writeLock().unlock();
            }
        }
    }

    /**
     * Skip iterator to target position
     */
    private void skipIterator(PeekableIntIterator iterator, int targetPosition) {
        int skipped = 0;
        while (iterator.hasNext() && skipped < targetPosition) {
            iterator.next();
            skipped++;
        }
    }

    /**
     * Collect resources from iterator
     */
    private void collectResources(PeekableIntIterator iterator,
                                  GenericIndexBuilder<T> index,
                                  int targetCount,
                                  List<T> result) {
        int collected = 0;
        while (iterator.hasNext() && collected < targetCount) {
            int id = iterator.next();
            T resource = index.getResource(id);
            if (resource != null) {
                result.add(resource);
                collected++;
            }
        }
    }
}
