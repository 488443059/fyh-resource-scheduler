package io.github.fyh.test.examples.ad;


import io.github.fyh.annotation.*;
import lombok.Data;
import lombok.experimental.FieldNameConstants;

import java.util.Date;

@Data
@FieldNameConstants
@FyhResource(name = "AdResource")
public class AdResource {

    @FyhDistinctKey
    @FyhRefresh
    private String AdId;

    @FyhRefresh
    @FyhEq(dimension = "supplier")
    private String supplier;

    private Date expireTime;

    @FyhRefresh
    @FyhRange(dimension = "expireTimestamp")
    private Long expireTimestamp;

    @FyhRefresh
    @FyhEq(dimension = "status")
    private Integer status;

    @FyhRefresh
    @FyhEq(dimension = "provinceName")
    private String provinceName;

    @FyhRefresh
    @FyhEq(dimension = "cityName")
    private String cityName;

    @FyhRefresh
    @FyhEq(dimension = "isp")
    private Integer isp;
}
