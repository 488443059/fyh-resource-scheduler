package io.github.fyh.test.ad;

import io.github.fyh.test.examples.ad.AdResource;

import java.util.ArrayList;
import java.util.Date;
import java.util.List;

/**
 * 生成具有固定、可预测规则的数据，用于精确的集成测试断言。
 */
public class AdResourceGenerator {
    
    // 可配置的枚举值数组
    private static final String[] SUPPLIERS = {"supplier1", "supplier2", "supplier3"};
    private static final String[] PROVINCES = {"广东", "北京", "上海", "浙江", "江苏", "四川", "湖北", "湖南"};
    private static final String[] CITIES = {"深圳", "广州", "北京", "上海", "杭州", "南京", "成都", "武汉"};
    private static final Integer[] ISP = {1, 2, 3};
    
    // 过期时间的基础值（可配置）
    private static final long BASE_EXPIRE_TIMESTAMP = System.currentTimeMillis() + 86400000L; // 默认未来1天
    private static final long TIME_INCREMENT = 1000L; // 每条数据时间递增1秒
    
    /**
     * 生成用于初始加载（load）的确定性数据
     * 
     * @param count 生成的数据条数
     * @return 生成的资源列表
     */
    public static List<AdResource> generateForLoad(int count) {
        return generateForLoad(count, BASE_EXPIRE_TIMESTAMP);
    }
    
    /**
     * 生成用于初始加载（load）的确定性数据（可指定基础时间）
     * 
     * @param count 生成的数据条数
     * @param baseTimestamp 过期时间的基础时间戳
     * @return 生成的资源列表
     */
    public static List<AdResource> generateForLoad(int count, long baseTimestamp) {
        List<AdResource> resources = new ArrayList<>(count);
        
        for (int i = 1; i <= count; i++) { // 索引从1开始
            AdResource resource = new AdResource();
            
            // 1. 计算大组编号 (每10000条为一个大组)
            int groupIndex = (i - 1) / 10000 + 1;
            
            // 2. 生成各字段（遵循固定规则）
            resource.setAdId("n" + i);
            resource.setSupplier(SUPPLIERS[(i - 1) % SUPPLIERS.length]);
            
            // 过期时间 = 基础时间 + 索引递增
            long expireTimestamp = baseTimestamp + (i * TIME_INCREMENT);
            resource.setExpireTime(new Date(expireTimestamp));
            resource.setExpireTimestamp(expireTimestamp);
            
            // 初始状态：奇数为1，偶数为2
            resource.setStatus((i % 2 == 1) ? 1 : 2);
            resource.setProvinceName(PROVINCES[(i - 1) % PROVINCES.length]);
            resource.setCityName(CITIES[(i - 1) % CITIES.length]);
            resource.setIsp(ISP[(i - 1) % ISP.length]);
            
            resources.add(resource);
        }
        
        System.out.println("Generated " + count + " deterministic resources for LOAD operation");
        return resources;
    }
    
    /**
     * 生成用于刷新（refresh）操作的确定性数据
     * 基于原始加载数据，应用刷新规则（状态反转，供应商倒序等）
     * 
     * @param originalResources 原始加载的数据
     * @return 应用刷新规则后的数据
     */
    public static List<AdResource> generateForRefresh(List<AdResource> originalResources) {
        List<AdResource> refreshedResources = new ArrayList<>(originalResources.size());
        
        for (int i = 0; i < originalResources.size(); i++) {
            AdResource original = originalResources.get(i);
            int originalIndex = i + 1; // 恢复1-based索引
            
            AdResource refreshed = new AdResource();
            
            // 1. 不变字段
            refreshed.setAdId("n" + i);

            
            // 2. 供应商：从数组末尾开始循环（反转规则）
            int supplierIndex = (SUPPLIERS.length - 1) - ((originalIndex - 1) % SUPPLIERS.length);
            refreshed.setSupplier(SUPPLIERS[supplierIndex]);
            
            // 3. 时间：在原始时间上增加偏移（模拟续期）
            long newExpireTimestamp = original.getExpireTimestamp() + 86400000L; // 增加1天
            refreshed.setExpireTime(new Date(newExpireTimestamp));
            refreshed.setExpireTimestamp(newExpireTimestamp);
            
            // 4. 状态：反转规则 (1->2, 2->1)
            refreshed.setStatus(original.getStatus() == 1 ? 2 : 1);
            
            // 5. 省份和城市：保持不变（或可按需修改规则）
            refreshed.setProvinceName(original.getProvinceName());
            refreshed.setCityName(original.getCityName());
            
            // 6. ISP：从数组末尾开始循环（反转规则）
            int ispIndex = (ISP.length - 1) - ((originalIndex - 1) % ISP.length);
            refreshed.setIsp(ISP[ispIndex]);
            
            refreshedResources.add(refreshed);
        }
        
        System.out.println("Generated " + refreshedResources.size() + " deterministic resources for REFRESH operation");
        System.out.println("Refresh rules applied: status inverted, supplier/isp reversed, expiry extended by 1 day");
        return refreshedResources;
    }
    
