package io.github.lanxuan.lan.store.dao;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import io.github.lanxuan.lan.store.dto.StoreDto.StaffView;
import io.github.lanxuan.lan.store.dto.StoreDto.StoreView;
import io.github.lanxuan.lan.store.entity.StoreRows.Staff;
import org.apache.ibatis.annotations.Param;

import java.util.List;

public interface StaffDao extends BaseMapper<Staff> {
    List<StoreView> memberships(@Param("userId") long userId);
    List<StaffView> roster(@Param("storeId") long storeId);
}
