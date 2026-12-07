package com.lostfound.controller;

import com.lostfound.common.ApiException;
import com.lostfound.common.Db;
import com.lostfound.common.R;
import com.lostfound.security.AuthSupport;
import com.lostfound.security.JwtService;
import com.lostfound.service.Formatter;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.web.bind.annotation.*;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final JdbcTemplate jdbc;
    private final JwtService jwtService;
    private final BCryptPasswordEncoder passwordEncoder = new BCryptPasswordEncoder();

    public AuthController(JdbcTemplate jdbc, JwtService jwtService) {
        this.jdbc = jdbc;
        this.jwtService = jwtService;
    }

    @PostMapping("/register")
    public Map<String, Object> register(@RequestBody Map<String, Object> body) {
        String username = text(body.get("username"));
        String password = text(body.get("password"));
        String phone = text(body.get("phone"));
        String realName = body.get("realName") != null ? text(body.get("realName")) : text(body.get("real_name"));

        if (isBlank(username) || isBlank(password) || isBlank(realName) || isBlank(phone)) {
            throw new ApiException(400, "用户名、密码、真实姓名、手机号均为必填");
        }

        Integer exists = jdbc.queryForObject("SELECT COUNT(*) FROM users WHERE username = ?", Integer.class, username);
        if (exists != null && exists > 0) {
            throw new ApiException(409, "用户名已存在");
        }

        long id = Db.insert(jdbc,
                "INSERT INTO users (username, password_hash, real_name, phone) VALUES (?, ?, ?, ?)",
                username, passwordEncoder.encode(password), realName, phone);

        Map<String, Object> user = loadUser((int) id);
        String token = jwtService.generate(((Number) user.get("id")).intValue(), username, String.valueOf(user.get("role")));

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("user", user);
        data.put("token", token);
        return R.ok(data, "注册成功");
    }

    @PostMapping("/login")
    public Map<String, Object> login(@RequestBody Map<String, Object> body) {
        String username = text(body.get("username"));
        String password = text(body.get("password"));
        if (isBlank(username) || isBlank(password)) {
            throw new ApiException(400, "用户名和密码为必填");
        }

        List<Map<String, Object>> users = jdbc.queryForList("SELECT * FROM users WHERE username = ?", username);
        if (users.isEmpty()) {
            throw new ApiException(401, "用户名或密码错误");
        }
        Map<String, Object> row = users.get(0);
        String hash = text(get(row, "password_hash"));
        if (hash == null || !passwordEncoder.matches(password, hash)) {
            throw new ApiException(401, "用户名或密码错误");
        }
        if ("banned".equals(text(get(row, "status")))) {
            throw new ApiException(400, "账号已被封禁，请联系管理员");
        }

        int id = ((Number) get(row, "id")).intValue();
        String role = text(get(row, "role"));
        Map<String, Object> user = loadUser(id);
        String token = jwtService.generate(id, username, role);

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("user", user);
        data.put("token", token);
        return R.ok(data, "登录成功");
    }

    @GetMapping("/me")
    public Map<String, Object> me(HttpServletRequest request) {
        int userId = AuthSupport.requireUserId(request);
        Map<String, Object> user = loadUser(userId);
        if (user == null) {
            throw new ApiException(404, "用户不存在");
        }
        return R.ok(user);
    }

    private Map<String, Object> loadUser(int id) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT id, username, real_name, phone, avatar, credit_score, role, status, created_at "
                        + "FROM users WHERE id = ?", id);
        return rows.isEmpty() ? null : Formatter.user(rows.get(0));
    }

    private Object get(Map<String, Object> row, String key) {
        if (row.containsKey(key)) {
            return row.get(key);
        }
        for (Map.Entry<String, Object> entry : row.entrySet()) {
            if (entry.getKey().equalsIgnoreCase(key)) {
                return entry.getValue();
            }
        }
        return null;
    }

    private String text(Object value) {
        return value == null ? null : String.valueOf(value).trim();
    }

    private boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
