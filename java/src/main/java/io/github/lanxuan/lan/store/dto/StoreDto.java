package io.github.lanxuan.lan.store.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

public final class StoreDto {
    private StoreDto() {}

    public static final long MONEY_LIMIT = 100_000_000L;

    public record Page<Data>(List<Data> items, long total, int page, int size) {}
    public record StoreView(long id, String name, String role) {}
    public record StaffView(long id, long userId, String username, String displayName, String role, boolean enabled) {}
    public record OpenStore(@NotBlank @Size(max = 100) String name, @Positive long ownerUserId) {}
    public record NewStaff(@NotBlank @Pattern(regexp = "[a-z0-9][a-z0-9._-]{2,31}") String username,
                           @NotBlank @Size(max = 80) String displayName,
                           @NotBlank @Size(min = 12, max = 72) String password) {
        @Override
        public String toString() { return "NewStaff[username=" + username + "]"; }
    }
    public record Enabled(@NotNull Boolean enabled) {}
    public record ItemInput(@NotBlank @Pattern(regexp = "[a-zA-Z0-9][a-zA-Z0-9._-]{0,31}") String code,
                            @NotBlank @Size(max = 100) String name, @Pattern(regexp = "GOODS|MATERIAL") @NotNull String kind,
                            @NotBlank @Size(max = 16) String unit, @Min(0) @Max(MONEY_LIMIT) long priceCents,
                            @NotNull Boolean enabled) {}
    public record ProjectInput(@NotBlank @Pattern(regexp = "[a-zA-Z0-9][a-zA-Z0-9._-]{0,31}") String code,
                               @NotBlank @Size(max = 100) String name, @Min(0) @Max(MONEY_LIMIT) long priceCents,
                               @Min(0) @Max(MONEY_LIMIT) Long memberPriceCents,
                               @Min(0) @Max(10000) int commissionBps, @NotNull Boolean enabled) {}
    public record CustomerInput(@NotBlank @Pattern(regexp = "[a-zA-Z0-9][a-zA-Z0-9._-]{0,31}") String code,
                                @NotBlank @Size(max = 100) String name, @Pattern(regexp = "[+0-9 -]{0,32}") String phone,
                                @NotNull Boolean enabled) {}
    public record CustomerView(long id, String code, String name, String phone, boolean enabled,
                               Long walletCents, Long points) {}
    public record StockInput(@Positive long itemId, @NotBlank @Pattern(regexp = "OPENING|RECEIPT|ADJUSTMENT") String action,
                             @NotNull @Digits(integer = 10, fraction = 3) BigDecimal quantity,
                             @NotBlank @Size(max = 250) String reason,
                             @NotBlank @Pattern(regexp = "[a-zA-Z0-9._-]{1,64}") String requestId) {}
    public record LineInput(@NotBlank @Pattern(regexp = "SERVICE|GOODS|MATERIAL") String kind, @Positive long referenceId,
                            @NotNull @DecimalMin(value = "0", inclusive = false) @Digits(integer = 6, fraction = 3) BigDecimal quantity,
                            @Positive Long packageId) {}
    public record SaleInput(@Positive Long customerId, @Size(max = 20) String plate, @NotNull LocalDateTime occurredAt,
                            @NotBlank @Pattern(regexp = "CASH|WECHAT|ALIPAY|CARD|OTHER|WALLET") String payment,
                            @Size(max = 250) String note, @Min(0) @Max(MONEY_LIMIT) long discountCents,
                            @NotEmpty @Size(max = 100) List<@NotNull @Valid LineInput> lines) {}
    public record ReturnInput(@Positive long itemId,
                              @NotNull @DecimalMin(value = "0", inclusive = false) @Digits(integer = 10, fraction = 3) BigDecimal quantity) {}
    public record Reversal(@NotBlank @Size(max = 250) String reason, @Size(max = 100) List<@NotNull @Valid ReturnInput> returns) {}
    public record BenefitInput(@NotBlank @Pattern(regexp = "WALLET|POINTS") String kind, @Min(-MONEY_LIMIT) @Max(MONEY_LIMIT) long delta,
                               @NotBlank @Size(max = 250) String reason) {}
    public record PackageInput(@Positive long projectId, @Min(1) @Max(1000) int uses, @NotBlank @Size(max = 250) String reason) {}
    public record SaleSummary(long id, String code, Long customerId, String customerName, String operatorName,
                              String status, String source, LocalDateTime occurredAt, long totalCents, long commissionCents) {}
    public record Report(long orders, long revenueCents, long reversedCents, long commissionCents) {}
    public record Commission(long userId, String name, long commissionCents) {}
}
