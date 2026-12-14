package io.github.lanxuan.lan.admin;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.util.List;
import java.util.Set;

public final class AdminModels {
    private AdminModels() {
    }

    public record Csrf(String headerName, String token) {
    }

    public record Account(long id, String username, String displayName, boolean administrator, List<Menu> menus) {
    }

    public record User(long id, String username, String displayName, boolean enabled, boolean protectedAccount,
                       Set<Long> roleIds) {
    }

    public record UserPage(List<User> items, int total, int page, int pageSize) {
    }

    public record NewUser(@NotBlank @Pattern(regexp = "[a-z0-9][a-z0-9._-]{2,31}") String username,
                          @NotBlank @Size(max = 80) String displayName,
                          @NotBlank @Size(min = 12, max = 72) String password,
                          @NotNull Boolean enabled, @NotEmpty @Size(max = 100) Set<@NotNull @Positive Long> roleIds) {
    }

    public record UserEdit(@NotBlank @Size(max = 80) String displayName,
                           @Size(min = 12, max = 72) String password,
                           @NotNull Boolean enabled, @NotEmpty @Size(max = 100) Set<@NotNull @Positive Long> roleIds) {
    }

    public record Role(long id, String code, String name, boolean builtIn, Set<Long> menuIds) {
    }

    public record NewRole(@NotBlank @Pattern(regexp = "[A-Z][A-Z0-9_]{1,31}") String code,
                          @NotBlank @Size(max = 80) String name,
                          @NotNull @Size(max = 200) Set<@NotNull @Positive Long> menuIds) {
    }

    public record RoleEdit(@NotBlank @Size(max = 80) String name,
                           @NotNull @Size(max = 200) Set<@NotNull @Positive Long> menuIds) {
    }

    public record Menu(long id, Long parentId, String label, String pageKey, int sortOrder, boolean enabled,
                       boolean systemEntry) {
    }

    public record MenuEdit(@Positive Long parentId, @NotBlank @Size(max = 80) String label,
                           @Size(max = 32) String pageKey,
                           @NotNull @Min(0) @Max(9999) Integer sortOrder, @NotNull Boolean enabled) {
    }
}
