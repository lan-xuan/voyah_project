package io.github.lanxuan.lan.store.service;

import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import io.github.lanxuan.lan.store.dao.*;
import io.github.lanxuan.lan.store.dto.StoreDto.*;
import io.github.lanxuan.lan.store.entity.StoreRows.*;
import io.github.lanxuan.lan.store.service.StoreAccess.Member;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.Objects;

import static io.github.lanxuan.lan.store.service.StoreRules.*;

@Service
@Profile("admin")
public class CatalogService {
    private final ItemDao items;
    private final ProjectDao projects;
    private final CustomerDao customers;
    private final InventoryDao inventory;
    private final MovementDao movements;

    public CatalogService(ItemDao items, ProjectDao projects, CustomerDao customers, InventoryDao inventory, MovementDao movements) {
        this.items = items;
        this.projects = projects;
        this.customers = customers;
        this.inventory = inventory;
        this.movements = movements;
    }

    public Page<Item> items(Member member, String search, int page, int size) {
        var query = StoreRules.<Item>scope(member.storeId()).eq(!member.owner(), "enabled", true);
        if (trim(search) != null) query.and(part -> part.like("name", search).or().like("code", search));
        return page(items, query, page, size);
    }

    public Page<Project> projects(Member member, String search, int page, int size) {
        var query = StoreRules.<Project>scope(member.storeId()).eq(!member.owner(), "enabled", true);
        if (trim(search) != null) query.and(part -> part.like("name", search).or().like("code", search));
        return page(projects, query, page, size);
    }

    public Page<CustomerView> customers(Member member, String search, int page, int size) {
        var query = StoreRules.<Customer>scope(member.storeId()).eq(!member.owner(), "enabled", true);
        if (!member.owner()) {
            if (trim(search) == null) return new Page<>(java.util.List.of(), 0, page, size);
            query.and(part -> part.eq("code", code(search)).or().eq("phone", search.strip()));
        } else if (trim(search) != null) {
            query.and(part -> part.like("name", search).or().like("code", search).or().eq("phone", search.strip()));
        }
        var rows = page(customers, query, page, size);
        return new Page<>(rows.items().stream().map(row -> customerView(member, row)).toList(), rows.total(), page, size);
    }

    @Transactional
    public Item saveItem(Member member, Long id, ItemInput input) {
        Item row = id == null ? new Item() : lockItem(member.storeId(), id);
        if (id != null && (!Objects.equals(row.unit, input.unit().strip()) || !Objects.equals(row.kind, input.kind()))
                && movements.exists(StoreRules.<Movement>scope(member.storeId()).eq("item_id", id))) {
            throw conflict("已有库存流水，不能修改类型或单位");
        }
        row.storeId = member.storeId();
        row.code = code(input.code());
        row.name = input.name().strip();
        row.kind = input.kind();
        row.unit = input.unit().strip();
        row.priceCents = input.priceCents();
        row.enabled = input.enabled();
        if (id == null) {
            items.insert(row);
            var balance = new Inventory();
            balance.storeId = member.storeId();
            balance.itemId = row.id;
            balance.quantity = BigDecimal.ZERO;
            inventory.insert(balance);
        } else items.update(row, StoreRules.<Item>scope(member.storeId()).eq("id", id));
        return row;
    }

    @Transactional
    public Project saveProject(Member member, Long id, ProjectInput input) {
        if (input.memberPriceCents() != null && input.memberPriceCents() > input.priceCents()) throw invalid("会员价不能高于参考售价");
        var row = id == null ? new Project() : find(projects, member.storeId(), id);
        row.storeId = member.storeId();
        row.code = code(input.code());
        row.name = input.name().strip();
        row.priceCents = input.priceCents();
        row.memberPriceCents = input.memberPriceCents();
        row.commissionBps = input.commissionBps();
        row.enabled = input.enabled();
        if (id == null) projects.insert(row);
        else projects.update(row, new UpdateWrapper<Project>().eq("store_id", member.storeId()).eq("id", id)
                .set(row.memberPriceCents == null, "member_price_cents", null));
        return row;
    }

    @Transactional
    public CustomerView saveCustomer(Member member, Long id, CustomerInput input) {
        if (!member.owner() && (id != null || !input.enabled())) throw forbidden();
        var row = id == null ? new Customer() : find(customers, member.storeId(), id);
        row.storeId = member.storeId();
        row.code = code(input.code());
        row.name = input.name().strip();
        row.phone = trim(input.phone());
        row.enabled = input.enabled();
        if (id == null) {
            row.walletCents = 0L;
            row.points = 0L;
            customers.insert(row);
        } else {
            customers.update(null, new UpdateWrapper<Customer>().eq("store_id", member.storeId()).eq("id", id)
                    .set("code", row.code).set("name", row.name).set("phone", row.phone).set("enabled", row.enabled));
        }
        return customerView(member, row);
    }

    Item item(long storeId, long id) { return find(items, storeId, id); }
    Project project(long storeId, long id) { return find(projects, storeId, id); }
    Customer customer(long storeId, long id) { return find(customers, storeId, id); }

    Item lockItem(long storeId, long id) {
        var row = items.selectOne(StoreRules.<Item>scope(storeId).eq("id", id).last("FOR UPDATE"));
        if (row == null) throw missing("物料不存在");
        return row;
    }

    Item itemByCode(long storeId, String value) { return items.selectOne(StoreRules.<Item>scope(storeId).eq("code", code(value))); }
    Project projectByCode(long storeId, String value) { return projects.selectOne(StoreRules.<Project>scope(storeId).eq("code", code(value))); }
    Customer customerByCode(long storeId, String value) { return customers.selectOne(StoreRules.<Customer>scope(storeId).eq("code", code(value))); }

    private CustomerView customerView(Member member, Customer row) {
        String phone = row.phone;
        if (!member.owner() && phone != null) phone = phone.length() <= 4 ? "****" : "****" + phone.substring(phone.length() - 4);
        return new CustomerView(row.id, row.code, row.name, phone, row.enabled,
                member.owner() ? row.walletCents : null, member.owner() ? row.points : null);
    }
}
