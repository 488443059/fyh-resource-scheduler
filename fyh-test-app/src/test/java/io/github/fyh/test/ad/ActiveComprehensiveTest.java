package io.github.fyh.test.ad;

import io.github.fyh.core.filter.Filter;
import io.github.fyh.core.filter.OperatorType;
import io.github.fyh.test.config.CommonResult;
import io.github.fyh.test.controller.ad.vo.ExtractRequestVO;
import io.github.fyh.test.examples.ad.AdResource;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.*;
import org.springframework.web.client.RestTemplate;

import java.text.SimpleDateFormat;
import java.util.*;
import java.util.stream.Collectors;

/**
 * 测试流程：分阶段清理 + 多维度查询 + 状态验证
 * 特点：模拟真实运维场景，主动发起多轮清理和查询，验证系统在各种操作下的行为
 */
public class ActiveComprehensiveTest {

    // REST API 地址配置
    private static final String BASE_URL = "http://localhost:8080/api/test";
    private static final String LOAD_URL = BASE_URL + "/load";
    private static final String REFRESH_URL = BASE_URL + "/refresh";
    private static final String CLEAN_URL = BASE_URL + "/clean";
    private static final String EXTRACT_URL = BASE_URL + "/extract";

    // 测试配置
    private static final int DEFAULT_DATA_COUNT = 1000000; // 生成10000条数据
    private static final int EXTRACT_COUNT = 100; // 每次提取100条
    private static final Long USER_ID = 10086L;
    private static final boolean LOCAL_DISTINCT = false;
    private static final boolean DISTINCT = false;

    private static final RestTemplate restTemplate = new RestTemplate();
    private static final ObjectMapper objectMapper = new ObjectMapper()
            .configure(SerializationFeature.FAIL_ON_EMPTY_BEANS, false)
            .setDateFormat(new SimpleDateFormat("yyyy-MM-dd HH:mm:ss"));

    // 测试结果记录
    private static class TestStep {
        String stage;
        String action;
        long startTime;
        long endTime;
        boolean success;
        String message;
        Object data;
        int dataCount;
        int expectedCount;
        String verification;

        TestStep(String stage, String action) {
            this.stage = stage;
            this.action = action;
        }

        long getDuration() {
            return endTime - startTime;
        }
    }

