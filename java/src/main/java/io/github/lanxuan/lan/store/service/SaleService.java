package io.github.lanxuan.lan.store.service;

import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import io.github.lanxuan.lan.store.dao.SaleDao;
import io.github.lanxuan.lan.store.dao.SaleLineDao;
import io.github.lanxuan.lan.store.dto.StoreDto.*;
import io.github.lanxuan.lan.store.entity.StoreRows.*;
import io.github.lanxuan.lan.store.service.StoreAccess.Member;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

import static io.github.lanxuan.lan.store.service.StoreRules.*;

@Service
@Profile("admin")
public class SaleService {
    private final SaleDao sales;
    private final SaleLineDao lines;
    private final CatalogService catalog;
    private final InventoryService inventory;
    private final BenefitService benefits;
    private final AuditService audit;

    public SaleService(SaleDao sales, SaleLineDao lines, CatalogService catalog, InventoryService inventory,
                       BenefitService benefits, AuditService audit) {
        this.sales = sales;
        this.lines = lines;
        this.catalog = catalog;
        this.inventory = inventory;
        this.benefits = benefits;
        this.audit = audit;
    }

    public record Detail(Sale sale, List<SaleLine> lines) {}
    public record Daily(Report summary, List<Commission> commissions) {}

    public Page<SaleSummary> list(Member member, Long actorId, LocalDate from, LocalDate until, String code,
                                  String customerType, int page, int size) {
        checkPage(page, size);
        var filter = new SaleDao.Filter(member.storeId(), member.owner() ? actorId : Long.valueOf(member.actorId()),
                from == null ? null : from.atStartOfDay(), until == null ? null : until.plusDays(1).atStartOfDay(),
                trim(code), trim(customerType), (page - 1L) * size, size);
        return new Page<>(sales.search(filter), sales.countSearch(filter), page, size);
    }

    public Detail detail(Member member, long id) {
        var sale = find(sales, member.storeId(), id);
        checkOperator(member, sale);
        return new Detail(sale, linesFor(sale));
    }

    public Daily report(Member member, LocalDate day) {
        var start = day.atStartOfDay();
        var end = start.plusDays(1);
        return new Daily(sales.report(member.storeId(), start, end, start.minusHours(8), end.minusHours(8)),
                sales.commissions(member.storeId(), start, end, start.minusHours(8), end.minusHours(8)));
    }

    @Transactional
    public Detail draft(Member member, Long id, SaleInput input) {
        if (input.discountCents() > 0 && !member.owner()) throw forbidden();
        var sale = id == null ? new Sale() : lock(member, id);
        if (id != null && !"DRAFT".equals(sale.status)) throw conflict("只能修改草稿");
        var customer = input.customerId() == null ? null : catalog.customer(member.storeId(), input.customerId());
        if (customer != null && !customer.enabled) throw conflict("会员已停用");
        if (customer == null && "WALLET".equals(input.payment())) throw invalid("散客不能使用会员储值");
        sale.storeId = member.storeId();
        sale.customerId = input.customerId();
        sale.plate = trim(input.plate());
        sale.occurredAt = input.occurredAt();
        sale.payment = input.payment();
        sale.note = trim(input.note());
        sale.discountCents = input.discountCents();
        var details = input.lines().stream().map(inputLine -> snapshot(member, customer, inputLine)).toList();
        totals(sale, details);
        if (id == null) {
            sale.recordedAt = now();
            sale.status = "DRAFT";
            sale.actorId = member.actorId();
            sale.source = "MANUAL";
            sale.code = UUID.randomUUID().toString().toUpperCase(Locale.ROOT);
            sales.insert(sale);
        } else {
            sales.update(sale, new UpdateWrapper<Sale>().eq("id", id).eq("store_id", member.storeId())
                    .set(sale.customerId == null, "customer_id", null).set(sale.plate == null, "plate", null)
                    .set(sale.note == null, "note", null));
            lines.delete(StoreRules.<SaleLine>scope(member.storeId()).eq("sale_id", id));
        }
        saveLines(sale, details);
        return new Detail(sale, details);
    }

