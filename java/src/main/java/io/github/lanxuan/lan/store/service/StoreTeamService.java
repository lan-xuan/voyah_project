package io.github.lanxuan.lan.store.service;

import io.github.lanxuan.lan.admin.AdminActor;
import io.github.lanxuan.lan.store.dao.AccountDao;
import io.github.lanxuan.lan.store.dao.StaffDao;
import io.github.lanxuan.lan.store.dao.StoreDao;
import io.github.lanxuan.lan.store.dto.StoreDto.*;
import io.github.lanxuan.lan.store.entity.StoreRows.*;
import io.github.lanxuan.lan.store.service.StoreAccess.Member;
import org.springframework.context.annotation.Profile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static io.github.lanxuan.lan.store.service.StoreRules.*;

@Service
@Profile("admin")
public class StoreTeamService {
    private final StoreDao stores;
    private final StaffDao staff;
    private final AccountDao accounts;
    private final PasswordEncoder encoder;
    private final AuditService audit;

    public StoreTeamService(StoreDao stores, StaffDao staff, AccountDao accounts, PasswordEncoder encoder, AuditService audit) {
        this.stores = stores;
        this.staff = staff;
        this.accounts = accounts;
        this.encoder = encoder;
        this.audit = audit;
    }

    public List<StoreView> memberships(AdminActor actor) { return staff.memberships(actor.id()); }
    public List<StaffView> roster(Member member) { return staff.roster(member.storeId()); }

    @Transactional
    public StoreView open(AdminActor actor, OpenStore input) {
        if (!actor.platformAdmin()) throw forbidden();
        var owner = accounts.selectById(input.ownerUserId());
        if (owner == null || !owner.enabled) throw invalid("请指定已启用的老板账号 ID");
        var store = new Store();
        store.name = input.name().strip();
        store.enabled = true;
        stores.insert(store);
        assign(store.id, owner.id, "OWNER");
        audit.record(new Member(store.id, actor.id(), false), "STORE_OPEN", store.id, "老板账号 ID：" + owner.id);
        return new StoreView(store.id, store.name, "OWNER");
    }

    @Transactional
    public long newStaff(Member member, NewStaff input) {
        if (input.password().getBytes(StandardCharsets.UTF_8).length > 72) throw invalid("密码超过 72 个 UTF-8 字节");
        var account = new Account();
        account.username = input.username();
        account.displayName = input.displayName().strip();
        account.passwordHash = encoder.encode(input.password());
        account.enabled = true;
        account.protectedAccount = false;
        accounts.insert(account);
        if (accounts.assignStandardRole(account.id) != 1) throw conflict("平台标准角色不存在，无法开通员工");
        long id = assign(member.storeId(), account.id, "STAFF");
        audit.record(member, "STAFF_CREATE", id, null);
        return id;
    }

    @Transactional
    public void setStaffEnabled(Member member, long id, boolean enabled) {
        var entry = find(staff, member.storeId(), id);
        if (!"STAFF".equals(entry.role)) throw forbidden();
        var update = new Staff();
        update.enabled = enabled;
        staff.update(update, StoreRules.<Staff>scope(member.storeId()).eq("id", id));
        audit.record(member, enabled ? "STAFF_ENABLE" : "STAFF_DISABLE", id, null);
    }

    private long assign(long storeId, long userId, String role) {
        var relation = new Staff();
        relation.storeId = storeId;
        relation.userId = userId;
        relation.role = role;
        relation.enabled = true;
        staff.insert(relation);
        return relation.id;
    }
}
