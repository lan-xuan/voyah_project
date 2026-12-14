package io.github.lanxuan.lan.admin;

import io.github.lanxuan.lan.admin.AdminModels.Menu;
import io.github.lanxuan.lan.admin.AdminModels.MenuEdit;
import io.github.lanxuan.lan.admin.AdminModels.NewRole;
import io.github.lanxuan.lan.admin.AdminModels.NewUser;
import io.github.lanxuan.lan.admin.AdminModels.Role;
import io.github.lanxuan.lan.admin.AdminModels.RoleEdit;
import io.github.lanxuan.lan.admin.AdminModels.User;
import io.github.lanxuan.lan.admin.AdminModels.UserEdit;
import io.github.lanxuan.lan.admin.AdminModels.UserPage;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.sql.Types;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

@Service
@Profile("admin")
public class AdminService {
    static final String MENU_SELECT = "SELECT id, parent_id, label, page_key, sort_order, enabled, system_entry FROM admin_menu";
    static final RowMapper<Menu> MENU_MAPPER = (row, rowNumber) -> new Menu(row.getLong("id"),
            row.getObject("parent_id", Long.class), row.getString("label"), row.getString("page_key"),
            row.getInt("sort_order"), row.getBoolean("enabled"), row.getBoolean("system_entry"));

    private static final String USER_SELECT = "SELECT id, username, display_name, enabled, protected_account FROM admin_user";
    private static final String USER_SEARCH = " WHERE LOCATE(:search, username) > 0 OR LOCATE(:search, LOWER(display_name)) > 0";
    private static final String ROLE_SELECT = "SELECT id, code, name, built_in FROM admin_role";
    private static final Set<String> PUBLIC_PAGES = Set.of("dashboard", "account");
    private static final RowMapper<User> USER_MAPPER = (row, rowNumber) -> new User(row.getLong("id"),
            row.getString("username"), row.getString("display_name"), row.getBoolean("enabled"),
            row.getBoolean("protected_account"), Set.of());
    private static final RowMapper<Role> ROLE_MAPPER = (row, rowNumber) -> new Role(row.getLong("id"),
            row.getString("code"), row.getString("name"), row.getBoolean("built_in"), Set.of());

    private final JdbcClient jdbc;
    private final AdminIdentity identity;

    AdminService(JdbcClient jdbc, AdminIdentity identity) {
        this.jdbc = jdbc;
        this.identity = identity;
    }

    public UserPage users(String query, int page, int pageSize) {
        String search = query.strip().toLowerCase(Locale.ROOT);
        int total = jdbc.sql("SELECT COUNT(*) FROM admin_user" + USER_SEARCH)
                .param("search", search).query(Integer.class).single();
        List<User> records = jdbc.sql(USER_SELECT + USER_SEARCH + " ORDER BY id LIMIT :limit OFFSET :offset")
                .param("search", search).param("limit", pageSize).param("offset", (long) (page - 1) * pageSize)
                .query(USER_MAPPER).list();
        if (records.isEmpty()) {
            return new UserPage(List.of(), total, page, pageSize);
        }
        Map<Long, Set<Long>> roles = grouped(jdbc.sql("""
                SELECT user_id AS owner_id, role_id AS target_id FROM admin_user_role
                WHERE user_id IN (:ids) ORDER BY role_id
                """).param("ids", records.stream().map(User::id).toList()));
        return new UserPage(records.stream().map(user -> new User(user.id(), user.username(), user.displayName(),
                user.enabled(), user.protectedAccount(), roles.getOrDefault(user.id(), Set.of()))).toList(), total, page, pageSize);
    }

    @Transactional
    public void createUser(NewUser user) {
        validateRoles(user.roleIds());
        jdbc.sql("""
                INSERT INTO admin_user (username, display_name, password_hash, enabled)
                VALUES (:username, :name, :hash, :enabled)
                """).param("username", user.username()).param("name", user.displayName().strip())
                .param("hash", identity.hashPassword(user.password())).param("enabled", user.enabled()).update();
        long id = jdbc.sql("SELECT id FROM admin_user WHERE username = :username")
                .param("username", user.username()).query(Long.class).single();
        setRoles(id, user.roleIds());
    }