    /**
     * 生成用于清理（clean）测试的混合有效期数据
     * 其中指定比例的数据为已过期
     * 
     * @param count 总数据条数
     * @param expiredRatio 过期数据的比例 (0.0-1.0)
     * @return 生成的资源列表
     */
    public static List<AdResource> generateForCleanup(int count, double expiredRatio) {
        List<AdResource> resources = new ArrayList<>(count);
        long currentTime = System.currentTimeMillis();
        int expiredCount = (int) (count * expiredRatio);
        
        for (int i = 1; i <= count; i++) {
            AdResource resource = new AdResource();
            

            resource.setAdId("n" + i);
            resource.setSupplier(SUPPLIERS[(i - 1) % SUPPLIERS.length]);
            
            // 过期时间规则：前expiredCount条为过期（过去时间），其余为有效（未来时间）
            long expireTimestamp;
            if (i <= expiredCount) {
                // 过期数据：当前时间 - 1天 - 递增
                expireTimestamp = currentTime - 86400000L - (i * TIME_INCREMENT);
            } else {
                // 有效数据：当前时间 + 1天 + 递增
                expireTimestamp = currentTime + 86400000L + (i * TIME_INCREMENT);
            }
            
            resource.setExpireTime(new Date(expireTimestamp));
            resource.setExpireTimestamp(expireTimestamp);
            resource.setStatus((i % 2 == 1) ? 1 : 2);
            resource.setProvinceName(PROVINCES[(i - 1) % PROVINCES.length]);
            resource.setCityName(CITIES[(i - 1) % CITIES.length]);
            resource.setIsp(ISP[(i - 1) % ISP.length]);
            
            resources.add(resource);
        }
        
        System.out.println("Generated " + count + " resources for CLEANUP operation");
        System.out.println("Expired: " + expiredCount + " (" + (expiredRatio * 100) + "%), Valid: " + (count - expiredCount));
        return resources;
    }
    
    /**
     * 打印数据样本（用于调试和验证规则）
     * 
     * @param resources 资源列表
     * @param sampleSize 打印的样本数量
     */
    public static void printSample(List<AdResource> resources, int sampleSize) {
        if (resources == null || resources.isEmpty()) {
            System.out.println("No resources to print");
            return;
        }
        
        System.out.println("\n=== Data Sample (First " + Math.min(sampleSize, resources.size()) + " items) ===");
        System.out.println("----------------------------------------------------------------------------------------------------------------------");
        
        for (int i = 0; i < Math.min(sampleSize, resources.size()); i++) {
            AdResource r = resources.get(i);
            System.out.printf("%d\t%s\t\t%d\t%s\t%s\t\t%d\t%d\t%s\t\t%s\t%d%n",
                i + 1,
                r.getAdId(),
                r.getSupplier(),
                r.getStatus(),
                r.getExpireTimestamp(),
                r.getProvinceName(),
                r.getCityName(),
                r.getIsp());
        }
    }
    
    /**
     * 验证数据生成的规则是否符合预期
     * 用于单元测试中验证生成器本身的正确性
     * 
     * @param count 测试数据量
     * @return 验证结果
     */
    public static boolean validateGenerationRules(int count) {
        List<AdResource> resources = generateForLoad(count);
        
        for (int i = 0; i < resources.size(); i++) {
            AdResource r = resources.get(i);
            int index = i + 1; // 1-based
            int groupIndex = (index - 1) / 10000 + 1;
            int portInGroup = ((index - 1) % 10000) + 1;
            
            // 验证规则
            
            if (!r.getAdId().equals("n" + index)) {
                System.err.println("Rule violation at index " + index + ": AdId expected n" + index + ", got " + r.getAdId());
                return false;
            }
            
            int expectedStatus = (index % 2 == 1) ? 1 : 2;
            if (r.getStatus() != expectedStatus) {
                System.err.println("Rule violation at index " + index + ": status expected " + expectedStatus + ", got " + r.getStatus());
                return false;
            }
        }
        
        System.out.println("✓ Generation rules validated for " + count + " items");
        return true;
    }
    
    /**
     * 主方法 - 演示使用
     */
    public static void main(String[] args) {
        // 1. 验证生成规则
        System.out.println("=== Validating Generation Rules ===");
        validateGenerationRules(100);
        
        // 2. 生成并打印加载数据样本
        System.out.println("\n=== Generating LOAD Data (20 items) ===");
        List<AdResource> loadData = generateForLoad(20);
        printSample(loadData, 10);
        
        // 3. 生成并打印刷新数据样本
        System.out.println("\n=== Generating REFRESH Data (based on first 10 items) ===");
        List<AdResource> refreshData = generateForRefresh(loadData.subList(0, 10));
        printSample(refreshData, 5);
        
        // 4. 生成清理测试数据
        System.out.println("\n=== Generating CLEANUP Data (20 items, 30% expired) ===");
        List<AdResource> cleanupData = generateForCleanup(20, 0.3);
        printSample(cleanupData, 8);
    }
}