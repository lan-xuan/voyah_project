package io.github.lanxuan.lan.store.service;

import io.github.lanxuan.lan.admin.AdminActor;
import io.github.lanxuan.lan.store.dao.StaffDao;
import io.github.lanxuan.lan.store.dao.StoreDao;
import io.github.lanxuan.lan.store.entity.StoreRows.Staff;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

import static io.github.lanxuan.lan.store.service.StoreRules.*;

@Service
@Profile("admin")
public class StoreAccess {
    private final StoreDao stores;
    private final StaffDao staff;

    public StoreAccess(StoreDao stores, StaffDao staff) {
        this.stores = stores;
        this.staff = staff;
    }

    public Member member(AdminActor actor, long storeId) {
        var relation = staff.selectOne(StoreRules.<Staff>scope(storeId).eq("user_id", actor.id()).eq("enabled", true));
        if (relation == null) throw missing("门店不存在或无权访问");
        var store = stores.selectById(storeId);
        if (store == null || !store.enabled) throw missing("门店不存在或无权访问");
        return new Member(storeId, actor.id(), "OWNER".equals(relation.role));
    }

    public Member owner(AdminActor actor, long storeId) {
        var member = member(actor, storeId);
        if (!member.owner()) throw forbidden();
        return member;
    }

    public record Member(long storeId, long actorId, boolean owner) {}
}
