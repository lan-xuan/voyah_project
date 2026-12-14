package io.github.lanxuan.lan.store.service;

import io.github.lanxuan.lan.store.dao.InventoryDao;
import io.github.lanxuan.lan.store.dao.MovementDao;
import io.github.lanxuan.lan.store.dto.StoreDto.*;
import io.github.lanxuan.lan.store.entity.StoreRows.*;
import io.github.lanxuan.lan.store.service.StoreAccess.Member;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;

import static io.github.lanxuan.lan.store.service.StoreRules.*;

@Service
@Profile("admin")
public class InventoryService {
    private final InventoryDao inventory;
    private final MovementDao movements;
    private final CatalogService catalog;
    private final AuditService audit;

    public InventoryService(InventoryDao inventory, MovementDao movements, CatalogService catalog, AuditService audit) {
        this.inventory = inventory;
        this.movements = movements;
        this.catalog = catalog;
        this.audit = audit;
    }

    public Page<Inventory> balances(Member member, Long itemId, int page, int size) {
        var query = StoreRules.<Inventory>scope(member.storeId()).eq(itemId != null, "item_id", itemId);
        if (!member.owner()) query.exists("SELECT 1 FROM shop_item WHERE shop_item.store_id = shop_inventory.store_id AND shop_item.id = shop_inventory.item_id AND shop_item.enabled = TRUE");
        return page(inventory, query, page, size);
    }

    public Page<Movement> movements(Member member, Long itemId, String action, LocalDate from, LocalDate until, int page, int size) {
        return page(movements, StoreRules.<Movement>scope(member.storeId()).eq(itemId != null, "item_id", itemId)
                .eq(trim(action) != null, "action", action)
                .ge(from != null, "recorded_at", from == null ? null : from.atStartOfDay().minusHours(8))
                .lt(until != null, "recorded_at", until == null ? null : until.plusDays(1).atStartOfDay().minusHours(8)), page, size);
    }

    @Transactional
    public Movement manual(Member member, StockInput input) {
        return stock(member, input, "MANUAL", input.requestId());
    }

    Movement stock(Member member, StockInput input, String source, String reference) {
        var item = catalog.lockItem(member.storeId(), input.itemId());
        var lookup = StoreRules.<Movement>scope(member.storeId()).eq("source", source);
        if ("MANUAL".equals(source)) lookup.eq("request_key", reference);
        else lookup.eq("source_ref", reference);
        var existing = movements.selectOne(lookup);
        if (existing != null) {
            BigDecimal original = "ADJUSTMENT".equals(existing.action) ? existing.afterQuantity : existing.delta;
            if (!existing.itemId.equals(item.id) || !existing.action.equals(input.action()) || original.compareTo(input.quantity()) != 0
                    || !existing.reason.equals(input.reason().strip())) throw conflict("该库存请求标识已用于不同操作");
            return existing;
        }
        if (!item.enabled) throw conflict("该物料已停用");
        var balance = inventory.lockBalance(member.storeId(), item.id);
        if ("OPENING".equals(input.action()) && hasMovements(member.storeId(), item.id)) throw conflict("已有库存流水，不能再次录入期初");
        if (input.quantity().signum() < 0 || ("RECEIPT".equals(input.action()) && input.quantity().signum() == 0)) {
            throw invalid("入库量须大于零，期初或盘点量不得为负数");
        }
        var delta = "ADJUSTMENT".equals(input.action()) ? input.quantity().subtract(balance) : input.quantity();
        var result = write(member, item.id, balance, delta, input.action(), source, reference, input.reason().strip());
        audit.record(member, input.action(), result.id, result.reason);
        return result;
    }

    boolean hasMovements(long storeId, long itemId) {
        return movements.exists(StoreRules.<Movement>scope(storeId).eq("item_id", itemId));
    }

    void orderChange(Member member, long itemId, BigDecimal delta, String action, String reference) {
        var item = catalog.lockItem(member.storeId(), itemId);
        if (delta.signum() < 0 && !item.enabled) throw conflict("物料已停用：" + item.code);
        var balance = inventory.lockBalance(member.storeId(), itemId);
        write(member, itemId, balance, delta, action, "MANUAL", reference, action.equals("SALE") ? "确认消费" : "冲销实物退回");
    }

    private Movement write(Member member, long itemId, BigDecimal before, BigDecimal delta, String action,
                           String source, String reference, String reason) {
        if (delta.signum() != 0 && inventory.applyDelta(member.storeId(), itemId, delta) != 1) throw conflict("库存不足，未保存任何变动");
        var row = new Movement();
        row.storeId = member.storeId();
        row.itemId = itemId;
        row.actorId = member.actorId();
        row.priorQuantity = before;
        row.delta = delta;
        row.afterQuantity = before.add(delta);
        row.action = action;
        row.source = source;
        row.sourceRef = reference;
        if ("MANUAL".equals(source) && !"SALE".equals(action) && !"RETURN".equals(action)) row.requestKey = reference;
        row.reason = reason;
        row.recordedAt = now();
        movements.insert(row);
        return row;
    }
}
