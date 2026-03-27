package io.github.fyh.core.utils;

import cn.hutool.extra.spring.SpringUtil;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;
import org.redisson.api.*;
import org.springframework.core.io.ClassPathResource;
import org.springframework.util.StreamUtils;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * redis 工具类
 *
 * @author peak
 * @since 2024-12-7
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
@SuppressWarnings(value = {"unchecked", "rawtypes"})
public class RedissonUtils {

    private static final RedissonClient CLIENT = SpringUtil.getBean(RedissonClient.class);

    /**
     * 分布式限流
     *
     * @param key          限流 key，如 "rate_limit:user:10086"
     * @param rateType     限流模式：OVERALL（令牌桶） / PER_CLIENT（漏桶）
     * @param rate         令牌生成速率（单位时间内产生的令牌数）
     * @param rateInterval 时间间隔数值
     * @param expireTime   过期时间 单位秒 默认60秒
     * @param waitTime     最多等待时间（秒），0 表示立即返回
     * @param timeUnit     时间间隔单位（自动转为秒级过期）
     * @return >0: 获取成功，剩余令牌数（目前返回 1）； -1: 被限流； -2: 系统异常
     */
    public static long tryAcquire(String key, RateType rateType, int rate, int rateInterval, long expireTime, long waitTime, TimeUnit timeUnit) {
        if (key == null || key.trim().isEmpty()) {
            return -2L;
        }
        if (rate <= 0 || rateInterval <= 0) {
            return -2L;
        }

        try {
            RRateLimiter rateLimiter = getOrCreateRateLimiter(key, rateType, rate, rateInterval, expireTime, timeUnit);

            boolean acquired;
            if (waitTime > 0) {
                acquired = rateLimiter.tryAcquire(1, waitTime, TimeUnit.SECONDS);
            } else {
                acquired = rateLimiter.tryAcquire();
            }

            return acquired ? 1L : -1L;

        } catch (Exception e) {
            return -2L;
        }
    }


    /**
     * 获取或创建限流器，带配置缓存和自动过期
     */
    private static RRateLimiter getOrCreateRateLimiter(String key, RateType rateType, int rate, int rateInterval, long expireTime, TimeUnit timeUnit) {
        RRateLimiter rateLimiter = CLIENT.getRateLimiter(key);
        long rateIntervalSeconds = timeUnit.toSeconds(rateInterval);
        long expireTimeSeconds = timeUnit.toSeconds(expireTime);

        if (!rateLimiter.isExists()) {
            boolean success = rateLimiter.trySetRate(rateType, rate, rateIntervalSeconds, RateIntervalUnit.SECONDS);
            if (!success) {
                throw new IllegalStateException("Failed to set rate for key: " + key);
            }
            rateLimiter.expire(expireTimeSeconds, TimeUnit.SECONDS);
            return rateLimiter;
        }

        RateLimiterConfig config = rateLimiter.getConfig();
        if (config != null
                && config.getRateType() == rateType
                && Objects.equals(config.getRate(), (long) rate)
                && Objects.equals(config.getRateInterval(), rateIntervalSeconds)) {
            return rateLimiter;
        }

        rateLimiter.setRate(rateType, rate, rateIntervalSeconds, RateIntervalUnit.SECONDS);
        rateLimiter.expire(expireTimeSeconds, TimeUnit.SECONDS);
        return rateLimiter;
    }

    /**
     * 获取客户端实例
     */
    public static RedissonClient getClient() {
        return CLIENT;
    }

    /**
     * 发布通道消息
     *
     * @param channelKey 通道key
     * @param msg        发送数据
     * @param consumer   自定义处理
     */
    public static <T> void publish(String channelKey, T msg, Consumer<T> consumer) {
        RTopic topic = CLIENT.getTopic(channelKey);
        topic.publish(msg);
        consumer.accept(msg);
    }

    /**
     * 发布消息到指定的频道
     *
     * @param channelKey 通道key
     * @param msg        发送数据
     */
    public static <T> void publish(String channelKey, T msg) {
        RTopic topic = CLIENT.getTopic(channelKey);
        topic.publish(msg);
    }

