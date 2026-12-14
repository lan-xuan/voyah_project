package io.github.lanxuan.lan.store.dao;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import io.github.lanxuan.lan.store.entity.StoreRows.Account;
import org.apache.ibatis.annotations.Insert;

public interface AccountDao extends BaseMapper<Account> {
    @Insert("INSERT INTO admin_user_role (user_id, role_id) SELECT #{userId}, id FROM admin_role WHERE code = 'USER'")
    int assignStandardRole(long userId);
}