    public static void main(String[] args) {
        int dataCount = parseDataCountFromArgs(args);
        System.out.println("=".repeat(80));
        System.out.println("Ad业务 - 主动综合测试");
        System.out.println("=".repeat(80));
        System.out.println("测试配置: 加载" + dataCount + "条数据");
        System.out.println("测试时间: " + new Date());
        System.out.println("=".repeat(80));

        List<TestStep> testSteps = new ArrayList<>();

        try {
            // 阶段1: 基础准备
            System.out.println("\n" + "=".repeat(60));
            System.out.println("阶段1: 基础准备");
            System.out.println("=".repeat(60));
            
            // 1.1 LOAD
            TestStep loadStep = executeLoadStep(dataCount);
            testSteps.add(loadStep);
            if (!loadStep.success) {
                return;
            }

            // 1.2 REFRESH
            TestStep refreshStep = executeRefreshStep();
            testSteps.add(refreshStep);
            if (!refreshStep.success) {
                return;
            }

            // 阶段2: 首次查询验证
            System.out.println("\n" + "=".repeat(60));
            System.out.println("阶段2: 首次查询验证（全量数据）");
            System.out.println("=".repeat(60));
            
            // 2.1 查询指定省份的数据
            System.out.println("\n[2.1] 查询特定省份数据 - 广东");
            TestStep queryGuangdong = executeExtractWithFilter("广东", null, null, null, 2);
            testSteps.add(queryGuangdong);
            
            if (queryGuangdong.success && queryGuangdong.dataCount > 0) {
                // 验证查询结果
                verifyExtractResult(queryGuangdong, "广东", "省份", 2);
            }

            // 2.2 查询指定城市的数据
            System.out.println("\n[2.2] 查询特定城市数据 - 深圳");
            TestStep queryShenzhen = executeExtractWithFilter(null, "深圳", null, null, 2);
            testSteps.add(queryShenzhen);
            
            if (queryShenzhen.success && queryShenzhen.dataCount > 0) {
                verifyExtractResult(queryShenzhen, "深圳", "城市", 2);
            }

            // 阶段3: 分批清理与验证
            System.out.println("\n" + "=".repeat(60));
            System.out.println("阶段3: 分批清理与验证");
            System.out.println("=".repeat(60));
            
            // 3.1 首次清理 - 清理广东省的数据
            System.out.println("\n[3.1] 首次清理 - 清理广东省的数据");
            TestStep cleanGuangdong = executeCleanByProvince("广东");
            testSteps.add(cleanGuangdong);
            
            if (cleanGuangdong.success) {
                // 3.2 验证清理后广东省数据是否还存在
                System.out.println("\n[3.2] 验证清理后 - 再次查询广东省数据");
                TestStep verifyAfterClean1 = executeExtractWithFilter("广东", null, null, null, 2);
                testSteps.add(verifyAfterClean1);
                
                if (verifyAfterClean1.success) {
                    if (verifyAfterClean1.dataCount == 0) {
                        System.out.println("✓ 验证通过: 广东省数据已被成功清理");
                        verifyAfterClean1.verification = "验证通过: 广东省数据已被成功清理";
                    } else {
                        System.out.println("✗ 验证失败: 清理后仍能查询到 " + verifyAfterClean1.dataCount + " 条广东省数据");
                        verifyAfterClean1.success = false;
                        verifyAfterClean1.verification = "验证失败: 清理后仍能查询到数据";
                    }
                }
                
                // 3.3 验证其他省份数据是否正常
                System.out.println("\n[3.3] 验证清理后 - 查询其他省份数据（浙江）");
                TestStep verifyOtherProvince = executeExtractWithFilter("浙江", null, null, null, 2);
                testSteps.add(verifyOtherProvince);
                
                if (verifyOtherProvince.success && verifyOtherProvince.dataCount > 0) {
                    System.out.println("✓ 验证通过: 其他省份（浙江）数据仍然存在");
                    verifyOtherProvince.verification = "验证通过: 其他省份数据正常";
                }
            }

            // 阶段4: 二次清理与验证
            System.out.println("\n" + "=".repeat(60));
            System.out.println("阶段4: 二次清理与验证");
            System.out.println("=".repeat(60));
            
            // 4.1 清理深圳市的数据
            System.out.println("\n[4.1] 二次清理 - 清理深圳市的数据");
            TestStep cleanShenzhen = executeCleanByCity("深圳");
            testSteps.add(cleanShenzhen);
            
            if (cleanShenzhen.success) {
                // 4.2 验证清理后深圳市数据是否还存在
                System.out.println("\n[4.2] 验证清理后 - 再次查询深圳市数据");
                TestStep verifyAfterClean2 = executeExtractWithFilter(null, "深圳", null, null, 2);
                testSteps.add(verifyAfterClean2);
                
                if (verifyAfterClean2.success) {
                    if (verifyAfterClean2.dataCount == 0) {
                        System.out.println("✓ 验证通过: 深圳市数据已被成功清理");
                        verifyAfterClean2.verification = "验证通过: 深圳市数据已被成功清理";
                    } else {
                        System.out.println("✗ 验证失败: 清理后仍能查询到 " + verifyAfterClean2.dataCount + " 条深圳市数据");
                        verifyAfterClean2.success = false;
                        verifyAfterClean2.verification = "验证失败: 清理后仍能查询到数据";
                    }
                }
                
                // 4.3 验证其他城市数据是否正常
                System.out.println("\n[4.3] 验证清理后 - 查询其他城市数据（北京）");
                TestStep verifyOtherCity = executeExtractWithFilter(null, "北京", null, null, 2);
                testSteps.add(verifyOtherCity);
                
                if (verifyOtherCity.success && verifyOtherCity.dataCount > 0) {
                    System.out.println("✓ 验证通过: 其他城市（北京）数据仍然存在");
                    verifyOtherCity.verification = "验证通过: 其他城市数据正常";
                }
            }

            // 阶段5: 第三次清理与验证
            System.out.println("\n" + "=".repeat(60));
            System.out.println("阶段5: 第三次清理与验证");
            System.out.println("=".repeat(60));
            
            // 5.1 清理特定ISP的数据
            System.out.println("\n[5.1] 三次清理 - 清理ISP=1的数据");
            TestStep cleanIsp1 = executeCleanByIsp(1);
            testSteps.add(cleanIsp1);
            
            if (cleanIsp1.success) {
                // 5.2 验证清理后ISP=1的数据是否还存在
                System.out.println("\n[5.2] 验证清理后 - 查询ISP=1的数据");
                TestStep verifyAfterClean3 = executeExtractWithFilter(null, null, 1, null, 2);
                testSteps.add(verifyAfterClean3);
                
                if (verifyAfterClean3.success) {
                    if (verifyAfterClean3.dataCount == 0) {
                        System.out.println("✓ 验证通过: ISP=1的数据已被成功清理");
                        verifyAfterClean3.verification = "验证通过: ISP=1数据已被成功清理";
                    } else {
                        System.out.println("✗ 验证失败: 清理后仍能查询到 " + verifyAfterClean3.dataCount + " 条ISP=1的数据");
                        verifyAfterClean3.success = false;
                        verifyAfterClean3.verification = "验证失败: 清理后仍能查询到ISP=1数据";
                    }
                }
            }

            // 阶段6: 灵活的多维度清理测试
            System.out.println("\n" + "=".repeat(60));
            System.out.println("阶段6: 灵活的多维度清理测试");
            System.out.println("=".repeat(60));
            
            // 6.1 测试1: 清理多个省份（OR条件）
            System.out.println("\n[6.1] 测试灵活清理 - 同时清理广东和浙江的数据 (OR条件)");
            TestStep cleanMultiProvince = executeCleanMultiConditions("广东,浙江", null, null, OperatorType.OR);
            testSteps.add(cleanMultiProvince);
            
            if (cleanMultiProvince.success) {
                // 验证广东数据
                System.out.println("\n[6.1.1] 验证 - 查询广东省数据");
                TestStep verifyGuangdongAgain = executeExtractWithFilter("广东", null, null, null, 2);
                testSteps.add(verifyGuangdongAgain);
                
                if (verifyGuangdongAgain.success && verifyGuangdongAgain.dataCount == 0) {
                    System.out.println("✓ 验证通过: 广东省数据已被清理");
                    verifyGuangdongAgain.verification = "验证通过: 广东省数据已被清理";
                }
                
                // 验证浙江数据
                System.out.println("\n[6.1.2] 验证 - 查询浙江省数据");
                TestStep verifyZhejiangAgain = executeExtractWithFilter("浙江", null, null, null, 2);
                testSteps.add(verifyZhejiangAgain);
                
                if (verifyZhejiangAgain.success && verifyZhejiangAgain.dataCount == 0) {
                    System.out.println("✓ 验证通过: 浙江省数据已被清理");
                    verifyZhejiangAgain.verification = "验证通过: 浙江省数据已被清理";
                }
                
                // 验证其他省份数据仍然存在
                System.out.println("\n[6.1.3] 验证 - 查询其他省份数据（北京）");
                TestStep verifyBeijingAgain = executeExtractWithFilter("北京", null, null, null, 2);
                testSteps.add(verifyBeijingAgain);
                
                if (verifyBeijingAgain.success && verifyBeijingAgain.dataCount > 0) {
                    System.out.println("✓ 验证通过: 其他省份（北京）数据仍然存在，清理操作精准");
                    verifyBeijingAgain.verification = "验证通过: 清理操作精准，未影响其他省份";
                }
            }

            // 6.2 测试2: 清理多个城市（OR条件）
            System.out.println("\n[6.2] 测试灵活清理 - 同时清理深圳和广州的数据 (OR条件)");
            TestStep cleanMultiCity = executeCleanMultiConditions(null, "深圳,广州", null, OperatorType.OR);
            testSteps.add(cleanMultiCity);
            
            if (cleanMultiCity.success) {
                // 验证深圳数据
                System.out.println("\n[6.2.1] 验证 - 查询深圳市数据");
                TestStep verifyShenzhenAgain = executeExtractWithFilter(null, "深圳", null, null, 2);
                testSteps.add(verifyShenzhenAgain);
                
                if (verifyShenzhenAgain.success && verifyShenzhenAgain.dataCount == 0) {
                    System.out.println("✓ 验证通过: 深圳市数据已被清理");
                    verifyShenzhenAgain.verification = "验证通过: 深圳市数据已被清理";
                }
                
                // 验证广州数据
                System.out.println("\n[6.2.2] 验证 - 查询广州市数据");
                TestStep verifyGuangzhouAgain = executeExtractWithFilter(null, "广州", null, null, 2);
                testSteps.add(verifyGuangzhouAgain);
                
                if (verifyGuangzhouAgain.success && verifyGuangzhouAgain.dataCount == 0) {
                    System.out.println("✓ 验证通过: 广州市数据已被清理");
                    verifyGuangzhouAgain.verification = "验证通过: 广州市数据已被清理";
                }
            }

            // 6.3 测试3: 组合条件清理（AND条件）
            System.out.println("\n[6.3] 测试灵活清理 - 清理特定省份+特定城市的数据 (AND条件)");
            TestStep cleanAndCondition = executeCleanMultiConditions("北京", "北京", null, OperatorType.AND);
            testSteps.add(cleanAndCondition);
            
            if (cleanAndCondition.success) {
                // 验证北京-北京的数据
                System.out.println("\n[6.3.1] 验证 - 查询北京市（城市）的数据");
                TestStep verifyBeijingCity = executeExtractWithFilter(null, "北京", null, null, 2);
                testSteps.add(verifyBeijingCity);
                
                if (verifyBeijingCity.success) {
                    System.out.println("查询到 " + verifyBeijingCity.dataCount + " 条北京市数据");
                }
            }

            // 阶段7: 全部清理测试
            System.out.println("\n" + "=".repeat(60));
            System.out.println("阶段7: 全部清理测试");
            System.out.println("=".repeat(60));
            
            // 7.1 清理所有数据
            System.out.println("\n[7.1] 全部清理 - 清理所有状态为2的数据");
            TestStep cleanAll = executeCleanAllData();
            testSteps.add(cleanAll);
            
            if (cleanAll.success) {
                // 7.2 验证是否还能提取到数据
                System.out.println("\n[7.2] 验证全部清理后 - 尝试提取数据");
                TestStep verifyAfterAllClean = executeExtractWithFilter(null, null, null, null, 2);
                testSteps.add(verifyAfterAllClean);
                
                if (verifyAfterAllClean.success) {
                    if (verifyAfterAllClean.dataCount == 0) {
                        System.out.println("✓ 验证通过: 所有状态为2的数据已被成功清理");
                        verifyAfterAllClean.verification = "验证通过: 所有状态为2数据已被清理";
                    } else {
                        System.out.println("✗ 验证失败: 清理后仍能查询到 " + verifyAfterAllClean.dataCount + " 条数据");
                        verifyAfterAllClean.success = false;
                        verifyAfterAllClean.verification = "验证失败: 清理后仍能查询到数据";
                    }
                }
            }

            // 阶段8: 边界测试
            System.out.println("\n" + "=".repeat(60));
            System.out.println("阶段8: 边界测试");
            System.out.println("=".repeat(60));
            
            // 8.1 查询不存在的省份
            System.out.println("\n[8.1] 边界测试 - 查询不存在的省份（火星）");
            TestStep queryNonExistProvince = executeExtractWithFilter("火星", null, null, null, 2);
            testSteps.add(queryNonExistProvince);
            
            if (queryNonExistProvince.success && queryNonExistProvince.dataCount == 0) {
                System.out.println("✓ 验证通过: 查询不存在的省份返回空结果");
                queryNonExistProvince.verification = "验证通过: 返回空结果，符合预期";
            }
            
            // 8.2 查询状态为1的数据（已被清理）
            System.out.println("\n[8.2] 边界测试 - 查询状态为1的数据（初始状态）");
            TestStep queryStatus1 = executeExtractWithFilter(null, null, null, null, 1);
            testSteps.add(queryStatus1);
            
            if (queryStatus1.success) {
                System.out.println("查询到 " + queryStatus1.dataCount + " 条状态为1的数据");
            }

        } catch (Exception e) {
            System.err.println("测试流程异常: " + e.getMessage());
            e.printStackTrace();
        } finally {
            // 生成完整测试报告
            generateComprehensiveReport(testSteps);
        }
    }