    @Transactional
    public void updateUser(long id, UserEdit edit, long actorId) {
        User user = jdbc.sql(USER_SELECT + " WHERE id = :id FOR UPDATE").param("id", id).query(USER_MAPPER)
                .optional().orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "User not found."));
        validateRoles(edit.roleIds());
        if (user.protectedAccount() || id == actorId) {
            long administrator = jdbc.sql("SELECT id FROM admin_role WHERE code = 'ADMIN'").query(Long.class).single();
            if (!edit.enabled() || !edit.roleIds().contains(administrator)) {
                throw invalid("You cannot disable or remove administrator access from this account.");
            }
        }
        String hash = edit.password() == null ? null : identity.hashPassword(edit.password());
        int invalidate = hash != null || user.enabled() != edit.enabled() ? 1 : 0;
        jdbc.sql("""
                UPDATE admin_user SET display_name = :name, enabled = :enabled,
                    password_hash = COALESCE(:hash, password_hash), session_version = session_version + :invalidate
                WHERE id = :id
                """).param("name", edit.displayName().strip()).param("enabled", edit.enabled())
                .param("hash", hash, Types.VARCHAR).param("invalidate", invalidate).param("id", id).update();
        setRoles(id, edit.roleIds());
    }

    private void validateRoles(Set<Long> roleIds) {
        int found = jdbc.sql("SELECT COUNT(*) FROM admin_role WHERE id IN (:ids)").param("ids", roleIds)
                .query(Integer.class).single();
        if (found != roleIds.size()) {
            throw invalid("One or more roles do not exist.");
        }
    }

    private void setRoles(long userId, Set<Long> roleIds) {
        jdbc.sql("DELETE FROM admin_user_role WHERE user_id = :user").param("user", userId).update();
        for (long roleId : roleIds) {
            jdbc.sql("INSERT INTO admin_user_role (user_id, role_id) VALUES (:user, :role)")
                    .param("user", userId).param("role", roleId).update();
        }
    }

    public List<Role> roles() {
        Map<Long, Set<Long>> menus = grouped(jdbc.sql("""
                SELECT role_id AS owner_id, menu_id AS target_id FROM admin_role_menu ORDER BY menu_id
                """));
        return jdbc.sql(ROLE_SELECT + " ORDER BY id").query(ROLE_MAPPER).list().stream()
                .map(role -> new Role(role.id(), role.code(), role.name(), role.builtIn(), menus.getOrDefault(role.id(), Set.of())))
                .toList();
    }

    @Transactional
    public void createRole(NewRole role) {
        jdbc.sql("INSERT INTO admin_role (code, name) VALUES (:code, :name)")
                .param("code", role.code()).param("name", role.name().strip()).update();
        long id = jdbc.sql("SELECT id FROM admin_role WHERE code = :code")
                .param("code", role.code()).query(Long.class).single();
        setMenus(id, role.menuIds());
    }

    @Transactional
    public void updateRole(long id, RoleEdit edit) {
        Role role = getRole(id);
        if ("ADMIN".equals(role.code()) && !edit.menuIds().isEmpty()) {
            throw invalid("Administrator access is built in and does not use page grants.");
        }
        jdbc.sql("UPDATE admin_role SET name = :name WHERE id = :id")
                .param("name", edit.name().strip()).param("id", id).update();
        setMenus(id, edit.menuIds());
    }

    @Transactional
    public void deleteRole(long id) {
        if (getRole(id).builtIn()) {
            throw invalid("Built-in roles cannot be deleted.");
        }
        jdbc.sql("DELETE FROM admin_role WHERE id = :id").param("id", id).update();
    }

    private Role getRole(long id) {
        return jdbc.sql(ROLE_SELECT + " WHERE id = :id FOR UPDATE").param("id", id).query(ROLE_MAPPER)
                .optional().orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Role not found."));
    }

    private void setMenus(long roleId, Set<Long> menuIds) {
        if (!menuIds.isEmpty()) {
            int found = jdbc.sql("""
                    SELECT COUNT(*) FROM admin_menu WHERE NOT system_entry AND page_key IS NOT NULL AND id IN (:ids)
                    """).param("ids", menuIds).query(Integer.class).single();
            if (found != menuIds.size()) {
                throw invalid("Only non-system pages can be assigned to a role.");
            }
        }
        jdbc.sql("DELETE FROM admin_role_menu WHERE role_id = :role").param("role", roleId).update();
        for (long menuId : menuIds) {
            jdbc.sql("INSERT INTO admin_role_menu (role_id, menu_id) VALUES (:role, :menu)")
                    .param("role", roleId).param("menu", menuId).update();
        }
    }

    public List<Menu> menus() {
        return jdbc.sql(MENU_SELECT + " ORDER BY sort_order, id").query(MENU_MAPPER).list();
    }

    @Transactional(isolation = Isolation.SERIALIZABLE)
    public void createMenu(MenuEdit edit) {
        validateMenu(null, edit);
        menuValues(jdbc.sql("""
                INSERT INTO admin_menu (parent_id, label, page_key, sort_order, enabled)
                VALUES (:parent, :label, :pageKey, :sortOrder, :enabled)
                """), edit).update();
    }

    @Transactional(isolation = Isolation.SERIALIZABLE)
    public void updateMenu(long id, MenuEdit edit) {
        Menu menu = getMenu(id);
        validateMenu(menu, edit);
        menuValues(jdbc.sql("""
                UPDATE admin_menu SET parent_id = :parent, label = :label, page_key = :pageKey,
                    sort_order = :sortOrder, enabled = :enabled WHERE id = :id
                """), edit).param("id", id).update();
        if (edit.pageKey() == null) {
            jdbc.sql("DELETE FROM admin_role_menu WHERE menu_id = :id").param("id", id).update();
        }
    }

    @Transactional(isolation = Isolation.SERIALIZABLE)
    public void deleteMenu(long id) {
        if (getMenu(id).systemEntry()) {
            throw invalid("System menus cannot be deleted.");
        }
        jdbc.sql("DELETE FROM admin_menu WHERE id = :id").param("id", id).update();
    }

    private Menu getMenu(long id) {
        return jdbc.sql(MENU_SELECT + " WHERE id = :id FOR UPDATE").param("id", id).query(MENU_MAPPER)
                .optional().orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Menu not found."));
    }

    private void validateMenu(Menu menu, MenuEdit edit) {
        if (menu != null && menu.systemEntry()) {
            if (!edit.enabled() || !Objects.equals(menu.pageKey(), edit.pageKey())
                    || !Objects.equals(menu.parentId(), edit.parentId())) {
                throw invalid("Only the name and order of system menus can be changed.");
            }
            return;
        }
        if (edit.pageKey() != null && !PUBLIC_PAGES.contains(edit.pageKey())) {
            throw invalid("Choose a registered page.");
        }
        if (edit.parentId() != null) {
            if (edit.pageKey() == null || (menu != null && edit.parentId() == menu.id())) {
                throw invalid("Only pages can be placed inside a folder.");
            }
            Menu parent = getMenu(edit.parentId());
            if (parent.systemEntry() || parent.pageKey() != null || parent.parentId() != null) {
                throw invalid("Choose a top-level, non-system folder.");
            }
        }
        if (menu != null && menu.pageKey() == null && edit.pageKey() != null && jdbc.sql("""
                SELECT COUNT(*) FROM admin_menu WHERE parent_id = :id
                """).param("id", menu.id()).query(Integer.class).single() > 0) {
            throw invalid("Move the child pages before converting this folder to a page.");
        }
    }

    private static JdbcClient.StatementSpec menuValues(JdbcClient.StatementSpec sql, MenuEdit edit) {
        return sql.param("parent", edit.parentId(), Types.BIGINT).param("label", edit.label().strip())
                .param("pageKey", edit.pageKey(), Types.VARCHAR).param("sortOrder", edit.sortOrder()).param("enabled", edit.enabled());
    }

    private static Map<Long, Set<Long>> grouped(JdbcClient.StatementSpec sql) {
        return sql.query(result -> {
            Map<Long, Set<Long>> values = new HashMap<>();
            while (result.next()) {
                values.computeIfAbsent(result.getLong("owner_id"), id -> new LinkedHashSet<>()).add(result.getLong("target_id"));
            }
            return values;
        });
    }

    private static ResponseStatusException invalid(String reason) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, reason);
    }
}
