package io.github.fyh.core.distinct;

import io.github.fyh.core.constans.RedisKeyConstants;
import io.github.fyh.core.utils.RedissonUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RScript;
import org.roaringbitmap.PeekableIntIterator;
import org.roaringbitmap.RoaringBitmap;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;

import javax.annotation.Resource;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Redis-based distributed deduplication manager using Lua script
 */
@Slf4j
@RequiredArgsConstructor
public class DistributedDistinctManager {

    @Resource(name = "idDeduplicateScript")
    private String idDeduplicateScript;

    /**
     * Distributed deduplication extraction with batch processing
     *
     * @param userId       User ID
     * @param candidateIds Candidate resource IDs (already filtered by local)
     * @param window       Deduplication time window
     * @param maxCount     Maximum number of resources to extract
     * @param batchSize    Batch size per iteration (recommended: 1000)
     * @param maxBatches   Maximum number of batches (recommended: 5)
     * @return List of deduplicated resource IDs
     */
    public List<Integer> deduplicateWithBatch(Long userId,
                                              RoaringBitmap candidateIds,
                                              Duration window,
                                              int maxCount,
                                              int batchSize,
                                              int maxBatches) {

        List<Integer> result = new ArrayList<>();
        int remainingCount = maxCount;
        int processedCount = 0;
        int batchCount = 0;

        // Use iterator to process candidateIds in batches
        PeekableIntIterator iterator = candidateIds.getIntIterator();
        List<Integer> batch = new ArrayList<>(batchSize);

        while (iterator.hasNext() && batchCount < maxBatches && result.size() < maxCount) {
            batch.clear();

            // Fill current batch
            for (int i = 0; i < batchSize && iterator.hasNext(); i++) {
                batch.add(iterator.next());
            }

            if (batch.isEmpty()) {
                break;
            }

            log.debug("Executing batch {} for userId={}: batchSize={}, remainingCount={}",
                    batchCount + 1, userId, batch.size(), remainingCount);

            // Execute single batch with dynamic remaining count
            List<Integer> batchResult = deduplicate(
                    userId,
                    batch,
                    window,
                    remainingCount
            );

            if (!batchResult.isEmpty()) {
                result.addAll(batchResult);

                // Update remaining count for next batch
                remainingCount = maxCount - result.size();

                log.info("Batch {} completed for userId={}: selected={}, totalSelected={}, remainingNeeded={}",
                        batchCount + 1, userId, batchResult.size(), result.size(), remainingCount);
            }

            processedCount += batch.size();
            batchCount++;

            // Early exit if we have enough
            if (result.size() >= maxCount) {
                log.info("Reached target count for userId={}: totalSelected={} after {} batches",
                        userId, result.size(), batchCount);
                break;
            }
        }

        log.info("Batch deduplication completed for userId={}: totalProcessed={}, totalSelected={}, batches={}, efficiency={}",
                userId, processedCount, result.size(), batchCount,
                result.size() * 100.0 / Math.max(processedCount, 1)
        );

        return result;
    }

    /**
     * Distributed deduplication extraction
     *
     * @param userId       User ID
     * @param candidateIds Candidate resource IDs
     * @param window       Deduplication time window
     * @param maxCount     Maximum number of resources to extract
     * @return List of deduplicated resource IDs
     */
    private List<Integer> deduplicate(Long userId,
                                      List<Integer> candidateIds,
                                      Duration window,
                                      int maxCount) {

        String bloomKey = String.format(RedisKeyConstants.DISTINCT_BLOOM_KEY_PREFIX, userId);
        String zsetKey = String.format(RedisKeyConstants.DISTINCT_ZSET_KEY_PREFIX, userId);

        long expireAtMs = System.currentTimeMillis() + window.toMillis();
        long currentTimeMs = System.currentTimeMillis();

        String idsStr = candidateIds.stream()
                .map(String::valueOf)
                .collect(Collectors.joining(","));

        List<String> args = Arrays.asList(
                String.valueOf(expireAtMs),
                String.valueOf(currentTimeMs),
                String.valueOf(maxCount),
                idsStr
        );

        try {
            RScript rScript = RedissonUtils.getClient().getScript();
            List<Integer> result = rScript.eval(
                    RScript.Mode.READ_WRITE,
                    idDeduplicateScript,
                    RScript.ReturnType.MULTI,
                    Arrays.asList(bloomKey, zsetKey),
                    args
            );

            log.debug("Distributed deduplication completed: userId={}, candidates={}, result={}",
                    userId, candidateIds.size(), result.size());

            return result;

        } catch (Exception e) {
            log.error("Distributed deduplication failed: userId={}", userId, e);
            return Collections.emptyList();
        }
    }
}