    /**
     * 订阅通道接收消息
     *
     * @param channelKey 通道key
     * @param clazz      消息类型
     * @param consumer   自定义处理
     */
    public static <T> void subscribe(String channelKey, Class<T> clazz, Consumer<T> consumer) {
        RTopic topic = CLIENT.getTopic(channelKey);
        topic.addListener(clazz, (channel, msg) -> consumer.accept(msg));
    }

    /**
     * 缓存基本的对象，Integer、String、实体类等
     *
     * @param key   缓存的键值
     * @param value 缓存的值
     */
    public static <T> void setCacheObject(final String key, final T value) {
        setCacheObject(key, value, false);
    }

    /**
     * 缓存基本的对象，保留当前对象 TTL 有效期
     *
     * @param key       缓存的键值
     * @param value     缓存的值
     * @param isSaveTtl 是否保留TTL有效期(例如: set之前ttl剩余90 set之后还是为90)
     * @since Redis 6.X 以上使用 setAndKeepTTL 兼容 5.X 方案
     */
    public static <T> void setCacheObject(final String key, final T value, final boolean isSaveTtl) {
        RBucket<T> bucket = CLIENT.getBucket(key);
        if (isSaveTtl) {
            try {
                bucket.setAndKeepTTL(value);
            } catch (Exception e) {
                long timeToLive = bucket.remainTimeToLive();
                if (timeToLive == -1) {
                    setCacheObject(key, value);
                } else {
                    setCacheObject(key, value, Duration.ofMillis(timeToLive));
                }
            }
        } else {
            bucket.set(value);
        }
    }

    /**
     * 缓存基本的对象，Integer、String、实体类等
     *
     * @param key      缓存的键值
     * @param value    缓存的值
     * @param duration 时间
     */
    public static <T> void setCacheObject(final String key, final T value, final Duration duration) {
        RBatch batch = CLIENT.createBatch();
        RBucketAsync<T> bucket = batch.getBucket(key);
        bucket.setAsync(value);
        bucket.expireAsync(duration);
        batch.execute();
    }

    /**
     * 如果不存在则设置 并返回 true 如果存在则返回 false
     *
     * @param key   缓存的键值
     * @param value 缓存的值
     * @return set成功或失败
     */
    public static <T> boolean setObjectIfAbsent(final String key, final T value, final Duration duration) {
        RBucket<T> bucket = CLIENT.getBucket(key);
        return bucket.setIfAbsent(value, duration);
    }

    /**
     * 注册对象监听器
     * <p>
     * key 监听器需开启 `notify-keyspace-events` 等 redis 相关配置
     *
     * @param key      缓存的键值
     * @param listener 监听器配置
     */
    public static <T> void addObjectListener(final String key, final ObjectListener listener) {
        RBucket<T> result = CLIENT.getBucket(key);
        result.addListener(listener);
    }

    /**
     * 设置有效时间
     *
     * @param key     Redis键
     * @param timeout 超时时间
     * @return true=设置成功；false=设置失败
     */
    public static boolean expire(final String key, final long timeout) {
        return expire(key, Duration.ofSeconds(timeout));
    }

    /**
     * 设置有效时间
     *
     * @param key      Redis键
     * @param duration 超时时间
     * @return true=设置成功；false=设置失败
     */
    public static boolean expire(final String key, final Duration duration) {
        RBucket rBucket = CLIENT.getBucket(key);
        return rBucket.expire(duration);
    }

    /**
     * 获得缓存的基本对象。
     *
     * @param key 缓存键值
     * @return 缓存键值对应的数据
     */
    public static <T> T getCacheObject(final String key) {
        RBucket<T> rBucket = CLIENT.getBucket(key);
        return rBucket.get();
    }

    /**
     * 获得key剩余存活时间
     *
     * @param key 缓存键值
     * @return 剩余存活时间
     */
    public static <T> long getTimeToLive(final String key) {
        RBucket<T> rBucket = CLIENT.getBucket(key);
        return rBucket.remainTimeToLive();
    }

    /**
     * 删除单个对象
     *
     * @param key 缓存的键值
     */
    public static boolean deleteObject(final String key) {
        return CLIENT.getBucket(key).delete();
    }

    /**
     * 删除集合对象
     *
     * @param collection 多个对象
     */
    public static void deleteObject(final Collection collection) {
        RBatch batch = CLIENT.createBatch();
        collection.forEach(t -> {
            batch.getBucket(t.toString()).deleteAsync();
        });
        batch.execute();
    }

