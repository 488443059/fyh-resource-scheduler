# FYH Resource Scheduler

<div align="center">

[https://img.shields.io/badge/License-Apache 2.0-blue.svg](https://opensource.org/licenses/Apache-2.0)

[https://img.shields.io/badge/Java-21-orange.svg](https://openjdk.java.net/)

[https://img.shields.io/badge/Spring Boot-2.7.x-brightgreen.svg](https://spring.io/projects/spring-boot)

[https://img.shields.io/badge/Maven Central-1.0.0-blue.svg](https://search.maven.org/)

**高性能分布式资源调度框架 | High-Performance Distributed Resource Scheduling Framework**

🚀 基于 RoaringBitmap + Redis 的注解驱动资源调度解决方案

</div>

---

## 📖 项目简介

FYH Resource Scheduler 是一个**高性能、分布式、注解驱动的资源调度框架**，专为大规模资源管理和高并发场景设计。框架采用双索引架构实现读写分离，结合
RoaringBitmap 高效压缩和 Redis 分布式去重，能够在百万级数据规模下保持毫秒级查询响应。

灵感来源于生产环境中的资源管理需求，现已抽象为通用资源调度解决方案，适用于广告素材调度、内容推荐、任务分发等多个场景。

> **💡 项目说明**
>
> 本项目是从真实生产环境中抽象出来的通用框架，**目前仍处于早期阶段，距离完善还有很长的路要走**。
>
> - **生产验证**：核心算法和架构设计已在生产环境中得到验证，可支持**百万级数据规模下的毫秒级响应**
> - **抽象挑战**：从具体业务到通用框架的抽象过程中，可能存在考虑不周的地方，需要更多实际场景的检验
> - **完善空间**：当前实现提供了基础能力和设计思路，但在异常处理、监控告警、配置灵活性等方面还需要大量优化
> - **社区共建**：我们诚挚邀请大家一起来完善这个项目，无论是测试用例、文档改进、功能增强还是 Bug 修复，每一份贡献都弥足珍贵
>
> **如果您正在寻找一个成熟的商业级框架，建议谨慎评估；如果您愿意参与共建，为开源生态添砖加瓦，我们表示热烈欢迎！** 🚀

## 💭 设计理念

本框架的核心设计理念是**"提供思路，而非银弹"**：

1. **双索引架构** - 展示如何通过读写分离实现高并发
2. **RoaringBitmap 应用** - 演示如何使用高效数据结构降低内存占用
3. **分布式去重方案** - 提供 Bloom Filter + ZSet + Lua 脚本的实践
4. **注解驱动设计** - 如何让框架使用更优雅

我们相信，**理解设计思路比直接使用代码更重要**。您可以根据实际业务需求，参考本框架的设计模式，打造适合自己场景的解决方案。

---

## 🌟 核心特性

- **注解驱动** - 声明式配置，零 XML，5 分钟快速集成
- **双索引架构** - 读写分离设计，支持高并发无锁读取
- **分布式去重** - Bloom Filter + Lua 脚本保证强一致性
- **高效压缩** - RoaringBitmap 内存占用降低 90%+
- **多维过滤** - 支持等值、范围、分词等多种过滤方式
- **批量优化** - 批处理 + Pipeline 提升 Redis 性能
- **自动清理** - 定时清理过期数据，避免内存泄漏

---

## ⚡ 快速开始

### 前提条件

- JDK 21+
- Redis 5.0+（需要 Bloom Filter 模块）
- Spring Boot 2.7.x

### 1. 添加依赖

```
<dependency>
    <groupId>io.github.fyh</groupId>
    <artifactId>fyh-core-scheduler</artifactId>
    <version>1.0.0</version>
</dependency>
```

### 2. 启用框架

在主应用类上添加 `@EnableFyhScheduler`注解：

```
@SpringBootApplication
@EnableFyhScheduler
public class Application {
    public static void main(String[] args) {
        SpringApplication.run(Application.class, args);
    }
}
```

### 3. 最小化示例

**定义资源类：**

```
@Data
@FyhResource(name = "AdResource")
public class AdResource {
    @FyhDistinctKey
    private String nodeAd;
    @FyhEq(dimension = "supplier")
    private String supplier;
    @FyhRange(dimension = "expireTimestamp")
    private Long expireTimestamp;
    // ... 其他字段
}
```

**创建调度器：**

```
@Component
public class AdResourceScheduler extends AbstractDualIndexScheduler<AdResource> {
    public AdResourceScheduler(AnnotationParser parser) {
        super(AdResource.class, parser);
    }
}
```

**使用调度器：**

```
@Autowired
private AdResourceScheduler scheduler;

// 加载资源
scheduler.load(resources);

// 提取资源
ExtractSpec<AdResource> spec = new ExtractSpec<>();
spec.setCount(10);
List<AdResource> result = scheduler.extract(spec);
```

---

## 🏗️ 核心概念与架构

### 整体架构

```
┌─────────────────────────────────────────────────────────┐
│                 Application Layer                        │
│              (Your Business Logic)                       │
└─────────────────────────────────────────────────────────┘
                                ↓
┌─────────────────────────────────────────────────────────┐
│             FYH Resource Scheduler Core                  │
│  ┌──────────────┐  ┌──────────────┐  ┌──────────────┐  │
│  │   Scheduler  │  │    Index     │  │   Distinct   │  │
│  │  Coordinator │  │    Builder   │  │   Manager    │  │
│  └──────────────┘  └──────────────┘  └──────────────┘  │
│                    ↓            ↓            ↓          │
│  ┌──────────────────────────────────────────────────┐  │
│  │         Annotation Parser & Metadata             │  │
│  └──────────────────────────────────────────────────┘  │
└─────────────────────────────────────────────────────────┘
                     ↓                   ↓
           ┌───────────────────┴───────────────────┐
           ↓                                       ↓
   ┌───────────────────┐                 ┌───────────────────┐
   │    Local Cache    │                 │       Redis       │
   │  (ConcurrentMap)  │                 │ (Cluster/Sentinel)│
   │  - L1 ID Cache    │                 │  - L2 ID Cache    │
   │  - User Bitmap    │                 │  - Bloom Filter   │
   │  - Time Map       │                 │  - ZSET           │
   └───────────────────┘                 └───────────────────┘
```

### 双索引架构

框架采用读写分离的双索引设计，确保数据加载不影响查询性能：

```
读索引 (readIndex)            写索引 (writeIndex)
         ↓                             ↓
     用户查询   ←── swapLock ──→   数据加载
         ↓                             ↓
    RoaringBitmap                 RoaringBitmap
      eqIndex                        eqIndex
    rangeIndex                     rangeIndex
   resourceMap                    resourceMap
```

**三阶段加载流程：**

1. **Phase 1**: 在 writeIndex 上加载新数据（不影响读）
2. **Phase 2**: 原子性交换索引（加 swapLock 写锁）
3. **Phase 3**: 同步 writeIndex（确保一致性）

### 分布式去重方案

```
用户请求
        ↓
┌──────────────────────────────┐
│    Step 1: 本地预过滤        │
│    RoaringBitmap.andNot()    │
└──────────────────────────────┘
        ↓ (仍有候选数据)
┌──────────────────────────────┐
│    Step 2: Redis Lua 去重   │
│    - Bloom Filter 检查       │
│    - ZSET 记录时间戳         │
│    - 批量处理 (1000 IDs/batch)│
└──────────────────────────────┘
        ↓
┌──────────────────────────────┐
│    Step 3: 记录到本地缓存    │
│    用于后续快速过滤          │
└──────────────────────────────┘
```

---

## 📖 详细使用指南

### 注解系统详解

| 注解                | 作用      | 示例                                                  |
|-------------------|---------|-----------------------------------------------------|
| `@FyhResource`    | 标记资源类   | `@FyhResource(name = "user")`                       |
| `@FyhDistinctKey` | 指定去重键字段 | `@FyhDistinctKey private String userId;`            |
| `@FyhEq`          | 等值过滤维度  | `@FyhEq(dimension = "status")`                      |
| `@FyhRange`       | 范围过滤维度  | `@FyhRange(dimension = "age", type = LONG)`         |
| `@FyhTokenize`    | 分词维度    | `@FyhTokenize(dimension = "tags", delimiter = ",")` |
| `@FyhRefresh`     | 刷新检测字段  | `@FyhRefresh private Long updateTime;`              |

### API 与核心类

**过滤器类型：**

```
// 等值过滤
Filter.eq("supplier", "阿里云");

// 范围过滤
Filter.range("expireTimestamp", minTime, maxTime);

// 分词过滤（支持多值 OR/AND）
Filter.tokenize("tags", "北京，上海", ",", OperatorType.OR);

// 组合过滤
List<Filter> filters = Arrays.asList(
    Filter.eq("status", 1),
    Filter.range("age", 18, 30),
    Filter.tokenize("city", "北京，上海", ",", OperatorType.OR)
);
```

**提取规格：**

```
ExtractSpec<T> spec = new ExtractSpec<>();
spec.setUserId(1L); // 用户 ID（去重用）
spec.setCount(100); // 提取数量
spec.setDistinct(true); // 启用分布式去重
spec.setLocalDistinct(false); // 仅本地去重
spec.setDistinctWindow(Duration.ofHours(24)); // 去重时间窗口
spec.setFilters(filters); // 过滤条件列表
```

### 配置说明

**application.yml:**

```
fyh:
  scheduler:
    distributed-distinct-enabled: true
    id-storage-time: 7
    refresh-local-distinct-time: 60
    read-lock-timeout: 5
    write-lock-timeout: 20
    lua-batch-size: 1000
    lua-max-batches: 5

spring:
  redis:
    host: localhost
    port: 6379
    password: your_password
    database: 0
```

**Redis 要求：**

- **Redis 版本**: 5.0+（需要 Bloom Filter 模块）
- **推荐部署**: Cluster 或 Sentinel 模式
- **内存建议**: 根据数据量，建议 4GB+

### 使用示例

**基础用法：**

```
List<AdResource> resources = loadFromDatabase();
scheduler.load(resources);

ExtractSpec<AdResource> spec = new ExtractSpec<>();
spec.setCount(10);
List<AdResource> result = scheduler.extract(spec);
```

**带过滤条件：**

```
ExtractSpec<AdResource> spec = new ExtractSpec<>();
spec.setCount(50);

List<Filter> filters = new ArrayList<>();
filters.add(Filter.eq("status", 1));
filters.add(Filter.eq("supplier", "阿里云"));
filters.add(Filter.range("expireTimestamp", System.currentTimeMillis(), Long.MAX_VALUE));

spec.setFilters(filters);
List<AdResource> result = scheduler.extract(spec);
```

**分布式去重：**

```
ExtractSpec<AdResource> spec = new ExtractSpec<>();
spec.setUserId(userId);
spec.setCount(100);
spec.setDistinct(true);
spec.setDistinctWindow(Duration.ofHours(24));

List<AdResource> result = scheduler.extract(spec);
```

**Tokenize 多值过滤：**

```
ExtractSpec<AdResource> spec = new ExtractSpec<>();
spec.setCount(50);

List<Filter> filters = new ArrayList<>();
filters.add(Filter.tokenize("provinceName", "北京，上海", ",", OperatorType.OR));
filters.add(Filter.tokenize("tags", "高速，稳定", ",", OperatorType.AND));

spec.setFilters(filters);
List<AdResource> result = scheduler.extract(spec);
```

**增量刷新：**

```
List<AdResource> updatedResources = getUpdatedResources();
scheduler.refresh(updatedResources);
scheduler.refreshLocalDistinct();
```

---

## 📊 性能与基准

### 基准测试（百万级数据）

```
====================================================================================================
主动综合测试报告
====================================================================================================

阶段: 灵活清理
------------------------------------------------------------
操作                   状态           耗时(ms)       数据量        验证结果                          
------------------------------------------------------------
CLEAN_MULTI          ✓ 通过         15           -                                        
CLEAN_MULTI          ✓ 通过         16           -                                        
CLEAN_MULTI          ✓ 通过         15           -                                        

阶段: 查询验证
------------------------------------------------------------
操作                   状态           耗时(ms)       数据量        验证结果                          
------------------------------------------------------------
EXTRACT_WITH_FILTER  ✓ 通过         72           -                                        
EXTRACT_WITH_FILTER  ✓ 通过         10           -                                        
EXTRACT_WITH_FILTER  ✓ 通过         17           -          验证通过: 广东省数据已被成功清理             
EXTRACT_WITH_FILTER  ✓ 通过         15           -                                        
EXTRACT_WITH_FILTER  ✓ 通过         16           -          验证通过: 深圳市数据已被成功清理             
EXTRACT_WITH_FILTER  ✓ 通过         15           -                                        
EXTRACT_WITH_FILTER  ✓ 通过         16           -          验证通过: 广东省数据已被清理               
EXTRACT_WITH_FILTER  ✓ 通过         16           -          验证通过: 浙江省数据已被清理               
EXTRACT_WITH_FILTER  ✓ 通过         15           -                                        
EXTRACT_WITH_FILTER  ✓ 通过         16           -          验证通过: 深圳市数据已被清理               
EXTRACT_WITH_FILTER  ✓ 通过         16           -          验证通过: 广州市数据已被清理               
EXTRACT_WITH_FILTER  ✓ 通过         16           -                                        
EXTRACT_WITH_FILTER  ✓ 通过         17           -          验证通过: 所有状态为2数据已被清理            
EXTRACT_WITH_FILTER  ✓ 通过         17           -          验证通过: 返回空结果，符合预期              
EXTRACT_WITH_FILTER  ✓ 通过         32           100                                      

阶段: 分批清理
------------------------------------------------------------
操作                   状态           耗时(ms)       数据量        验证结果                          
------------------------------------------------------------
CLEAN_PROVINCE_广东    ✓ 通过         359          -                                        
CLEAN_CITY_深圳        ✓ 通过         14           -                                        

阶段: 基础准备
------------------------------------------------------------
操作                   状态           耗时(ms)       数据量        验证结果                          
------------------------------------------------------------
LOAD                 ✓ 通过         16,548       1000000                                  
REFRESH              ✓ 通过         28,744       1000000                                  

阶段: 全部清理
------------------------------------------------------------
操作                   状态           耗时(ms)       数据量        验证结果                          
------------------------------------------------------------
CLEAN_ALL            ✓ 通过         667          -                                        

====================================================================================================
测试统计:
====================================================================================================
总测试步骤: 25 个
通过步骤: 25 个
失败步骤: 0 个
通过率: 100.00%
总耗时: 47,366 ms
```

---

## 🔧 进阶主题

### 自定义 ID 生成策略

```
```

### 监听器扩展

```
```

### 监控指标集成

```
```

### 配置调优建议

1. **小数据量场景**：关闭分布式去重以提升性能
2. **高并发读取**：适当增加本地缓存大小
3. **数据更新频繁**：缩短刷新间隔，降低 `refresh-time`
4. **内存敏感**：使用 RoaringBitmap 压缩，可减少 90%+ 内存占用

---

## 🎯 适用场景

### ✅ 推荐使用

- **广告素材调度** - 避免重复展示，控制曝光频次
- **内容推荐系统** - 文章、视频去重，个性化推荐
- **任务分发系统** - 分布式任务分配，防止重复执行
- **优惠券发放** - 防重复领取，库存管理
- **题库/试卷系统** - 按难度、知识点组卷，避免重复题目

---

## ❓ 常见问题

### Q1: 如何选择本地去重还是分布式去重？

- **本地去重**：适合单机部署或对全局去重要求不高的场景
- **分布式去重**：适合集群部署，需要保证全局唯一性的场景

### Q2: RoaringBitmap 的优势是什么？

RoaringBitmap 是一种压缩位图数据结构，相比传统 HashSet：

- 内存占用减少 90%+
- 支持高效的位运算（AND、OR、NOT）
- 查询性能接近 O(1)

### Q3: 框架支持哪些过滤类型？

- 等值过滤（EQ）
- 范围过滤（Range）
- 分词过滤（Tokenize）
- 组合过滤（AND/OR）

### Q4: 如何监控框架运行状态？

- 还待开发

### Q5: 数据更新后如何刷新？

1. 全量刷新：`scheduler.load(newResources)`
2. 增量刷新：`scheduler.refresh(updatedResources)`

---

## 📄 版本与路线图

### 当前版本：v1.0.0

- 支持注解驱动的资源定义
- 实现双索引架构
- 集成分布式去重

### 路线图

- [ ]  支持 SQL 表达式过滤
- [ ]  集成更多缓存后端（如 Caffeine）
- [ ]  提供 Web 管理控制台
- [ ]  提供完整监控指标
- [ ]  支持动态扩缩容

---

## 👥 如何贡献

我们欢迎社区贡献！参与方式：

1. **报告问题**：在 GitHub Issues 提交 Bug 或功能请求
2. **提交代码**：Fork 仓库，创建功能分支，提交 Pull Request
3. **改进文档**：帮助完善文档或翻译
4. **分享案例**：分享使用框架的成功案例

**开发流程：**

1. Fork 本仓库
2. 创建功能分支 (`git checkout -b feature/AmazingFeature`)
3. 提交更改 (`git commit -m 'Add some AmazingFeature'`)
4. 推送到分支 (`git push origin feature/AmazingFeature`)
5. 开启 Pull Request

**代码规范：**

- 遵循 Google Java 代码风格
- 添加单元测试
- 更新相关文档

---

## 📄 许可证

本项目采用 Apache License 2.0 开源许可证，详情请参阅 [LICENSE]()。

---

## 🙏 致谢

感谢以下开源项目的贡献：

- [RoaringBitmap](https://github.com/RoaringBitmap/RoaringBitmap)高效位图压缩库
- [Spring Boot](https://spring.io/projects/spring-boot)Java 应用框架
- [Redis](https://redis.io/)内存数据存储
- [Lettuce](https://lettuce.io/)Redis 客户端

---

## 📞 联系方式

- **GitHub Issues**: [问题反馈](https://github.com/488443059/fyh-resource-scheduler/issues)
- **邮箱**: 488443059@qq.com
- **文档**: [在线文档]()

---

<div align="center">

如果这个项目对您有帮助，请给我们一个 ⭐️！

</div>