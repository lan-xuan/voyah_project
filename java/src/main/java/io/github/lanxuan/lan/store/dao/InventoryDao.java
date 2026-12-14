package io.github.lanxuan.lan.store.dao;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import io.github.lanxuan.lan.store.entity.StoreRows.Inventory;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.math.BigDecimal;

public interface InventoryDao extends BaseMapper<Inventory> {
    @Select("SELECT quantity FROM shop_inventory WHERE store_id = #{storeId} AND item_id = #{itemId} FOR UPDATE")
    BigDecimal lockBalance(@Param("storeId") long storeId, @Param("itemId") long itemId);

    @Update("""
            UPDATE shop_inventory SET quantity = quantity + #{delta}
            WHERE store_id = #{storeId} AND item_id = #{itemId} AND quantity + #{delta} >= 0
            """)
    int applyDelta(@Param("storeId") long storeId, @Param("itemId") long itemId, @Param("delta") BigDecimal delta);
}
