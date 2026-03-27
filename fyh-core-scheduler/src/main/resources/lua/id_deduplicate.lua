-- 布隆过滤器+ZSET去重脚本（毫秒级时间戳版本）
-- KEYS[1] = 布隆过滤器key
-- KEYS[2] = 用户ZSET key
-- ARGV[1] = 过期时间戳（Unix毫秒级时间戳）
-- ARGV[2] = 当前时间戳（Unix毫秒级时间戳）
-- ARGV[3] = 请求数量（最多返回多少个ID）
-- ARGV[4...] = ID列表（可多个参数，每个参数可以是逗号分隔的多个ID）

-- 参数验证
local bloomKey = KEYS[1]
local zsetKey = KEYS[2]
local expireAtMs = tonumber(ARGV[1])  -- 毫秒
local currentTimeMs = tonumber(ARGV[2])  -- 毫秒
local requestCount = tonumber(ARGV[3])

if not expireAtMs or not currentTimeMs or not requestCount then
    return redis.error_reply("参数缺失或非法")
end

if expireAtMs <= currentTimeMs then
    return redis.error_reply("过期时间戳必须大于当前时间戳")
end

-- 将毫秒转换为秒，用于TTL计算
local currentTimeSec = math.floor(currentTimeMs / 1000)
local expireAtSec = math.floor(expireAtMs / 1000)

-- 初始化过期时间
local function initExpire(key, expireAtSec)
    if redis.call("EXISTS", key) == 0 then
        local ttl_seconds = expireAtSec - currentTimeSec
        if ttl_seconds <= 0 then ttl_seconds = 1 end  -- 兜底1秒
        redis.call("EXPIRE", key, ttl_seconds)
    end
end

-- 初始化布隆过滤器和ZSET的过期时间
initExpire(bloomKey, expireAtSec)
initExpire(zsetKey, expireAtSec)

-- 解析ID列表
local allIds = {}
if #ARGV >= 4 then
    for i = 4, #ARGV do
        local arg = tostring(ARGV[i])
        -- 按逗号拆分字符串
        for idStr in string.gmatch(arg, '([^,]+)') do
            local cleanedId = idStr:gsub("%s+", ""):gsub('[\"]', '')
            if cleanedId ~= "" then
                table.insert(allIds, cleanedId)
            end
        end
    end
end

if #allIds == 0 then
    return {}  -- 没有传入ID，返回空数组
end

-- 批量处理通过的ID
local selected = {}
local idsToAdd = {}

for i, id in ipairs(allIds) do
    if #selected >= requestCount then
        break
    end

    -- 检查布隆过滤器
    local exists = redis.call("BF.EXISTS", bloomKey, id)
    if exists == 0 then
        -- 肯定不存在，可以加入
        table.insert(selected, id)
        table.insert(idsToAdd, id)

        -- 批量添加到布隆过滤器和ZSET
        if #idsToAdd >= 100 then  -- 每100个批量处理一次
            redis.call("BF.MADD", bloomKey, unpack(idsToAdd))
            for _, addId in ipairs(idsToAdd) do
                redis.call("ZADD", zsetKey, currentTimeMs, addId)  -- 使用毫秒作为分数
            end
            idsToAdd = {}
        end
    end
    -- 如果exists == 1，表示可能存在（有误判），跳过
end

-- 处理剩余未添加的ID
if #idsToAdd > 0 then
    -- 批量添加到布隆过滤器
    if #idsToAdd > 1 then
        redis.call("BF.MADD", bloomKey, unpack(idsToAdd))
    else
        redis.call("BF.ADD", bloomKey, idsToAdd[1])
    end

    -- 添加到ZSET
    for _, id in ipairs(idsToAdd) do
        redis.call("ZADD", zsetKey, currentTimeMs, id)  -- 使用毫秒作为分数
    end
end

-- 返回选中的ID列表
return selected