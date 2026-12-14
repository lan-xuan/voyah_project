package io.github.lanxuan.lan.store.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public final class StoreRows {
    private StoreRows() {}

    public abstract static class Row {
        @TableId(type = IdType.AUTO)
        public Long id;
    }

    public abstract static class Scoped extends Row {
        public Long storeId;
    }

    @TableName("shop_store")
    public static final class Store extends Row {
        public String name;
        public Boolean enabled;
    }

    @TableName("shop_store_user")
    public static final class Staff extends Scoped {
        public Long userId;
        public String role;
        public Boolean enabled;
    }

    @TableName("shop_item")
    public static final class Item extends Scoped {
        public String code;
        public String name;
        public String kind;
        public String unit;
        public Long priceCents;
        public Boolean enabled;
    }

    @TableName("shop_project")
    public static final class Project extends Scoped {
        public String code;
        public String name;
        public Long priceCents;
        public Long memberPriceCents;
        public Integer commissionBps;
        public Boolean enabled;
    }

    @TableName("shop_customer")
    public static final class Customer extends Scoped {
        public String code;
        public String name;
        public String phone;
        public Boolean enabled;
        public Long walletCents;
        public Long points;
    }

    @TableName("shop_inventory")
    public static final class Inventory extends Scoped {
        public Long itemId;
        public BigDecimal quantity;
    }

    @TableName("shop_movement")
    public static final class Movement extends Scoped {
        public Long itemId;
        public Long actorId;
        public String action;
        public BigDecimal priorQuantity;
        public BigDecimal delta;
        public BigDecimal afterQuantity;
        public String source;
        public String sourceRef;
        public String requestKey;
        public String reason;
        public LocalDateTime recordedAt;
    }

    @TableName("shop_sale")
    public static final class Sale extends Scoped {
        public String code;
        public Long customerId;
        public String plate;
        public String status;
        public String source;
        public String sourceRef;
        public Long importBatchId;
        public Long actorId;
        public LocalDateTime occurredAt;
        public LocalDateTime recordedAt;
        public LocalDateTime reversedAt;
        public String payment;
        public String note;
        public String reversalReason;
        public Long reversalActorId;
        public Long discountCents;
        public Long totalCents;
        public Long commissionCents;
    }

    @TableName("shop_sale_line")
    public static final class SaleLine extends Scoped {
        public Long saleId;
        public String kind;
        public Long referenceId;
        public String name;
        public String unit;
        public BigDecimal quantity;
        public Long priceCents;
        public Long amountCents;
        public Long commissionCents;
        public Long packageId;
    }

    @TableName("shop_audit")
    public static final class Audit extends Scoped {
        public Long actorId;
        public String action;
        public String target;
        public String reason;
        public LocalDateTime recordedAt;
    }

    @TableName("shop_import")
    public static final class ImportBatch extends Scoped {
        public Long actorId;
        public String template;
        public String state;
        public String fingerprint;
        public String payload;
        public LocalDateTime recordedAt;
    }

    @TableName("shop_benefit_log")
    public static final class BenefitLog extends Scoped {
        public Long customerId;
        public Long actorId;
        public String kind;
        public Long delta;
        public Long saleId;
        public String reason;
        public LocalDateTime recordedAt;
    }

    @TableName("shop_customer_package")
    public static final class CustomerPackage extends Scoped {
        public Long customerId;
        public Long projectId;
        public Integer purchasedUses;
        public Integer remainingUses;
        public LocalDateTime recordedAt;
    }

    @TableName("admin_user")
    public static final class Account extends Row {
        public String username;
        public String displayName;
        public String passwordHash;
        public Boolean enabled;
        public Boolean protectedAccount;
    }
}
