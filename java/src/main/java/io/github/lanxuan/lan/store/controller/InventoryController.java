package io.github.lanxuan.lan.store.controller;

import io.github.lanxuan.lan.admin.AdminActor;
import io.github.lanxuan.lan.store.dto.StoreDto.*;
import io.github.lanxuan.lan.store.entity.StoreRows.*;
import io.github.lanxuan.lan.store.service.*;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;

@RestController
@Profile("admin")
@RequestMapping("/api/stores/{storeId}/inventory")
public class InventoryController {
    private final StoreAccess access;
    private final InventoryService inventory;

    public InventoryController(StoreAccess access, InventoryService inventory) {
        this.access = access;
        this.inventory = inventory;
    }

    @GetMapping
    public Page<Inventory> balances(HttpServletRequest request, @PathVariable long storeId, @RequestParam(required = false) Long itemId,
                                    @RequestParam(defaultValue = "1") int page, @RequestParam(defaultValue = "20") int size) {
        return inventory.balances(access.member(AdminActor.from(request), storeId), itemId, page, size);
    }

    @GetMapping("/movements")
    public Page<Movement> movements(HttpServletRequest request, @PathVariable long storeId, @RequestParam(required = false) Long itemId,
                                   @RequestParam(required = false) String action, @RequestParam(required = false) LocalDate from,
                                   @RequestParam(required = false) LocalDate until, @RequestParam(defaultValue = "1") int page,
                                   @RequestParam(defaultValue = "20") int size) {
        return inventory.movements(access.owner(AdminActor.from(request), storeId), itemId, action, from, until, page, size);
    }

    @PostMapping("/movements")
    public Movement manual(HttpServletRequest request, @PathVariable long storeId, @Valid @RequestBody StockInput input) {
        return inventory.manual(access.owner(AdminActor.from(request), storeId), input);
    }
}