    @Transactional
    public Detail confirm(Member member, long id) {
        var sale = lock(member, id);
        var details = linesFor(sale);
        if ("CONFIRMED".equals(sale.status)) return new Detail(sale, details);
        if (!"DRAFT".equals(sale.status)) throw conflict("只有草稿可以确认");
        if (sale.customerId != null && !catalog.customer(member.storeId(), sale.customerId).enabled) throw conflict("会员已停用");
        var stock = stockQuantities(details);
        var packages = packageQuantities(details);
        for (var line : details) {
            if ("SERVICE".equals(line.kind)) {
                if (!catalog.project(member.storeId(), line.referenceId).enabled) throw conflict("服务项目已停用");
            } else {
                var current = catalog.item(member.storeId(), line.referenceId);
                if (!current.kind.equals(line.kind) || !current.unit.equals(line.unit)) throw conflict("物料类型或单位已变更，请更新草稿");
            }
        }
        stock.forEach((itemId, amount) -> inventory.orderChange(member, itemId, amount.negate(), "SALE", sale.code));
        if (sale.customerId != null) {
            if ("WALLET".equals(sale.payment)) benefits.balance(member, sale.customerId, "WALLET", -sale.totalCents, sale.id, "消费单储值支付");
            packages.forEach((packageId, quantity) -> benefits.packageUses(member, sale.customerId, packageId, -quantity, id));
        }
        status(sale, "CONFIRMED");
        audit.record(member, "SALE_CONFIRM", id, null);
        return new Detail(sale, details);
    }

    @Transactional
    public void cancel(Member member, long id) {
        var sale = lock(member, id);
        if ("CANCELLED".equals(sale.status)) return;
        if (!"DRAFT".equals(sale.status)) throw conflict("只有草稿可以作废");
        status(sale, "CANCELLED");
        audit.record(member, "SALE_CANCEL", id, null);
    }

    @Transactional
    public Detail reverse(Member member, long id, Reversal input) {
        var sale = lock(member, id);
        var details = linesFor(sale);
        if ("REVERSED".equals(sale.status)) return new Detail(sale, details);
        if (!"CONFIRMED".equals(sale.status)) throw conflict("只能冲销已确认单据");
        var returned = new TreeMap<Long, BigDecimal>();
        if (input.returns() != null) input.returns().forEach(row -> returned.merge(row.itemId(), row.quantity(), BigDecimal::add));
        if (!"MANUAL".equals(sale.source) && !returned.isEmpty()) throw invalid("历史消费未扣库存，不可退库");
        var original = stockQuantities(details);
        returned.forEach((itemId, amount) -> {
            if (original.getOrDefault(itemId, BigDecimal.ZERO).compareTo(amount) < 0) throw invalid("退回量超过原单实际出库量");
            inventory.orderChange(member, itemId, amount, "RETURN", sale.code);
        });
        if (sale.customerId != null && "MANUAL".equals(sale.source)) {
            if ("WALLET".equals(sale.payment)) benefits.balance(member, sale.customerId, "WALLET", sale.totalCents, sale.id, "冲销返还储值");
            packageQuantities(details).forEach((packageId, quantity) -> benefits.packageUses(member, sale.customerId, packageId, quantity, id));
        }
        sale.status = "REVERSED";
        sale.reversedAt = now();
        sale.reversalActorId = member.actorId();
        sale.reversalReason = input.reason().strip();
        sales.update(sale, StoreRules.<Sale>scope(member.storeId()).eq("id", id));
        audit.record(member, "SALE_REVERSE", id, sale.reversalReason);
        return new Detail(sale, details);
    }

    boolean hasHistory(long storeId, String sourceRef) {
        return sales.exists(StoreRules.<Sale>scope(storeId).eq("source", "EXCEL").eq("source_ref", sourceRef));
    }

    void importHistory(Member member, long batchId, String sourceRef, Long customerId, LocalDateTime occurredAt, String payment,
                       long discount, List<SaleLine> details) {
        var sale = new Sale();
        sale.storeId = member.storeId();
        sale.actorId = member.actorId();
        sale.importBatchId = batchId;
        sale.customerId = customerId;
        sale.occurredAt = occurredAt;
        sale.recordedAt = now();
        sale.source = "EXCEL";
        sale.sourceRef = sourceRef;
        sale.code = "X-" + UUID.randomUUID().toString().toUpperCase(Locale.ROOT);
        sale.status = "CONFIRMED";
        sale.payment = payment;
        sale.discountCents = discount;
        totals(sale, details);
        sales.insert(sale);
        saveLines(sale, details);
    }

