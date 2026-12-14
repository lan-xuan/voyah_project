package io.github.lanxuan.lan.store.controller;

import io.github.lanxuan.lan.admin.AdminActor;
import io.github.lanxuan.lan.store.dto.StoreDto.*;
import io.github.lanxuan.lan.store.service.*;
import io.github.lanxuan.lan.store.service.SaleService.*;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;

@RestController
@Profile("admin")
@RequestMapping("/api/stores/{storeId}")
public class SaleController {
    private final StoreAccess access;
    private final SaleService sales;

    public SaleController(StoreAccess access, SaleService sales) {
        this.access = access;
        this.sales = sales;
    }

    @GetMapping("/sales")
    public Page<SaleSummary> list(HttpServletRequest request, @PathVariable long storeId, @RequestParam(required = false) Long actorId,
                                 @RequestParam(required = false) LocalDate from, @RequestParam(required = false) LocalDate until,
                                 @RequestParam(required = false) String code, @RequestParam(required = false) String customerType,
                                 @RequestParam(defaultValue = "1") int page, @RequestParam(defaultValue = "20") int size) {
        return sales.list(access.member(AdminActor.from(request), storeId), actorId, from, until, code, customerType, page, size);
    }

    @GetMapping("/sales/{id}")
    public Detail detail(HttpServletRequest request, @PathVariable long storeId, @PathVariable long id) {
        return sales.detail(access.member(AdminActor.from(request), storeId), id);
    }

    @PostMapping("/sales")
    @ResponseStatus(HttpStatus.CREATED)
    public Detail create(HttpServletRequest request, @PathVariable long storeId, @Valid @RequestBody SaleInput input) {
        return sales.draft(access.member(AdminActor.from(request), storeId), null, input);
    }

    @PutMapping("/sales/{id}")
    public Detail update(HttpServletRequest request, @PathVariable long storeId, @PathVariable long id, @Valid @RequestBody SaleInput input) {
        return sales.draft(access.member(AdminActor.from(request), storeId), id, input);
    }

    @PostMapping("/sales/{id}/confirm")
    public Detail confirm(HttpServletRequest request, @PathVariable long storeId, @PathVariable long id) {
        return sales.confirm(access.member(AdminActor.from(request), storeId), id);
    }

    @PostMapping("/sales/{id}/cancel")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void cancel(HttpServletRequest request, @PathVariable long storeId, @PathVariable long id) {
        sales.cancel(access.member(AdminActor.from(request), storeId), id);
    }

    @PostMapping("/sales/{id}/reverse")
    public Detail reverse(HttpServletRequest request, @PathVariable long storeId, @PathVariable long id, @Valid @RequestBody Reversal input) {
        return sales.reverse(access.owner(AdminActor.from(request), storeId), id, input);
    }

    @GetMapping("/reports/daily")
    public Daily daily(HttpServletRequest request, @PathVariable long storeId, @RequestParam LocalDate day) {
        return sales.report(access.owner(AdminActor.from(request), storeId), day);
    }
}