    /**
     * 步骤1: 执行LOAD操作
     */
    private static TestStep executeLoadStep(int dataCount) {
        System.out.println("\n[步骤1] LOAD - 加载初始数据");
        TestStep step = new TestStep("基础准备", "LOAD");
        
        // 生成确定性数据
        long tomorrowZeroAm = getTomorrowZeroAmTimestamp();
        List<AdResource> allGeneratedData = AdResourceGenerator.generateForLoad(dataCount, tomorrowZeroAm);
        step.dataCount = allGeneratedData.size();

        // 调用API
        step.startTime = System.currentTimeMillis();
        CommonResult<String> apiResult = callLoadApi(allGeneratedData);
        step.success = apiResult.isSuccess();
        step.message = apiResult.getMsg();
        step.endTime = System.currentTimeMillis();

        if (step.success) {
            System.out.println("✓ LOAD 成功，加载 " + step.dataCount + " 条数据");
        } else {
            System.err.println("✗ LOAD 失败: " + step.message);
        }
        return step;
    }

    /**
     * 步骤2: 执行REFRESH操作
     */
    private static TestStep executeRefreshStep() {
        System.out.println("\n[步骤2] REFRESH - 刷新数据");
        TestStep step = new TestStep("基础准备", "REFRESH");

        // 生成刷新数据
        List<AdResource> allGeneratedData = AdResourceGenerator.generateForLoad(DEFAULT_DATA_COUNT, getTomorrowZeroAmTimestamp());
        List<AdResource> refreshedData = AdResourceGenerator.generateForRefresh(allGeneratedData);
        step.dataCount = refreshedData.size();

        step.startTime = System.currentTimeMillis();
        CommonResult<String> apiResult = callRefreshApi(refreshedData);
        step.success = apiResult.isSuccess();
        step.message = apiResult.getMsg();
        step.endTime = System.currentTimeMillis();

        if (step.success) {
            System.out.println("✓ REFRESH 成功，刷新 " + step.dataCount + " 条数据");
        } else {
            System.err.println("✗ REFRESH 失败: " + step.message);
        }
        return step;
    }

