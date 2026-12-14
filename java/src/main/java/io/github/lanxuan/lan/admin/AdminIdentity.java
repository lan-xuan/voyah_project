package io.github.lanxuan.lan.admin;

import io.github.lanxuan.lan.admin.AdminModels.Account;
import io.github.lanxuan.lan.admin.AdminModels.Menu;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.io.Serial;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

@Service
@Profile("admin")
public class AdminIdentity implements UserDetailsService, ApplicationRunner {
    private static final Logger LOG = LoggerFactory.getLogger(AdminIdentity.class);
    private final JdbcClient jdbc;
    private final PasswordEncoder encoder;
    private final String bootstrapPassword;

    AdminIdentity(JdbcClient jdbc, PasswordEncoder encoder,
                  @Value("${lan.admin.bootstrap-password:}") String bootstrapPassword) {
        this.jdbc = jdbc;
        this.encoder = encoder;
        this.bootstrapPassword = bootstrapPassword;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments arguments) {
        if (jdbc.sql("SELECT COUNT(*) FROM admin_user WHERE protected_account").query(Integer.class).single() > 0) {
            return;
        }
        if (bootstrapPassword.isEmpty()) {
            LOG.warn("Set lan.admin.bootstrap-password in the active environment configuration on first startup to create the admin account.");
            return;
        }
        jdbc.sql("""
                INSERT INTO admin_user (username, display_name, password_hash, enabled, protected_account)
                VALUES ('admin', 'Administrator', :hash, TRUE, TRUE)
                """).param("hash", hashPassword(bootstrapPassword)).update();
        jdbc.sql("""
                INSERT INTO admin_user_role (user_id, role_id)
                SELECT admin_user.id, admin_role.id FROM admin_user CROSS JOIN admin_role
                WHERE admin_user.username = 'admin' AND admin_role.code = 'ADMIN'
                """).update();
    }

    String hashPassword(String password) {
        if (password.isBlank() || password.length() < 12 || !fitsBcrypt(password)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Use at least 12 characters and at most 72 UTF-8 bytes for the password.");
        }
        return encoder.encode(password);
    }

    static boolean fitsBcrypt(CharSequence password) {
        return password.toString().getBytes(StandardCharsets.UTF_8).length <= 72;
    }

    @Override
    public UserDetails loadUserByUsername(String username) {
        return jdbc.sql("""
                SELECT id, username, password_hash, enabled, session_version FROM admin_user WHERE username = :name
                """).param("name", username).query((row, rowNumber) -> new Principal(row.getLong("id"),
                row.getLong("session_version"), row.getString("username"), row.getString("password_hash"),
                row.getBoolean("enabled"))).optional().orElseThrow(() -> new UsernameNotFoundException("Unknown user"));
    }

    Optional<CurrentUser> current(Authentication authentication) {
        if (authentication == null || !(authentication.getPrincipal() instanceof Principal principal)) {
            return Optional.empty();
        }
        return jdbc.sql("""
                SELECT account.id, account.username, account.display_name, EXISTS (
                    SELECT 1 FROM admin_user_role assignment JOIN admin_role role ON role.id = assignment.role_id
                    WHERE assignment.user_id = account.id AND role.code = 'ADMIN'
                ) AS administrator FROM admin_user account
                WHERE account.id = :id AND account.enabled AND account.session_version = :version
                """).param("id", principal.id).param("version", principal.sessionVersion)
                .query((row, rowNumber) -> new CurrentUser(row.getLong("id"), row.getString("username"),
                        row.getString("display_name"), row.getBoolean("administrator"))).optional();
    }

    Account account(CurrentUser current) {
        List<Menu> entries = jdbc.sql(AdminService.MENU_SELECT + " ORDER BY sort_order, id")
                .query(AdminService.MENU_MAPPER).list();
        Set<Long> allowed = current.administrator() ? Set.of() : Set.copyOf(jdbc.sql("""
                SELECT DISTINCT grant_entry.menu_id FROM admin_role_menu grant_entry
                JOIN admin_user_role assignment ON assignment.role_id = grant_entry.role_id
                WHERE assignment.user_id = :id
                """).param("id", current.id()).query(Long.class).list());
        Set<Long> enabledFolders = entries.stream().filter(entry -> entry.enabled() && entry.pageKey() == null)
                .filter(entry -> current.administrator() || !entry.systemEntry())
                .map(Menu::id).collect(Collectors.toSet());
        List<Menu> leaves = entries.stream().filter(entry -> entry.enabled() && entry.pageKey() != null)
                .filter(entry -> current.administrator() || (!entry.systemEntry() && allowed.contains(entry.id())))
                .filter(entry -> entry.parentId() == null || enabledFolders.contains(entry.parentId())).toList();
        Set<Long> leafIds = leaves.stream().map(Menu::id).collect(Collectors.toSet());
        Set<Long> parents = leaves.stream().map(Menu::parentId).filter(java.util.Objects::nonNull)
                .collect(Collectors.toSet());
        List<Menu> navigation = entries.stream().filter(entry -> leafIds.contains(entry.id()) || parents.contains(entry.id())).toList();
        return new Account(current.id(), current.username(), current.displayName(), current.administrator(), navigation);
    }

    record CurrentUser(long id, String username, String displayName, boolean administrator) {
    }

    static final class Principal extends User {
        @Serial
        private static final long serialVersionUID = 1L;

        private final long id;
        private final long sessionVersion;

        Principal(long id, long sessionVersion, String username, String password, boolean enabled) {
            super(username, password, enabled, true, true, true, List.of());
            this.id = id;
            this.sessionVersion = sessionVersion;
        }
    }
}
