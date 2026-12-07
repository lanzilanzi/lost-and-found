package com.lostfound.security;

import com.lostfound.common.ApiException;
import jakarta.servlet.http.HttpServletRequest;

public final class AuthSupport {

    public static final String ATTR_USER_ID = "authUserId";
    public static final String ATTR_USERNAME = "authUsername";
    public static final String ATTR_ROLE = "authRole";
    public static final String ATTR_ERROR = "authError";

    private AuthSupport() {
    }

    public static int requireUserId(HttpServletRequest request) {
        Object error = request.getAttribute(ATTR_ERROR);
        if (error != null) {
            throw new ApiException(401, String.valueOf(error));
        }
        Object id = request.getAttribute(ATTR_USER_ID);
        if (!(id instanceof Integer userId)) {
            throw new ApiException(401, "未提供认证token");
        }
        return userId;
    }

    public static String role(HttpServletRequest request) {
        Object role = request.getAttribute(ATTR_ROLE);
        return role == null ? null : String.valueOf(role);
    }

    public static int requireAdmin(HttpServletRequest request) {
        int userId = requireUserId(request);
        if (!"admin".equals(role(request))) {
            throw new ApiException(403, "需要管理员权限");
        }
        return userId;
    }
}