    /**
     * 清理指定省份的数据
     */
    private static TestStep executeCleanByProvince(String province) {
        TestStep step = new TestStep("分批清理", "CLEAN_PROVINCE_" + province);
        step.startTime = System.currentTimeMillis();
        
        List<Filter> filters = new ArrayList<>();
        filters.add(Filter.eq(AdResource.Fields.provinceName, province, OperatorType.AND));
        
        CommonResult<String> apiResult = callCleanApiByTimeRange(filters);
        step.success = apiResult.isSuccess();
        step.message = apiResult.getMsg();
        step.data = "清理省份: " + province;
        step.endTime = System.currentTimeMillis();

        return step;
    }

    /**
     * 清理指定城市的数据
     */
    private static TestStep executeCleanByCity(String city) {
        TestStep step = new TestStep("分批清理", "CLEAN_CITY_" + city);
        step.startTime = System.currentTimeMillis();
        
        List<Filter> filters = new ArrayList<>();
        filters.add(Filter.eq(AdResource.Fields.cityName, city, OperatorType.AND));
        
        CommonResult<String> apiResult = callCleanApiByTimeRange(filters);
        step.success = apiResult.isSuccess();
        step.message = apiResult.getMsg();
        step.data = "清理城市: " + city;
        step.endTime = System.currentTimeMillis();

        return step;
    }

