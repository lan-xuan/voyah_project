package io.github.lanxuan.lan.admin;

import io.github.lanxuan.lan.admin.AdminModels.Account;
import io.github.lanxuan.lan.admin.AdminModels.Csrf;
import io.github.lanxuan.lan.admin.AdminModels.Menu;
import io.github.lanxuan.lan.admin.AdminModels.MenuEdit;
import io.github.lanxuan.lan.admin.AdminModels.NewRole;
import io.github.lanxuan.lan.admin.AdminModels.NewUser;
import io.github.lanxuan.lan.admin.AdminModels.Role;
import io.github.lanxuan.lan.admin.AdminModels.RoleEdit;
import io.github.lanxuan.lan.admin.AdminModels.UserEdit;
import io.github.lanxuan.lan.admin.AdminModels.UserPage;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

@RestController
@Profile("admin")
class AdminController {
    private final AdminIdentity identity;
    private final AdminService service;

    AdminController(AdminIdentity identity, AdminService service) {
        this.identity = identity;
        this.service = service;
    }

    @GetMapping("/api/auth/csrf")
    Csrf csrf(CsrfToken csrf) {
        return new Csrf(csrf.getHeaderName(), csrf.getToken());
    }

    @GetMapping("/api/auth/me")
    Account me(HttpServletRequest request) {
        return identity.account(AdminSecurity.currentUser(request));
    }

    @GetMapping("/api/admin/users")
    UserPage users(@RequestParam(defaultValue = "") @Size(max = 80) String query,
                   @RequestParam(defaultValue = "1") @Min(1) int page,
                   @RequestParam(defaultValue = "20") @Min(1) @Max(100) int pageSize) {
        return service.users(query, page, pageSize);
    }

    @PostMapping("/api/admin/users")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void createUser(@Valid @RequestBody NewUser user) {
        service.createUser(user);
    }

    @PutMapping("/api/admin/users/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void updateUser(@PathVariable long id, @Valid @RequestBody UserEdit user, HttpServletRequest request) {
        service.updateUser(id, user, AdminSecurity.currentUser(request).id());
    }

    @GetMapping("/api/admin/roles")
    List<Role> roles() {
        return service.roles();
    }

    @PostMapping("/api/admin/roles")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void createRole(@Valid @RequestBody NewRole role) {
        service.createRole(role);
    }

    @PutMapping("/api/admin/roles/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void updateRole(@PathVariable long id, @Valid @RequestBody RoleEdit role) {
        service.updateRole(id, role);
    }

    @DeleteMapping("/api/admin/roles/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void deleteRole(@PathVariable long id) {
        service.deleteRole(id);
    }

    @GetMapping("/api/admin/menus")
    List<Menu> menus() {
        return service.menus();
    }

    @PostMapping("/api/admin/menus")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void createMenu(@Valid @RequestBody MenuEdit menu) {
        service.createMenu(menu);
    }

    @PutMapping("/api/admin/menus/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void updateMenu(@PathVariable long id, @Valid @RequestBody MenuEdit menu) {
        service.updateMenu(id, menu);
    }

    @DeleteMapping("/api/admin/menus/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void deleteMenu(@PathVariable long id) {
        service.deleteMenu(id);
    }

    @ExceptionHandler(ResponseStatusException.class)
    ProblemDetail businessError(ResponseStatusException error) {
        return error.getBody();
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    ProblemDetail conflict() {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, "A record with this identifier already exists or is still in use.");
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    ProblemDetail invalidBody(MethodArgumentNotValidException error) {
        var field = error.getBindingResult().getFieldError();
        String detail = field == null ? "Invalid request." : field.getField() + ": " + field.getDefaultMessage();
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, detail);
    }

    @ExceptionHandler(HandlerMethodValidationException.class)
    ProblemDetail invalidQuery() {
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, "Invalid query or pagination values.");
    }
}
