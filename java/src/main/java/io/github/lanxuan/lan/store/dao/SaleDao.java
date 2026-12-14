package io.github.lanxuan.lan.store.dao;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import io.github.lanxuan.lan.store.dto.StoreDto.*;
import io.github.lanxuan.lan.store.entity.StoreRows.Sale;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;

public interface SaleDao extends BaseMapper<Sale> {
    record Filter(long storeId, Long actorId, LocalDateTime from, LocalDateTime until, String code, String customerType,
                  long offset, int size) {}

    List<SaleSummary> search(@Param("filter") Filter filter);
    long countSearch(@Param("filter") Filter filter);
    Report report(@Param("storeId") long storeId, @Param("start") LocalDateTime start, @Param("end") LocalDateTime end,
                  @Param("reversalStart") LocalDateTime reversalStart, @Param("reversalEnd") LocalDateTime reversalEnd);
    List<Commission> commissions(@Param("storeId") long storeId, @Param("start") LocalDateTime start, @Param("end") LocalDateTime end,
                                 @Param("reversalStart") LocalDateTime reversalStart, @Param("reversalEnd") LocalDateTime reversalEnd);
}
