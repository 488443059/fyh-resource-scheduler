package io.github.fyh.test.controller.ad.vo;

import lombok.Data;

@Data
public class ExtractRequestVO {

    private Long userId;

    private Integer count = 10;

    /**
     * 是否启用本地去重
     */
    private Boolean localDistinct = false;

    /**
     * 是否启用分布式去重
     */
    private Boolean distinct = false;

    /**
     * 分布式去重时间窗口（秒）
     */
    private Integer distinctWindowSeconds;

    private Integer status;

    private String supplier;

    private String provinceName;

    private String cityName;

    private Integer isp;

    /**
     * 开始时间戳
     */
    private Long startTimestamp;

    /**
     * 结束时间戳
     */
    private Long endTimestamp;

}
