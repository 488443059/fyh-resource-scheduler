package io.github.fyh.test.controller.ad;


import io.github.fyh.core.filter.Filter;
import io.github.fyh.core.filter.OperatorType;
import io.github.fyh.core.scheduler.ExtractSpec;
import io.github.fyh.test.config.CommonResult;
import io.github.fyh.test.examples.ad.AdResource;
import io.github.fyh.test.examples.ad.AdResourceScheduler;
import io.github.fyh.test.controller.ad.vo.ExtractRequestVO;
import org.springframework.web.bind.annotation.*;

import javax.annotation.Resource;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

@RestController
@RequestMapping("/api/test")
public class AdController {

    @Resource
    private AdResourceScheduler scheduler;

    @PostMapping("/load")
    public CommonResult<String> load(@RequestBody List<AdResource> resources) {
        try {
            scheduler.load(resources);
            return CommonResult.success("加载成功");
        } catch (Exception e) {
            return CommonResult.error(500,  "加载失败：" + e.getMessage());
        }
    }

    @PostMapping("/loadLocalDistinct")
    public CommonResult<String> loadLocalDistinct(@RequestBody List<Long> userIds) {
        try {
            scheduler.loadLocalDistinct(userIds);
            return CommonResult.success("加载去重成功");
        } catch (Exception e) {
            return CommonResult.error(500,  "加载去重失败：" + e.getMessage());
        }
    }


    @PostMapping("/refresh")
    public CommonResult<String> refreshResources(@RequestBody List<AdResource> resources) {
        try {
            scheduler.refresh(resources);
            scheduler.refreshLocalDistinct();
            return CommonResult.success("刷新成功");
        } catch (Exception e) {
            return CommonResult.error(500,  "刷新失败：" + e.getMessage());
        }
    }

    @PostMapping("/clean")
    public CommonResult<String> clean(@RequestBody List<Filter> filters) {
        try {
            scheduler.clean(filters);
            scheduler.cleanLocalDistinct();
            return CommonResult.success("清理成功");
        } catch (Exception e) {
            return CommonResult.error(500,  "清理失败：" + e.getMessage());
        }
    }

    @PostMapping("/shuffle")
    public CommonResult<String> shuffle() {
        try {
            scheduler.shuffle();
            return CommonResult.success("打乱成功");
        } catch (Exception e) {
            return CommonResult.error(500,  "打乱失败：" + e.getMessage());
        }
    }

    @GetMapping("/health")
    public CommonResult<String> health() {
        return CommonResult.success("fyh-test-app");
    }

    @PostMapping("/extract")
    public CommonResult<List<AdResource>> extractByCondition(@RequestBody ExtractRequestVO extractRequestVO) {
        try {
            ExtractSpec<AdResource> spec = new ExtractSpec<>();
            spec.setUserId(extractRequestVO.getUserId());
            spec.setCount(extractRequestVO.getCount());
            spec.setLocalDistinct(extractRequestVO.getLocalDistinct());
            spec.setDistinct(extractRequestVO.getDistinct());
            spec.setDistinctWindow(extractRequestVO.getDistinctWindowSeconds() != null ? Duration.ofSeconds(extractRequestVO.getDistinctWindowSeconds()) : Duration.ofDays(1));

            List<Filter> filters = new ArrayList<>();

            if(extractRequestVO.getStatus() != null){
                filters.add(Filter.eq(AdResource.Fields.status, extractRequestVO.getStatus(), OperatorType.AND));
            }
            if (extractRequestVO.getSupplier() != null) {
                filters.add(Filter.tokenize(AdResource.Fields.supplier, extractRequestVO.getSupplier(), ",", OperatorType.AND, OperatorType.OR));
            }
            if (extractRequestVO.getStartTimestamp() != null && extractRequestVO.getEndTimestamp() != null) {
                filters.add(Filter.range(AdResource.Fields.expireTimestamp, extractRequestVO.getStartTimestamp(), extractRequestVO.getEndTimestamp(), OperatorType.AND));
            }
            if (extractRequestVO.getProvinceName() != null) {
                filters.add(Filter.tokenize(AdResource.Fields.provinceName, extractRequestVO.getProvinceName(), ",", OperatorType.AND, OperatorType.OR));
            }
            if (extractRequestVO.getCityName() != null) {
                filters.add(Filter.tokenize(AdResource.Fields.cityName, extractRequestVO.getCityName(), ",", OperatorType.AND, OperatorType.OR));
            }
            if (extractRequestVO.getIsp() != null) {
                filters.add(Filter.eq(AdResource.Fields.isp, extractRequestVO.getIsp(), OperatorType.AND));
            }

            spec.setFilters(filters);

            List<AdResource> resources = scheduler.extract(spec);
            return CommonResult.success(resources);
        } catch (Exception e) {
            return CommonResult.error(500,  "查询失败：" + e.getMessage());
        }
    }
}
