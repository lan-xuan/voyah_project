package io.github.lanxuan.lan.admin;

import com.zaxxer.hikari.HikariDataSource;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.logout.SecurityContextLogoutHandler;
import org.springframework.security.web.csrf.CsrfFilter;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

@Configuration(proxyBeanMethods = false)
@EnableWebSecurity
@Profile("admin")
class AdminSecurity {
    private static final String CURRENT_USER = AdminSecurity.class.getName() + ".currentUser";

    @Bean
    HikariDataSource adminDataSource(@Value("${lan.admin.database-url}") String url,
                                     @Value("${lan.admin.database-user}") String username,
                                     @Value("${lan.admin.database-password}") String password) {
        HikariDataSource dataSource = new HikariDataSource();
        dataSource.setJdbcUrl(url);
        dataSource.setUsername(username);
        dataSource.setPassword(password);
        return dataSource;
    }

    @Bean
    PasswordEncoder adminPasswordEncoder() {
        return new BCryptPasswordEncoder() {
            @Override
            public boolean matches(CharSequence rawPassword, String encodedPassword) {
                return AdminIdentity.fitsBcrypt(rawPassword) && super.matches(rawPassword, encodedPassword);
            }
        };
    }

    @Bean
    SecurityFilterChain adminFilterChain(HttpSecurity http, AdminIdentity identity, PasswordEncoder encoder) throws Exception {
        DaoAuthenticationProvider provider = new DaoAuthenticationProvider(identity);
        provider.setPasswordEncoder(encoder);
        return http.securityMatcher("/api/auth/**", "/api/admin/**", "/api/stores", "/api/stores/**")
                .authenticationProvider(provider)
                .requestCache(AbstractHttpConfigurer::disable)
                .addFilterBefore(new OncePerRequestFilter() {
                    @Override
                    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                                    FilterChain chain) throws ServletException, IOException {
                        var authentication = SecurityContextHolder.getContext().getAuthentication();
                        var current = identity.current(authentication);
                        current.ifPresent(user -> request.setAttribute(CURRENT_USER, user));
                        if (authentication != null && current.isEmpty()) {
                            new SecurityContextLogoutHandler().logout(request, response, authentication);
                        }
                        chain.doFilter(request, response);
                    }
                }, CsrfFilter.class)
                .authorizeHttpRequests(requests -> requests
                        .requestMatchers("/api/auth/csrf", "/api/auth/login").permitAll()
                        .requestMatchers("/api/admin/**").access((authentication, context) -> {
                            var user = currentUser(context.getRequest());
                            return new AuthorizationDecision(user != null && user.administrator());
                        })
                        .anyRequest().authenticated())
                .formLogin(login -> login.loginPage("/api/auth/login").loginProcessingUrl("/api/auth/login")
                        .successHandler((request, response, authentication) -> response.setStatus(204))
                        .failureHandler((request, response, exception) -> problem(response, 401, "Invalid username or password.")))
                .logout(logout -> logout.logoutUrl("/api/auth/logout").deleteCookies("LAN_SESSION")
                        .logoutSuccessHandler((request, response, authentication) -> response.setStatus(204)))
                .exceptionHandling(errors -> errors
                        .authenticationEntryPoint((request, response, exception) -> problem(response, 401, "Sign in to continue."))
                        .accessDeniedHandler((request, response, exception) -> problem(response, 403, "Access denied or invalid CSRF token.")))
                .build();
    }

    static AdminIdentity.CurrentUser currentUser(HttpServletRequest request) {
        return (AdminIdentity.CurrentUser) request.getAttribute(CURRENT_USER);
    }

    private static void problem(HttpServletResponse response, int status, String detail) throws IOException {
        response.setStatus(status);
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.getWriter().printf("{\"status\":%d,\"detail\":\"%s\"}", status, detail);
    }
}