    /**
     * 清理指定ISP的数据
     */
    private static TestStep executeCleanByIsp(Integer isp) {
        TestStep step = new TestStep("分批清理", "CLEAN_ISP_" + isp);
        step.startTime = System.currentTimeMillis();
        
        List<Filter> filters = new ArrayList<>();
        filters.add(Filter.eq(AdResource.Fields.isp, isp, OperatorType.AND));
        
        CommonResult<String> apiResult = callCleanApiByTimeRange(filters);
        step.success = apiResult.isSuccess();
        step.message = apiResult.getMsg();
        step.data = "清理ISP: " + isp;
        step.endTime = System.currentTimeMillis();

        return step;
    }

    /**
     * 清理所有数据
     */
    private static TestStep executeCleanAllData() {
        TestStep step = new TestStep("全部清理", "CLEAN_ALL");
        step.startTime = System.currentTimeMillis();
        
        List<Filter> filters = new ArrayList<>();
        filters.add(Filter.eq(AdResource.Fields.status, 2, OperatorType.AND));
        
        CommonResult<String> apiResult = callCleanApiByTimeRange(filters);
        step.success = apiResult.isSuccess();
        step.message = apiResult.getMsg();
        step.data = "清理所有状态为2的数据";
        step.endTime = System.currentTimeMillis();

        return step;
    }

