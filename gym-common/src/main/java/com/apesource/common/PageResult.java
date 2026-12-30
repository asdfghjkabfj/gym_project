package com.apesource.common;

import lombok.Data;

import java.io.Serializable;
import java.util.List;

/**
 * 分页结果：总条数 + 当前页数据。列表页接口统一返回它。
 */
@Data
public class PageResult<T> implements Serializable {

    private Long total;
    private List<T> list;

    public PageResult() {
    }

    public PageResult(Long total, List<T> list) {
        this.total = total;
        this.list = list;
    }

    public static <T> PageResult<T> of(Long total, List<T> list) {
        return new PageResult<>(total, list);
    }
}
