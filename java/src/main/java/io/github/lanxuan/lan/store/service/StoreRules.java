package io.github.lanxuan.lan.store.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import io.github.lanxuan.lan.store.dto.StoreDto.Page;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Locale;

final class StoreRules {
    private StoreRules() {}

    static <Data> QueryWrapper<Data> scope(long storeId) {
        return new QueryWrapper<Data>().eq("store_id", storeId);
    }

    static <Data> Data find(BaseMapper<Data> dao, long storeId, long id) {
        Data row = dao.selectOne(StoreRules.<Data>scope(storeId).eq("id", id));
        if (row == null) throw missing("记录不存在");
        return row;
    }

    static <Data> Page<Data> page(BaseMapper<Data> dao, QueryWrapper<Data> query, int page, int size) {
        checkPage(page, size);
        long total = dao.selectCount(query);
        return new Page<>(dao.selectList(query.orderByDesc("id").last("LIMIT " + size + " OFFSET " + (page - 1L) * size)), total, page, size);
    }

    static void checkPage(int page, int size) {
        if (page < 1 || size < 1 || size > 100) throw invalid("分页参数无效");
    }

    static LocalDateTime now() { return LocalDateTime.now(ZoneOffset.UTC); }
    static String code(String value) { return value.strip().toUpperCase(Locale.ROOT); }
    static String trim(String value) { return value == null || value.isBlank() ? null : value.strip(); }
    static ResponseStatusException invalid(String detail) { return new ResponseStatusException(HttpStatus.BAD_REQUEST, detail); }
    static ResponseStatusException missing(String detail) { return new ResponseStatusException(HttpStatus.NOT_FOUND, detail); }
    static ResponseStatusException conflict(String detail) { return new ResponseStatusException(HttpStatus.CONFLICT, detail); }
    static ResponseStatusException forbidden() { return new ResponseStatusException(HttpStatus.FORBIDDEN, "没有此门店操作权限"); }
}
