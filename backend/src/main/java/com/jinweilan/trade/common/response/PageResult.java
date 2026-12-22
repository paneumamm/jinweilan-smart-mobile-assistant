package com.jinweilan.trade.common.response;

import java.util.List;

/** 统一分页结构：page 从 1 开始，size 为每页条数。 */
public record PageResult<T>(List<T> items, long page, int size, long total) {
    public static <T> PageResult<T> empty(long page, int size) {
        return new PageResult<>(List.of(), page, size, 0);
    }
}