    /**
     * 执行灵活的多条件清理
     */
    private static TestStep executeCleanMultiConditions(String provinces, String cities, Integer isp, OperatorType operator) {
        TestStep step = new TestStep("灵活清理", "CLEAN_MULTI");
        step.startTime = System.currentTimeMillis();
        
        List<Filter> filters = new ArrayList<>();
        
        if (provinces != null) {
            filters.add(Filter.tokenize(AdResource.Fields.provinceName, provinces, ",", OperatorType.AND, operator));
        }
        
        if (cities != null) {
            filters.add(Filter.tokenize(AdResource.Fields.cityName, cities, ",", OperatorType.AND, operator));
        }
        
        if (isp != null) {
            filters.add(Filter.eq(AdResource.Fields.isp, isp, OperatorType.AND));
        }
        
        CommonResult<String> apiResult = callCleanApiByTimeRange(filters);
        step.success = apiResult.isSuccess();
        step.message = apiResult.getMsg();
        step.data = String.format("清理条件: provinces=%s, cities=%s, isp=%s, operator=%s", 
                provinces, cities, isp, operator);
        step.endTime = System.currentTimeMillis();

        return step;
    }

    /**
     * 执行带过滤条件的提取操作
     */
    private static TestStep executeExtractWithFilter(String province, String city, Integer isp, String supplier, Integer status) {
        TestStep step = new TestStep("查询验证", "EXTRACT_WITH_FILTER");
        step.startTime = System.currentTimeMillis();
        
        ExtractRequestVO request = new ExtractRequestVO();
        request.setUserId(USER_ID);
        request.setCount(EXTRACT_COUNT);
        request.setLocalDistinct(LOCAL_DISTINCT);
        request.setDistinct(DISTINCT);
        request.setProvinceName(province);
        request.setCityName(city);
        request.setIsp(isp);
        request.setSupplier(supplier);
        request.setStatus(status);
        
        CommonResult<List<AdResource>> apiResult = callExtractApi(request);
        step.success = apiResult.isSuccess();
        step.message = apiResult.getMsg();
        
        if (step.success) {
            List<AdResource> extracted = apiResult.getData();
            step.dataCount = extracted != null ? extracted.size() : 0;
            step.data = String.format("查询条件: province=%s, city=%s, isp=%s, supplier=%s, status=%s, 结果数=%d", 
                    province, city, isp, supplier, status, step.dataCount);
        }
        
        step.endTime = System.currentTimeMillis();
        return step;
    }

    /**
     * 验证提取结果
     */
    private static void verifyExtractResult(TestStep step, String value, String field, int expectedStatus) {
        if (!step.success || step.dataCount <= 0) {
            return;
        }
        
        // 验证提取的数据样本
        System.out.println("  验证提取结果:");
        System.out.println("  - 提取数量: " + step.dataCount);
        
        if (step.data instanceof List) {
            List<AdResource> data = (List<AdResource>) step.data;
            int validCount = 0;
            
            for (AdResource resource : data) {
                boolean fieldValid = false;
                
                switch (field) {
                    case "省份":
                        fieldValid = value.equals(resource.getProvinceName());
                        break;
                    case "城市":
                        fieldValid = value.equals(resource.getCityName());
                        break;
                }
                
                if (fieldValid && resource.getStatus() == expectedStatus) {
                    validCount++;
                }
            }
            
            if (validCount == data.size()) {
                System.out.println("  ✓ 所有数据字段和状态验证通过");
                step.verification = "字段和状态验证通过";
            } else {
                System.out.println("  ✗ 数据验证失败: " + (data.size() - validCount) + " 条数据不符合条件");
                step.verification = "数据验证失败";
            }
        }
    }

