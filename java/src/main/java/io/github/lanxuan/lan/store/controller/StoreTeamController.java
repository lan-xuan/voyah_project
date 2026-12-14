package io.github.lanxuan.lan.store.controller;

import io.github.lanxuan.lan.admin.AdminActor;
import io.github.lanxuan.lan.store.dto.StoreDto.*;
import io.github.lanxuan.lan.store.service.*;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@Profile("admin")
public class StoreTeamController {
    private final StoreAccess access;
    private final StoreTeamService team;
    private final AuditService audit;

    public StoreTeamController(StoreAccess access, StoreTeamService team, AuditService audit) {
        this.access = access;
        this.team = team;
        this.audit = audit;
    }

    @GetMapping("/api/stores")
    public List<StoreView> stores(HttpServletRequest request) { return team.memberships(AdminActor.from(request)); }

    @PostMapping("/api/admin/stores")
    @ResponseStatus(HttpStatus.CREATED)
    public StoreView open(HttpServletRequest request, @Valid @RequestBody OpenStore input) { return team.open(AdminActor.from(request), input); }

    @GetMapping("/api/stores/{storeId}/staff")
    public List<StaffView> staff(HttpServletRequest request, @PathVariable long storeId) { return team.roster(access.owner(AdminActor.from(request), storeId)); }

    @PostMapping("/api/stores/{storeId}/staff")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Long> createStaff(HttpServletRequest request, @PathVariable long storeId, @Valid @RequestBody NewStaff input) {
        return Map.of("id", team.newStaff(access.owner(AdminActor.from(request), storeId), input));
    }

    @PutMapping("/api/stores/{storeId}/staff/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void setStaff(HttpServletRequest request, @PathVariable long storeId, @PathVariable long id, @Valid @RequestBody Enabled input) {
        team.setStaffEnabled(access.owner(AdminActor.from(request), storeId), id, input.enabled());
    }

    @GetMapping("/api/stores/{storeId}/audit")
    public Page<?> audit(HttpServletRequest request, @PathVariable long storeId,
                         @RequestParam(defaultValue = "1") int page, @RequestParam(defaultValue = "20") int size) {
        return audit.list(access.owner(AdminActor.from(request), storeId), page, size);
    }
}
