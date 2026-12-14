package io.github.lanxuan.lan.admin;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

public record AdminActor(long id, boolean platformAdmin) {
    public static AdminActor from(HttpServletRequest request) {
        var user = AdminSecurity.currentUser(request);
        if (user == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "请先登录");
        }
        return new AdminActor(user.id(), user.administrator());
    }
}