    /**
     * 检查缓存对象是否存在
     *
     * @param key 缓存的键值
     */
    public static boolean isExistsObject(final String key) {
        return CLIENT.getBucket(key).isExists();
    }

    /**
     * 缓存List数据
     *
     * @param key      缓存的键值
     * @param dataList 待缓存的List数据
     * @return 缓存的对象
     */
    public static <T> boolean setCacheList(final String key, final List<T> dataList) {
        RList<T> rList = CLIENT.getList(key);
        return rList.addAll(dataList);
    }

    /**
     * 追加缓存List数据
     *
     * @param key  缓存的键值
     * @param data 待缓存的数据
     * @return 缓存的对象
     */
    public static <T> boolean addCacheList(final String key, final T data) {
        RList<T> rList = CLIENT.getList(key);
        return rList.add(data);
    }

    /**
     * 注册List监听器
     * <p>
     * key 监听器需开启 `notify-keyspace-events` 等 redis 相关配置
     *
     * @param key      缓存的键值
     * @param listener 监听器配置
     */
    public static <T> void addListListener(final String key, final ObjectListener listener) {
        RList<T> rList = CLIENT.getList(key);
        rList.addListener(listener);
    }

    /**
     * 获得缓存的list对象
     *
     * @param key 缓存的键值
     * @return 缓存键值对应的数据
     */
    public static <T> List<T> getCacheList(final String key) {
        RList<T> rList = CLIENT.getList(key);
        return rList.readAll();
    }

    /**
     * 获得缓存的list对象(范围)
     *
     * @param key  缓存的键值
     * @param form 起始下标
     * @param to   截止下标
     * @return 缓存键值对应的数据
     */
    public static <T> List<T> getCacheListRange(final String key, int form, int to) {
        RList<T> rList = CLIENT.getList(key);
        return rList.range(form, to);
    }

    /**
     * 缓存Set
     *
     * @param key     缓存键值
     * @param dataSet 缓存的数据
     * @return 缓存数据的对象
     */
    public static <T> boolean setCacheSet(final String key, final Set<T> dataSet) {
        RSet<T> rSet = CLIENT.getSet(key);
        return rSet.addAll(dataSet);
    }

    /**
     * 删除缓存set数据
     *
     * @param key  缓存键值
     * @param data 待缓存的数据
     * @return 缓存数据的对象
     */
    public static <T> boolean removeCacheSet(final String key, final T data) {
        RSet<T> rSet = CLIENT.getSet(key);
        return rSet.remove(data);
    }

    /**
     * 清空缓存set数据
     *
     * @param key 缓存键值
     * @return 缓存数据的对象
     */
    public static <T> void removeCacheSetAll(final String key) {
        RSet<T> rSet = CLIENT.getSet(key);
        rSet.clear();
    }


    /**
     * 追加缓存Set数据
     *
     * @param key  缓存的键值
     * @param data 待缓存的数据
     * @return 缓存的对象
     */
    public static <T> boolean addCacheSet(final String key, final T data) {
        RSet<T> rSet = CLIENT.getSet(key);
        return rSet.add(data);
    }

    /**
     * 注册Set监听器
     * <p>
     * key 监听器需开启 `notify-keyspace-events` 等 redis 相关配置
     *
     * @param key      缓存的键值
     * @param listener 监听器配置
     */
    public static <T> void addSetListener(final String key, final ObjectListener listener) {
        RSet<T> rSet = CLIENT.getSet(key);
        rSet.addListener(listener);
    }

    /**
     * 获得缓存的set
     *
     * @param key 缓存的key
     * @return set对象
     */
    public static <T> Set<T> getCacheSet(final String key) {
        RSet<T> rSet = CLIENT.getSet(key);
        return rSet.readAll();
    }

    /**
     * 缓存Map
     *
     * @param key     缓存的键值
     * @param dataMap 缓存的数据
     */
    public static <T> void setCacheMap(final String key, final Map<String, T> dataMap) {
        if (dataMap != null) {
            RMap<String, T> rMap = CLIENT.getMap(key);
            rMap.putAll(dataMap);
        }
    }

    /**
     * 清空缓存Map
     *
     * @param key 缓存的键值
     */
    public static <T> void removeCacheMapAll(final String key) {
        RMap<String, T> rMap = CLIENT.getMap(key);
        rMap.clear();
    }

