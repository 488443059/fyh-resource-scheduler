package io.github.fyh.core.constans;

public interface RedisKeyConstants {

    String ID_G_MAP_KEY_PREFIX = "fyh:id:map:%s";
    String ID_G_COUNT_KEY = "fyh:id:counter";

    String LOCK_ID_G_KEY_PREFIX = "lock:fyh:id:%s";

    String DISTINCT_BLOOM_KEY_PREFIX = "fyh:distinct:bloom:%s";
    String DISTINCT_ZSET_KEY_PREFIX = "fyh:distinct:zset:%s";

}
