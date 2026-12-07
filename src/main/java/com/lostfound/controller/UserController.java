package com.lostfound.controller;

import com.lostfound.common.ApiException;
import com.lostfound.common.Db;
import com.lostfound.common.R;
import com.lostfound.security.AuthSupport;
import com.lostfound.service.Formatter;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/users")
public class UserController {

    private final JdbcTemplate jdbc;

    public UserController(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @GetMapping("/profile")
    public Map<String, Object> profile(HttpServletRequest request) {
        int userId = AuthSupport.requireUserId(request);
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT id, username, real_name, phone, avatar, credit_score, role, status, created_at "
                        + "FROM users WHERE id = ?", userId);
        if (rows.isEmpty()) {
            throw new ApiException(404, "用户不存在");
        }
        Map<String, Object> user = Formatter.user(rows.get(0));

        Integer postCount = jdbc.queryForObject(
                "SELECT COUNT(*) FROM items WHERE user_id = ?", Integer.class, userId);
        Integer matchedCount = jdbc.queryForObject(
                "SELECT COUNT(*) FROM matches m JOIN items li ON m.lost_item_id = li.id "
                        + "JOIN items fi ON m.found_item_id = fi.id "
                        + "WHERE (li.user_id = ? OR fi.user_id = ?) AND m.status = 'confirmed'",
                Integer.class, userId, userId);

        user.put("postCount", postCount == null ? 0 : postCount);
        user.put("matchedCount", matchedCount == null ? 0 : matchedCount);

        // 收到的评价（最近 20 条）与平均分
        List<Map<String, Object>> ratingRows = jdbc.queryForList(
                "SELECT r.*, u.username AS rater_name, u.avatar AS rater_avatar, i.title AS item_title "
                        + "FROM ratings r JOIN users u ON r.rater_id = u.id "
                        + "LEFT JOIN items i ON r.item_id = i.id "
                        + "WHERE r.rated_user_id = ? ORDER BY r.created_at DESC LIMIT 20", userId);
        List<Map<String, Object>> reviews = new ArrayList<>();
        for (Map<String, Object> row : ratingRows) {
            reviews.add(Formatter.rating(row));
        }
        Map<String, Object> avg = jdbc.queryForMap(
                "SELECT AVG(score) AS avg, COUNT(*) AS count FROM ratings WHERE rated_user_id = ?", userId);
        Object avgValue = avg.get("avg");
        user.put("reviews", reviews);
        user.put("avgScore", avgValue instanceof Number number
                ? Math.round(number.doubleValue() * 100) / 100.0 : 0);
        user.put("reviewCount", ((Number) avg.get("count")).intValue());
        return R.ok(user);
    }

    @PutMapping("/profile")
    public Map<String, Object> updateProfile(@RequestBody Map<String, Object> body,
                                             HttpServletRequest request) {
        int userId = AuthSupport.requireUserId(request);
        String realName = body.get("realName") != null
                ? text(body.get("realName")) : text(body.get("real_name"));
        String phone = text(body.get("phone"));
        String avatar = text(body.get("avatar"));

        jdbc.update("UPDATE users SET real_name = COALESCE(?, real_name), "
                        + "phone = COALESCE(?, phone), avatar = COALESCE(?, avatar) WHERE id = ?",
                blankToNull(realName), blankToNull(phone), blankToNull(avatar), userId);

        return R.ok(loadUser(userId), "更新成功");
    }

