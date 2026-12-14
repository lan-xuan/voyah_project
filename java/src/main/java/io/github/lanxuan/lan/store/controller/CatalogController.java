package io.github.lanxuan.lan.store.controller;

import io.github.lanxuan.lan.admin.AdminActor;
import io.github.lanxuan.lan.store.dto.StoreDto.*;
import io.github.lanxuan.lan.store.entity.StoreRows.*;
import io.github.lanxuan.lan.store.service.*;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@Profile("admin")
@RequestMapping("/api/stores/{storeId}")
public class CatalogController {
    private final StoreAccess access;
    private final CatalogService catalog;
    private final BenefitService benefits;

    public CatalogController(StoreAccess access, CatalogService catalog, BenefitService benefits) {
        this.access = access;
        this.catalog = catalog;
        this.benefits = benefits;
    }

    @GetMapping("/items")
    public Page<Item> items(HttpServletRequest request, @PathVariable long storeId, @RequestParam(required = false) String search,
                            @RequestParam(defaultValue = "1") int page, @RequestParam(defaultValue = "20") int size) {
        return catalog.items(access.member(AdminActor.from(request), storeId), search, page, size);
    }

    @PostMapping("/items")
    @ResponseStatus(HttpStatus.CREATED)
    public Item createItem(HttpServletRequest request, @PathVariable long storeId, @Valid @RequestBody ItemInput input) {
        return catalog.saveItem(access.owner(AdminActor.from(request), storeId), null, input);
    }

    @PutMapping("/items/{id}")
    public Item updateItem(HttpServletRequest request, @PathVariable long storeId, @PathVariable long id, @Valid @RequestBody ItemInput input) {
        return catalog.saveItem(access.owner(AdminActor.from(request), storeId), id, input);
    }

    @GetMapping("/projects")
    public Page<Project> projects(HttpServletRequest request, @PathVariable long storeId, @RequestParam(required = false) String search,
                                  @RequestParam(defaultValue = "1") int page, @RequestParam(defaultValue = "20") int size) {
        return catalog.projects(access.member(AdminActor.from(request), storeId), search, page, size);
    }

    @PostMapping("/projects")
    @ResponseStatus(HttpStatus.CREATED)
    public Project createProject(HttpServletRequest request, @PathVariable long storeId, @Valid @RequestBody ProjectInput input) {
        return catalog.saveProject(access.owner(AdminActor.from(request), storeId), null, input);
    }

    @PutMapping("/projects/{id}")
    public Project updateProject(HttpServletRequest request, @PathVariable long storeId, @PathVariable long id, @Valid @RequestBody ProjectInput input) {
        return catalog.saveProject(access.owner(AdminActor.from(request), storeId), id, input);
    }

    @GetMapping("/customers")
    public Page<CustomerView> customers(HttpServletRequest request, @PathVariable long storeId, @RequestParam(required = false) String search,
                                        @RequestParam(defaultValue = "1") int page, @RequestParam(defaultValue = "20") int size) {
        return catalog.customers(access.member(AdminActor.from(request), storeId), search, page, size);
    }

    @PostMapping("/customers")
    @ResponseStatus(HttpStatus.CREATED)
    public CustomerView register(HttpServletRequest request, @PathVariable long storeId, @Valid @RequestBody CustomerInput input) {
        return catalog.saveCustomer(access.member(AdminActor.from(request), storeId), null, input);
    }

    @PutMapping("/customers/{id}")
    public CustomerView updateCustomer(HttpServletRequest request, @PathVariable long storeId, @PathVariable long id, @Valid @RequestBody CustomerInput input) {
        return catalog.saveCustomer(access.owner(AdminActor.from(request), storeId), id, input);
    }

    @GetMapping("/customers/{id}/benefits")
    public Page<BenefitLog> ledger(HttpServletRequest request, @PathVariable long storeId, @PathVariable long id,
                                   @RequestParam(defaultValue = "1") int page, @RequestParam(defaultValue = "20") int size) {
        return benefits.ledger(access.owner(AdminActor.from(request), storeId), id, page, size);
    }

    @PostMapping("/customers/{id}/benefits")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void adjust(HttpServletRequest request, @PathVariable long storeId, @PathVariable long id, @Valid @RequestBody BenefitInput input) {
        benefits.adjust(access.owner(AdminActor.from(request), storeId), id, input);
    }

    @GetMapping("/customers/{id}/packages")
    public Page<CustomerPackage> packages(HttpServletRequest request, @PathVariable long storeId, @PathVariable long id,
                                         @RequestParam(defaultValue = "1") int page, @RequestParam(defaultValue = "20") int size) {
        return benefits.packages(access.owner(AdminActor.from(request), storeId), id, page, size);
    }

    @PostMapping("/customers/{id}/packages")
    @ResponseStatus(HttpStatus.CREATED)
    public CustomerPackage issue(HttpServletRequest request, @PathVariable long storeId, @PathVariable long id, @Valid @RequestBody PackageInput input) {
        return benefits.issue(access.owner(AdminActor.from(request), storeId), id, input);
    }
}