    /**
     * 注册Map监听器
     * <p>
     * key 监听器需开启 `notify-keyspace-events` 等 redis 相关配置
     *
     * @param key      缓存的键值
     * @param listener 监听器配置
     */
    public static <T> void addMapListener(final String key, final ObjectListener listener) {
        RMap<String, T> rMap = CLIENT.getMap(key);
        rMap.addListener(listener);
    }

    /**
     * 获得缓存的Map
     *
     * @param key 缓存的键值
     * @return map对象
     */
    public static <T> Map<String, T> getCacheMap(final String key) {
        RMap<String, T> rMap = CLIENT.getMap(key);
        return rMap.getAll(rMap.keySet());
    }

    /**
     * 获得缓存Map的key列表
     *
     * @param key 缓存的键值
     * @return key列表
     */
    public static <T> Set<String> getCacheMapKeySet(final String key) {
        RMap<String, T> rMap = CLIENT.getMap(key);
        return rMap.keySet();
    }

    /**
     * 往Hash中存入数据
     *
     * @param key   Redis键
     * @param hKey  Hash键
     * @param value 值
     */
    public static <T> void setCacheMapValue(final String key, final String hKey, final T value) {
        RMap<String, T> rMap = CLIENT.getMap(key);
        rMap.put(hKey, value);
    }

    /**
     * 删除hash中的键
     *
     * @param key  Redis键
     * @param hKey Hash键
     */
    public static <T> void removeCacheMapKey(final String key, final String hKey) {
        RMap<String, T> rMap = CLIENT.getMap(key);
        rMap.remove(hKey);
    }

    /**
     * 获取Hash中的数据
     *
     * @param key  Redis键
     * @param hKey Hash键
     * @return Hash中的对象
     */
    public static <T> T getCacheMapValue(final String key, final String hKey) {
        RMap<String, T> rMap = CLIENT.getMap(key);
        return rMap.get(hKey);
    }

    /**
     * 删除Hash中的数据
     *
     * @param key  Redis键
     * @param hKey Hash键
     * @return Hash中的对象
     */
    public static <T> T delCacheMapValue(final String key, final String hKey) {
        RMap<String, T> rMap = CLIENT.getMap(key);
        return rMap.remove(hKey);
    }

    /**
     * 删除Hash中的数据
     *
     * @param key   Redis键
     * @param hKeys Hash键
     */
    public static <T> void delMultiCacheMapValue(final String key, final Set<String> hKeys) {
        RBatch batch = CLIENT.createBatch();
        RMapAsync<String, T> rMap = batch.getMap(key);
        for (String hKey : hKeys) {
            rMap.removeAsync(hKey);
        }
        batch.execute();
    }

    /**
     * 获取多个Hash中的数据
     *
     * @param key   Redis键
     * @param hKeys Hash键集合
     * @return Hash对象集合
     */
    public static <K, V> Map<K, V> getMultiCacheMapValue(final String key, final Set<K> hKeys) {
        RMap<K, V> rMap = CLIENT.getMap(key);
        return rMap.getAll(hKeys);
    }

    /**
     * 设置原子值
     *
     * @param key   Redis键
     * @param value 值
     */
    public static void setAtomicValue(String key, long value) {
        RAtomicLong atomic = CLIENT.getAtomicLong(key);
        atomic.set(value);
    }

    /**
     * 获取原子值
     *
     * @param key Redis键
     * @return 当前值
     */
    public static long getAtomicValue(String key) {
        RAtomicLong atomic = CLIENT.getAtomicLong(key);
        return atomic.get();
    }

    /**
     * 递增原子值
     *
     * @param key Redis键
     * @return 当前值
     */
    public static long incrAtomicValue(String key) {
        RAtomicLong atomic = CLIENT.getAtomicLong(key);
        return atomic.incrementAndGet();
    }

    /**
     * 递减原子值
     *
     * @param key Redis键
     * @return 当前值
     */
    public static long decrAtomicValue(String key) {
        RAtomicLong atomic = CLIENT.getAtomicLong(key);
        return atomic.decrementAndGet();
    }

    /**
     * 获得缓存的基本对象列表(全局匹配忽略租户 自行拼接租户id)
     *
     * @param pattern 字符串前缀
     * @return 对象列表
     */
    @Deprecated
    public static Collection<String> keys(final String pattern) {
        Stream<String> stream = CLIENT.getKeys().getKeysStreamByPattern(pattern);
        return stream.collect(Collectors.toList());
    }