    @GetMapping("/{id}/ratings")
    public Map<String, Object> ratings(@PathVariable int id) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT r.*, u.username AS rater_name, u.avatar AS rater_avatar, i.title AS item_title "
                        + "FROM ratings r JOIN users u ON r.rater_id = u.id "
                        + "LEFT JOIN items i ON r.item_id = i.id "
                        + "WHERE r.rated_user_id = ? ORDER BY r.created_at DESC", id);

        List<Map<String, Object>> list = new ArrayList<>();
        for (Map<String, Object> row : rows) {
            list.add(Formatter.rating(row));
        }

        Map<String, Object> avg = jdbc.queryForMap(
                "SELECT AVG(score) AS avg, COUNT(*) AS count FROM ratings WHERE rated_user_id = ?", id);
        Object avgValue = avg.get("avg");

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("list", list);
        data.put("avgScore", avgValue instanceof Number number ? Math.round(number.doubleValue() * 100) / 100.0 : 0);
        data.put("count", ((Number) avg.get("count")).intValue());
        return R.ok(data);
    }

    @PostMapping("/{id}/ratings")
    public Map<String, Object> addRating(@PathVariable int id, @RequestBody Map<String, Object> body,
                                         HttpServletRequest request) {
        int userId = AuthSupport.requireUserId(request);
        if (id == userId) {
            throw new ApiException(400, "不能评价自己");
        }

        Object scoreValue = body.get("rating") != null ? body.get("rating") : body.get("score");
        Integer score = toInt(scoreValue);
        if (score == null || score < 1 || score > 5) {
            throw new ApiException(400, "评分需为1-5之间的整数");
        }
        String comment = text(body.get("content") != null ? body.get("content") : body.get("comment"));
        Integer itemId = toInt(body.get("item_id"));

        Integer existing = jdbc.queryForObject(
                "SELECT COUNT(*) FROM ratings WHERE rater_id = ? AND rated_user_id = ? AND item_id IS ?",
                Integer.class, userId, id, itemId);
        if (existing != null && existing > 0) {
            throw new ApiException(409, "已评价过该用户");
        }

        long ratingId = Db.insert(jdbc,
                "INSERT INTO ratings (rater_id, rated_user_id, item_id, score, comment) VALUES (?, ?, ?, ?, ?)",
                userId, id, itemId, score, comment);

        // 评价后按平均分刷新信用分
        jdbc.update("UPDATE users SET credit_score = COALESCE("
                + "(SELECT CAST(ROUND(AVG(score) * 20) AS INTEGER) FROM ratings WHERE rated_user_id = ?), 100) "
                + "WHERE id = ?", id, id);

        Map<String, Object> row = jdbc.queryForMap(
                "SELECT r.*, u.username AS rater_name, u.avatar AS rater_avatar, i.title AS item_title "
                        + "FROM ratings r JOIN users u ON r.rater_id = u.id "
                        + "LEFT JOIN items i ON r.item_id = i.id WHERE r.id = ?", ratingId);
        return R.ok(Formatter.rating(row), "评价成功");
    }

    @PostMapping("/{id}/report")
    public Map<String, Object> report(@PathVariable int id, @RequestBody Map<String, Object> body,
                                      HttpServletRequest request) {
        int userId = AuthSupport.requireUserId(request);
        String reason = text(body.get("reason"));
        if (reason == null || reason.isBlank()) {
            throw new ApiException(400, "举报原因为必填");
        }
        if (id == userId) {
            throw new ApiException(400, "不能举报自己");
        }
        Integer itemId = toInt(body.get("item_id"));

        long reportId = Db.insert(jdbc,
                "INSERT INTO reports (reporter_id, reported_user_id, item_id, reason) VALUES (?, ?, ?, ?)",
                userId, id, itemId, reason);
        Map<String, Object> report = jdbc.queryForMap("SELECT * FROM reports WHERE id = ?", reportId);
        return R.ok(report, "举报已提交");
    }

    private Map<String, Object> loadUser(int userId) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT id, username, real_name, phone, avatar, credit_score, role, status, created_at "
                        + "FROM users WHERE id = ?", userId);
        return rows.isEmpty() ? null : Formatter.user(rows.get(0));
    }

    private String text(Object value) {
        return value == null ? null : String.valueOf(value).trim();
    }

    private String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }

    private Integer toInt(Object value) {
        if (value instanceof Number number) {
            return number.intValue();
        }
        try {
            return value == null ? null : Integer.valueOf(String.valueOf(value).trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
