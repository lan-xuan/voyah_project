package io.github.lanxuan.lan.store.service;

import io.github.lanxuan.lan.store.dao.AuditDao;
import io.github.lanxuan.lan.store.dto.StoreDto.Page;
import io.github.lanxuan.lan.store.entity.StoreRows.Audit;
import io.github.lanxuan.lan.store.service.StoreAccess.Member;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

@Service
@Profile("admin")
public class AuditService {
    private final AuditDao audit;

    public AuditService(AuditDao audit) { this.audit = audit; }

    void record(Member member, String action, Object target, String reason) {
        var row = new Audit();
        row.storeId = member.storeId();
        row.actorId = member.actorId();
        row.action = action;
        row.target = String.valueOf(target);
        row.reason = reason;
        row.recordedAt = StoreRules.now();
        audit.insert(row);
    }

    public Page<Audit> list(Member member, int page, int size) {
        return StoreRules.page(audit, StoreRules.scope(member.storeId()), page, size);
    }
}