    /**
     * 生成综合测试报告
     */
    private static void generateComprehensiveReport(List<TestStep> testSteps) {
        System.out.println("\n" + "=".repeat(100));
        System.out.println(" - 主动综合测试报告");
        System.out.println("=".repeat(100));
        
        // 按阶段分组
        Map<String, List<TestStep>> stepsByStage = testSteps.stream()
                .collect(Collectors.groupingBy(step -> step.stage));
        
        long totalDuration = 0;
        boolean allPassed = true;
        int totalOperations = 0;
        int passedOperations = 0;
        
        for (Map.Entry<String, List<TestStep>> entry : stepsByStage.entrySet()) {
            String stage = entry.getKey();
            List<TestStep> steps = entry.getValue();
            
            System.out.println("\n阶段: " + stage);
            System.out.println("-".repeat(60));
            System.out.printf("%-20s %-12s %-12s %-10s %-30s%n", 
                    "操作", "状态", "耗时(ms)", "数据量", "验证结果");
            System.out.println("-".repeat(60));
            
            for (TestStep step : steps) {
                String status = step.success ? "✓ 通过" : "✗ 失败";
                String duration = String.format("%,d", step.getDuration());
                String dataCount = step.dataCount > 0 ? String.valueOf(step.dataCount) : "-";
                String verification = step.verification != null ? step.verification : "";
                
                if (verification.length() > 25) {
                    verification = verification.substring(0, 22) + "...";
                }
                
                System.out.printf("%-20s %-12s %-12s %-10s %-30s%n",
                        step.action.length() > 20 ? step.action.substring(0, 17) + "..." : step.action,
                        status, duration, dataCount, verification);
                
                totalDuration += step.getDuration();
                totalOperations++;
                if (step.success) passedOperations++;
                if (!step.success) allPassed = false;
            }
        }
        
        // 统计信息
        System.out.println("\n" + "=".repeat(100));
        System.out.println("测试统计:");
        System.out.println("=".repeat(100));
        System.out.printf("总测试步骤: %d 个\n", totalOperations);
        System.out.printf("通过步骤: %d 个\n", passedOperations);
        System.out.printf("失败步骤: %d 个\n", totalOperations - passedOperations);
        System.out.printf("通过率: %.2f%%\n", (passedOperations * 100.0 / totalOperations));
        System.out.printf("总耗时: %,d ms\n", totalDuration);
        System.out.printf("平均每个操作耗时: %,d ms\n", totalOperations > 0 ? totalDuration / totalOperations : 0);
        
        // 测试结果总结
        System.out.println("\n" + "=".repeat(100));
        System.out.println("测试结果总结:");
        System.out.println("=".repeat(100));
        
        if (allPassed) {
            System.out.println("\n✅ 测试完全通过！系统表现良好。");
            System.out.println("✓ 数据加载与刷新功能正常");
            System.out.println("✓ 多维度条件清理功能正常");
            System.out.println("✓ 灵活组合条件清理功能正常");
            System.out.println("✓ 数据提取与过滤功能正常");
            System.out.println("✓ 边界条件处理正常");
        } else {
            System.out.println("\n❌ 测试存在失败步骤，需要检查以下问题:");
            
            // 列出失败步骤
            System.out.println("\n失败步骤详情:");
            for (TestStep step : testSteps) {
                if (!step.success) {
                    System.out.printf("  - [%s] %s: %s\n", step.stage, step.action, step.message);
                }
            }
        }
        
        // 建议
        System.out.println("\n" + "=".repeat(100));
        System.out.println("改进建议:");
        System.out.println("=".repeat(100));
        if (allPassed) {
            System.out.println("1. 系统表现良好，可以考虑增加压力测试");
            System.out.println("2. 可以测试更大数据量的场景");
            System.out.println("3. 考虑测试并发场景下的数据一致性");
        } else {
            System.out.println("1. 检查失败步骤对应的API实现");
            System.out.println("2. 验证数据清理逻辑是否正确");
            System.out.println("3. 检查游标管理机制是否存在问题");
            System.out.println("4. 确认多条件组合查询的正确性");
        }
    }