    SaleLine snapshot(Member member, Customer customer, LineInput input) {
        var row = new SaleLine();
        row.kind = input.kind();
        row.referenceId = input.referenceId();
        row.quantity = input.quantity();
        row.packageId = input.packageId();
        int commissionRate = 0;
        if ("SERVICE".equals(row.kind)) {
            var project = catalog.project(member.storeId(), row.referenceId);
            if (!project.enabled) throw conflict("服务项目已停用");
            row.name = project.name;
            row.unit = "次";
            row.priceCents = customer != null && project.memberPriceCents != null ? project.memberPriceCents : project.priceCents;
            commissionRate = project.commissionBps;
            if (row.packageId != null) {
                if (customer == null || row.quantity.stripTrailingZeros().scale() > 0) throw invalid("套餐必须关联会员，且核销次数必须为整数");
                benefits.checkPackage(member.storeId(), customer.id, project.id, row.packageId, row.quantity.intValueExact());
                row.priceCents = 0L;
            }
        } else {
            if (row.packageId != null) throw invalid("商品和耗材不能使用套餐");
            var item = catalog.item(member.storeId(), row.referenceId);
            if (!item.enabled || !item.kind.equals(row.kind)) throw conflict("物料已停用或类型不匹配");
            row.name = item.name;
            row.unit = item.unit;
            row.priceCents = "GOODS".equals(row.kind) ? item.priceCents : 0L;
        }
        row.amountCents = amount(row.quantity, row.priceCents);
        row.commissionCents = amount(BigDecimal.valueOf(commissionRate, 4), row.amountCents);
        return row;
    }

    static long amount(BigDecimal quantity, long cents) {
        return quantity.multiply(BigDecimal.valueOf(cents)).setScale(0, RoundingMode.HALF_UP).longValueExact();
    }

    private void totals(Sale sale, List<SaleLine> details) {
        long gross = details.stream().mapToLong(row -> row.amountCents).sum();
        if (sale.discountCents > gross) throw invalid("优惠不能超过消费总额");
        sale.totalCents = gross - sale.discountCents;
        long grossCommission = details.stream().mapToLong(row -> row.commissionCents).sum();
        sale.commissionCents = gross == 0 ? 0 : BigDecimal.valueOf(grossCommission).multiply(BigDecimal.valueOf(sale.totalCents))
                .divide(BigDecimal.valueOf(gross), 0, RoundingMode.HALF_UP).longValueExact();
    }

    private void saveLines(Sale sale, List<SaleLine> details) {
        for (var row : details) {
            row.saleId = sale.id;
            row.storeId = sale.storeId;
            lines.insert(row);
        }
    }

    private List<SaleLine> linesFor(Sale sale) {
        return lines.selectList(StoreRules.<SaleLine>scope(sale.storeId).eq("sale_id", sale.id).orderByAsc("id"));
    }

    private Sale lock(Member member, long id) {
        var row = sales.selectOne(StoreRules.<Sale>scope(member.storeId()).eq("id", id).last("FOR UPDATE"));
        if (row == null) throw missing("消费单不存在");
        checkOperator(member, row);
        return row;
    }

    private void checkOperator(Member member, Sale sale) {
        if (!member.owner() && sale.actorId != member.actorId()) throw missing("消费单不存在");
    }

    private void status(Sale sale, String next) {
        sales.update(null, new UpdateWrapper<Sale>().eq("id", sale.id).eq("store_id", sale.storeId).set("status", next));
        sale.status = next;
    }

    private Map<Long, BigDecimal> stockQuantities(List<SaleLine> details) {
        var result = new TreeMap<Long, BigDecimal>();
        details.stream().filter(row -> !"SERVICE".equals(row.kind)).forEach(row -> result.merge(row.referenceId, row.quantity, BigDecimal::add));
        return result;
    }

    private Map<Long, Integer> packageQuantities(List<SaleLine> details) {
        var result = new TreeMap<Long, Integer>();
        details.stream().filter(row -> row.packageId != null).forEach(row -> result.merge(row.packageId, row.quantity.intValueExact(), Integer::sum));
        return result;
    }
}