    /**
     * 删除缓存的基本对象列表(全局匹配忽略租户 自行拼接租户id)
     *
     * @param pattern 字符串前缀
     */
    public static void deleteKeys(final String pattern) {
        CLIENT.getKeys().deleteByPattern(pattern);
    }

    /**
     * 检查redis中是否存在key
     *
     * @param key 键
     */
    public static Boolean hasKey(String key) {
        RKeys rKeys = CLIENT.getKeys();
        return rKeys.countExists(key) > 0;
    }

    /**
     * 添加 zset 值
     */
    public static <T> void setSortedSetValue(String key, double score, T value) {
        RScoredSortedSet<T> scoredSortedSet = CLIENT.getScoredSortedSet(key);
        scoredSortedSet.add(score, value);
    }


    /**
     * 获取分数范围的值
     *
     * @param key   Redis键
     * @param start 起始分数
     * @param end   结束分数
     * @param <T>   值类型
     * @return 指定分数范围内的元素集合
     */
    public static <T> Collection<T> getSortedSetRange(String key, double start, double end) {
        RScoredSortedSet<T> scoredSortedSet = CLIENT.getScoredSortedSet(key);
        return scoredSortedSet.valueRange(start, true, end, true);
    }

    /**
     * 删除分数范围的值
     *
     * @param key   Redis键
     * @param start 起始分数
     * @param end   结束分数
     * @param <T>   值类型
     */
    public static <T> void removeRangeByScore(String key, double start, double end) {
        RScoredSortedSet<T> scoredSortedSet = CLIENT.getScoredSortedSet(key);
        scoredSortedSet.removeRangeByScore(start, true, end, true);
    }

    /**
     * Remove element from sorted set
     *
     * @param key   Redis key
     * @param value Element value
     */
    public static <T> void zRemove(String key, T value) {
        RScoredSortedSet<T> scoredSortedSet = CLIENT.getScoredSortedSet(key);
        scoredSortedSet.remove(value);
    }

    /**
     * Check if element is member of sorted set
     *
     * @param key   Redis key
     * @param value Element value
     * @return true if element exists in sorted set
     */
    public static <T> boolean zIsMember(String key, T value) {
        RScoredSortedSet<T> scoredSortedSet = CLIENT.getScoredSortedSet(key);
        return scoredSortedSet.contains(value);
    }

    /**
     * Get all members from sorted set
     *
     * @param key Redis key
     * @return Set of all members
     */
    public static Set<String> zAllMembers(String key) {
        RScoredSortedSet<String> scoredSortedSet = CLIENT.getScoredSortedSet(key);
        return new HashSet<>(scoredSortedSet.readAll());
    }

    /**
     * 批量设置缓存对象
     *
     * @param keyValueMap 键值对映射
     */
    public static void batchSetCacheObject(Map<String, Object> keyValueMap) {
        if (keyValueMap == null || keyValueMap.isEmpty()) {
            return;
        }
        RBatch batch = CLIENT.createBatch();
        keyValueMap.forEach((key, value) -> {
            RBucketAsync<Object> bucket = batch.getBucket(key);
            bucket.setAsync(value);
        });
        batch.execute();
    }

    /**
     * 批量设置缓存对象（带过期时间）
     *
     * @param keyValueMap 键值对映射
     * @param duration    过期时间
     */
    public static void batchSetCacheObject(Map<String, Object> keyValueMap, Duration duration) {
        if (keyValueMap == null || keyValueMap.isEmpty()) {
            return;
        }
        RBatch batch = CLIENT.createBatch();
        keyValueMap.forEach((key, value) -> {
            RBucketAsync<Object> bucket = batch.getBucket(key);
            bucket.setAsync(value);
            bucket.expireAsync(duration);
        });
        batch.execute();
    }

    public static RLock getLock(String key) {
        return CLIENT.getLock(key);
    }

    public static String readLuaScript(String scriptPath) {
        try {
            ClassPathResource resource = new ClassPathResource(scriptPath);
            return StreamUtils.copyToString(resource.getInputStream(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new RuntimeException("无法读取Lua脚本: " + scriptPath);
        }
    }
}
