package com.lostfound.security;

import io.jsonwebtoken.Claims;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;
import java.util.Map;

/**
 * 解析 /api/** 请求头中的 JWT，把用户信息放入 request attribute。
 * 不在过滤器中直接拒绝请求，具体接口通过 AuthSupport 判断是否必须登录。
 */
@Component
public class JwtAuthFilter extends OncePerRequestFilter {

    private final JwtService jwtService;
    private final JdbcTemplate jdbc;

    public JwtAuthFilter(JwtService jwtService, JdbcTemplate jdbc) {
        this.jwtService = jwtService;
        this.jdbc = jdbc;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String uri = request.getRequestURI();
        if (uri.startsWith("/api/")) {
            String header = request.getHeader("Authorization");
            if (header != null && header.startsWith("Bearer ")) {
                String token = header.substring(7);
                try {
                    Claims claims = jwtService.parse(token);
                    Object id = claims.get("id");
                    if (id instanceof Number number) {
                        int userId = number.intValue();
                        // 每次请求校验账号状态，被封禁或已删除的账号立即失效
                        List<Map<String, Object>> users = jdbc.queryForList(
                                "SELECT status, role FROM users WHERE id = ?", userId);
                        if (users.isEmpty() || "banned".equals(String.valueOf(users.get(0).get("status")))) {
                            request.setAttribute(AuthSupport.ATTR_ERROR, "账号已被封禁或不存在");
                            chain.doFilter(request, response);
                            return;
                        }
                        request.setAttribute(AuthSupport.ATTR_USER_ID, userId);
                        // 角色也从数据库读取，避免管理员权限被回收后旧 token 仍可操作
                        request.setAttribute(AuthSupport.ATTR_ROLE, users.get(0).get("role"));
                    }
                    request.setAttribute(AuthSupport.ATTR_USERNAME, claims.get("username"));
                } catch (Exception e) {
                    request.setAttribute(AuthSupport.ATTR_ERROR, "token无效或已过期");
                }
            }
        }
        chain.doFilter(request, response);
    }
}
