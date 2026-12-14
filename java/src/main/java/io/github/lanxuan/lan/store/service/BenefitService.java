package io.github.lanxuan.lan.store.service;

import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import io.github.lanxuan.lan.store.dao.*;
import io.github.lanxuan.lan.store.dto.StoreDto.*;
import io.github.lanxuan.lan.store.entity.StoreRows.*;
import io.github.lanxuan.lan.store.service.StoreAccess.Member;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import static io.github.lanxuan.lan.store.service.StoreRules.*;

@Service
@Profile("admin")
public class BenefitService {
    private final CustomerDao customers;
    private final PackageDao packages;
    private final BenefitLogDao logs;
    private final CatalogService catalog;
    private final AuditService audit;

    public BenefitService(CustomerDao customers, PackageDao packages, BenefitLogDao logs, CatalogService catalog, AuditService audit) {
        this.customers = customers;
        this.packages = packages;
        this.logs = logs;
        this.catalog = catalog;
        this.audit = audit;
    }

    public Page<BenefitLog> ledger(Member member, long customerId, int page, int size) {
        catalog.customer(member.storeId(), customerId);
        return page(logs, StoreRules.<BenefitLog>scope(member.storeId()).eq("customer_id", customerId), page, size);
    }

    public Page<CustomerPackage> packages(Member member, long customerId, int page, int size) {
        catalog.customer(member.storeId(), customerId);
        return page(packages, StoreRules.<CustomerPackage>scope(member.storeId()).eq("customer_id", customerId), page, size);
    }

    @Transactional
    public void adjust(Member member, long customerId, BenefitInput input) {
        if (input.delta() == 0) throw invalid("调整量不能为零");
        balance(member, customerId, input.kind(), input.delta(), null, input.reason().strip());
    }

    @Transactional
    public CustomerPackage issue(Member member, long customerId, PackageInput input) {
        if (!catalog.customer(member.storeId(), customerId).enabled || !catalog.project(member.storeId(), input.projectId()).enabled) {
            throw conflict("会员或项目已停用");
        }
        var row = new CustomerPackage();
        row.storeId = member.storeId();
        row.customerId = customerId;
        row.projectId = input.projectId();
        row.purchasedUses = input.uses();
        row.remainingUses = input.uses();
        row.recordedAt = now();
        packages.insert(row);
        log(member, customerId, "PACKAGE", input.uses(), null, "套餐 " + row.id + "：" + input.reason().strip());
        audit.record(member, "PACKAGE_ISSUE", row.id, input.reason().strip());
        return row;
    }

    void balance(Member member, long customerId, String kind, long delta, Long saleId, String reason) {
        if (delta == 0) return;
        String column = "WALLET".equals(kind) ? "wallet_cents" : "points";
        var update = new UpdateWrapper<Customer>().eq("store_id", member.storeId()).eq("id", customerId)
                .eq(saleId == null || delta < 0, "enabled", true)
                .apply(column + " + {0} >= 0", delta).setSql(column + " = " + column + " + {0}", delta);
        if (customers.update(null, update) != 1) throw conflict("会员不可用或余额、积分不足");
        log(member, customerId, kind, delta, saleId, reason);
    }

    void checkPackage(long storeId, long customerId, long projectId, long packageId, int quantity) {
        var row = find(packages, storeId, packageId);
        if (row.customerId != customerId || row.projectId != projectId) throw invalid("套餐与会员或服务项目不匹配");
        if (row.remainingUses < quantity) throw conflict("套餐剩余次数不足");
    }

    void packageUses(Member member, long customerId, long packageId, int delta, long saleId) {
        var update = new UpdateWrapper<CustomerPackage>().eq("store_id", member.storeId()).eq("id", packageId)
                .eq("customer_id", customerId).apply("remaining_uses + {0} BETWEEN 0 AND purchased_uses", delta)
                .setSql("remaining_uses = remaining_uses + {0}", delta);
        if (packages.update(null, update) != 1) throw conflict("套餐次数已变化或不属于该会员");
        log(member, customerId, "PACKAGE", delta, saleId, "套餐 " + packageId + (delta < 0 ? "核销" : "冲销返还"));
    }

    private void log(Member member, long customerId, String kind, long delta, Long saleId, String reason) {
        var row = new BenefitLog();
        row.storeId = member.storeId();
        row.customerId = customerId;
        row.actorId = member.actorId();
        row.kind = kind;
        row.delta = delta;
        row.saleId = saleId;
        row.reason = reason.length() > 250 ? reason.substring(0, 250) : reason;
        row.recordedAt = now();
        logs.insert(row);
    }
}