    /**
     * 解析命令行参数获取数据量
     */
    private static int parseDataCountFromArgs(String[] args) {
        if (args.length > 0) {
            try {
                int count = Integer.parseInt(args[0]);
                if (count > 0) {
                    System.out.println("使用指定数据量: " + count);
                    return count;
                }
            } catch (NumberFormatException e) {
                // 使用默认值
            }
        }
        System.out.println("使用默认数据量: " + DEFAULT_DATA_COUNT);
        return DEFAULT_DATA_COUNT;
    }

    /**
     * 辅助方法：获取明天0点的时间戳
     */
    private static long getTomorrowZeroAmTimestamp() {
        Calendar calendar = Calendar.getInstance();
        calendar.add(Calendar.DAY_OF_YEAR, 1);
        calendar.set(Calendar.HOUR_OF_DAY, 0);
        calendar.set(Calendar.MINUTE, 0);
        calendar.set(Calendar.SECOND, 0);
        calendar.set(Calendar.MILLISECOND, 0);
        return calendar.getTimeInMillis();
    }

    // ---------- API调用方法 ----------
    private static CommonResult<String> callLoadApi(List<AdResource> resources) {
        try {
            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.APPLICATION_JSON);
            HttpEntity<List<AdResource>> request = new HttpEntity<>(resources, headers);
            
            ResponseEntity<CommonResult<String>> response = restTemplate.exchange(
                    LOAD_URL,
                    HttpMethod.POST,
                    request,
                    new ParameterizedTypeReference<>() {}
            );
            return response.getBody();
        } catch (Exception e) {
            return CommonResult.error(500, "LOAD API调用异常: " + e.getMessage());
        }
    }

    private static CommonResult<String> callRefreshApi(List<AdResource> resources) {
        try {
            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.APPLICATION_JSON);
            HttpEntity<List<AdResource>> request = new HttpEntity<>(resources, headers);
            
            ResponseEntity<CommonResult<String>> response = restTemplate.exchange(
                    REFRESH_URL,
                    HttpMethod.POST,
                    request,
                    new ParameterizedTypeReference<CommonResult<String>>() {}
            );
            return response.getBody();
        } catch (Exception e) {
            return CommonResult.error(500, "REFRESH API调用异常: " + e.getMessage());
        }
    }

    private static CommonResult<String> callCleanApiByTimeRange(List<Filter> filters) {
        try {
            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.APPLICATION_JSON);
            HttpEntity<List<Filter>> requestEntity = new HttpEntity<>(filters, headers);
            
            ResponseEntity<CommonResult<String>> response = restTemplate.exchange(
                    CLEAN_URL,
                    HttpMethod.POST,
                    requestEntity,
                    new ParameterizedTypeReference<CommonResult<String>>() {}
            );
            return response.getBody();
        } catch (Exception e) {
            return CommonResult.error(500, "CLEAN API调用异常: " + e.getMessage());
        }
    }

    private static CommonResult<List<AdResource>> callExtractApi(ExtractRequestVO request) {
        try {
            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.APPLICATION_JSON);
            HttpEntity<ExtractRequestVO> requestEntity = new HttpEntity<>(request, headers);
            
            ResponseEntity<CommonResult<List<AdResource>>> response = restTemplate.exchange(
                    EXTRACT_URL,
                    HttpMethod.POST,
                    requestEntity,
                    new ParameterizedTypeReference<CommonResult<List<AdResource>>>() {}
            );
            return response.getBody();
        } catch (Exception e) {
            return CommonResult.error(500, "EXTRACT API调用异常: " + e.getMessage());
        }
    }
}