package com.lostfound.controller;

import com.lostfound.common.ApiException;
import com.lostfound.common.R;
import com.lostfound.security.AuthSupport;
import com.lostfound.service.Formatter;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/admin")
public class AdminController {

    private final JdbcTemplate jdbc;

    @Value("${app.upload-dir:uploads}")
    private String uploadDir;

    public AdminController(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @GetMapping({"/stats", "/overview"})
    public Map<String, Object> stats(HttpServletRequest request) {
        AuthSupport.requireAdmin(request);
        return R.ok(buildStats());
    }

    @GetMapping("/items")
    public Map<String, Object> items(@RequestParam(required = false) String type,
                                     @RequestParam(required = false) String status,
                                     @RequestParam(defaultValue = "1") String page,
                                     @RequestParam(defaultValue = "20") String pageSize,
                                     HttpServletRequest request) {
        AuthSupport.requireAdmin(request);

        int pageNum = Math.max(1, parseInt(page, 1));
        int size = Math.min(100, Math.max(1, parseInt(pageSize, 20)));
        int offset = (pageNum - 1) * size;

        List<String> where = new ArrayList<>();
        List<Object> args = new ArrayList<>();
        if (type != null && !type.isBlank()) {
            where.add("i.type = ?");
            args.add(type);
        }
        if (status != null && !status.isBlank()) {
            where.add("i.status = ?");
            args.add("open".equals(status) ? "active" : status);
        }
        String whereClause = where.isEmpty() ? "" : "WHERE " + String.join(" AND ", where);

        Integer total = jdbc.queryForObject(
                "SELECT COUNT(*) FROM items i " + whereClause, Integer.class, args.toArray());

        List<Object> listArgs = new ArrayList<>(args);
        listArgs.add(size);
        listArgs.add(offset);
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT i.*, u.username, u.avatar FROM items i LEFT JOIN users u ON i.user_id = u.id "
                        + whereClause + " ORDER BY i.created_at DESC LIMIT ? OFFSET ?", listArgs.toArray());

        List<Map<String, Object>> list = new ArrayList<>();
        for (Map<String, Object> row : rows) {
            list.add(Formatter.item(row));
        }

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("list", list);
        data.put("total", total == null ? 0 : total);
        data.put("page", pageNum);
        data.put("pageSize", size);
        return R.ok(data);
    }

    @DeleteMapping("/items/{id}")
    public Map<String, Object> deleteItem(@PathVariable int id, HttpServletRequest request) {
        AuthSupport.requireAdmin(request);
        List<Map<String, Object>> rows = jdbc.queryForList("SELECT * FROM items WHERE id = ?", id);
        if (rows.isEmpty()) {
            throw new ApiException(404, "物品不存在");
        }
        Object imagePath = get(rows.get(0), "image_path");
        if (imagePath != null) {
            for (String path : String.valueOf(imagePath).split(",")) {
                String image = path.trim();
                if (image.startsWith("/uploads/")) {
                    Path file = Path.of(uploadDir).toAbsolutePath().normalize()
                            .resolve(image.substring("/uploads/".length()));
                    try {
                        Files.deleteIfExists(file);
                    } catch (IOException ignored) {
                    }
                }
            }
        }
        jdbc.update("DELETE FROM matches WHERE lost_item_id = ? OR found_item_id = ?", id, id);
        jdbc.update("DELETE FROM messages WHERE item_id = ?", id);
        jdbc.update("DELETE FROM ratings WHERE item_id = ?", id);
        jdbc.update("DELETE FROM reports WHERE item_id = ?", id);
        jdbc.update("DELETE FROM items WHERE id = ?", id);
        return R.ok(null, "删除成功");
    }

    @GetMapping("/reports")
    public Map<String, Object> reports(@RequestParam(required = false) String status,
                                       HttpServletRequest request) {
        AuthSupport.requireAdmin(request);
        String whereClause = "";
        List<Object> args = new ArrayList<>();
        if (status != null && !status.isBlank()) {
            whereClause = "WHERE r.status = ?";
            args.add(status);
        }

        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT r.*, ru.username AS reported_username, ru.avatar AS reported_avatar, "
                        + "ru.real_name AS reported_realname, rp.username AS reporter_username, "
                        + "i.title AS item_title FROM reports r "
                        + "JOIN users ru ON r.reported_user_id = ru.id "
                        + "JOIN users rp ON r.reporter_id = rp.id "
                        + "LEFT JOIN items i ON r.item_id = i.id "
                        + whereClause + " ORDER BY r.created_at DESC", args.toArray());

        List<Map<String, Object>> list = new ArrayList<>();
        for (Map<String, Object> row : rows) {
            list.add(Formatter.report(row));
        }
        return R.ok(list);
    }

    @PatchMapping("/reports/{id}")
    public Map<String, Object> updateReport(@PathVariable int id, @RequestBody Map<String, Object> body,
                                            HttpServletRequest request) {
        int adminId = AuthSupport.requireAdmin(request);

        String status = body.get("status") == null ? null : String.valueOf(body.get("status"));
        String action = body.get("action") == null ? null : String.valueOf(body.get("action"));
        if (status == null && ("resolve".equals(action) || "reject".equals(action))) {
            status = "handled";
        }
        if (action == null || action.isBlank() || "resolve".equals(action) || "reject".equals(action)) {
            action = "ignore";
        }
        if (!"pending".equals(status) && !"handled".equals(status)) {
            throw new ApiException(400, "状态值无效");
        }
        if (!List.of("ignore", "delete_item", "ban_user").contains(action)) {
            throw new ApiException(400, "举报处置动作无效");
        }

        List<Map<String, Object>> reports = jdbc.queryForList(
                "SELECT r.*, ru.username AS reported_username, rp.username AS reporter_username, "
                        + "i.title AS item_title FROM reports r "
                        + "JOIN users ru ON r.reported_user_id = ru.id "
                        + "JOIN users rp ON r.reporter_id = rp.id "
                        + "LEFT JOIN items i ON r.item_id = i.id WHERE r.id = ?", id);
        if (reports.isEmpty()) {
            throw new ApiException(404, "举报不存在");
        }
        Map<String, Object> row = reports.get(0);
        String resultMessage = "举报已忽略";

        if ("delete_item".equals(action)) {
            Object itemValue = get(row, "item_id");
            if (!(itemValue instanceof Number)) {
                throw new ApiException(400, "该举报没有可删除的关联物品");
            }
            // 删除物品会级联清理其关联举报，因此直接返回之前读取的举报信息
            deleteItem(((Number) itemValue).intValue(), request);
            row.put("status", "handled");
            return R.ok(Formatter.report(row), "关联物品已删除，举报已处理");
        }

        if ("ban_user".equals(action)) {
            int reportedUserId = ((Number) get(row, "reported_user_id")).intValue();
            if (reportedUserId == adminId) {
                throw new ApiException(400, "不能封禁当前管理员账号");
            }
            String targetRole = jdbc.queryForObject(
                    "SELECT role FROM users WHERE id = ?", String.class, reportedUserId);
            if ("admin".equals(targetRole)) {
                throw new ApiException(400, "不能通过举报处置封禁管理员");
            }
            jdbc.update("UPDATE users SET status = 'banned' WHERE id = ?", reportedUserId);
            resultMessage = "被举报人已封禁，举报已处理";
        }

        jdbc.update("UPDATE reports SET status = ? WHERE id = ?", status, id);
        row.put("status", status);
        return R.ok(Formatter.report(row), resultMessage);
    }

    @GetMapping("/users")
    public Map<String, Object> users(@RequestParam(defaultValue = "1") String page,
                                     @RequestParam(defaultValue = "20") String pageSize,
                                     HttpServletRequest request) {
        AuthSupport.requireAdmin(request);

        int pageNum = Math.max(1, parseInt(page, 1));
        int size = Math.min(100, Math.max(1, parseInt(pageSize, 20)));
        int offset = (pageNum - 1) * size;

        Integer total = jdbc.queryForObject("SELECT COUNT(*) FROM users", Integer.class);
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT u.id, u.username, u.real_name, u.phone, u.avatar, u.credit_score, u.role, u.status, u.created_at, "
                        + "(SELECT COUNT(*) FROM items WHERE user_id = u.id) AS post_count "
                        + "FROM users u ORDER BY u.created_at DESC LIMIT ? OFFSET ?", size, offset);

        List<Map<String, Object>> list = new ArrayList<>();
        for (Map<String, Object> row : rows) {
            Map<String, Object> user = Formatter.user(row);
            user.put("postCount", get(row, "post_count"));
            list.add(user);
        }

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("list", list);
        data.put("total", total == null ? 0 : total);
        data.put("page", pageNum);
        data.put("pageSize", size);
        return R.ok(data);
    }

    @PatchMapping("/users/{id}")
    public Map<String, Object> updateUser(@PathVariable int id, @RequestBody Map<String, Object> body,
                                          HttpServletRequest request) {
        int adminId = AuthSupport.requireAdmin(request);
        if (id == adminId && "banned".equals(String.valueOf(body.get("status")))) {
            throw new ApiException(400, "不能封禁当前管理员账号");
        }

        Integer count = jdbc.queryForObject("SELECT COUNT(*) FROM users WHERE id = ?", Integer.class, id);
        if (count == null || count == 0) {
            throw new ApiException(404, "用户不存在");
        }

        List<String> fields = new ArrayList<>();
        List<Object> args = new ArrayList<>();

        if (body.containsKey("status")) {
            String status = String.valueOf(body.get("status"));
            if (!"active".equals(status) && !"banned".equals(status)) {
                throw new ApiException(400, "状态值无效");
            }
            fields.add("status = ?");
            args.add(status);
        }
        if (body.containsKey("role")) {
            fields.add("role = ?");
            args.add(String.valueOf(body.get("role")));
        }
        if (body.containsKey("credit_score")) {
            fields.add("credit_score = ?");
            args.add(Integer.parseInt(String.valueOf(body.get("credit_score"))));
        }
        if (body.containsKey("avatar")) {
            fields.add("avatar = ?");
            args.add(body.get("avatar"));
        }
        if (body.containsKey("phone")) {
            fields.add("phone = ?");
            args.add(body.get("phone"));
        }
        if (body.containsKey("real_name")) {
            fields.add("real_name = ?");
            args.add(body.get("real_name"));
        }

        if (!fields.isEmpty()) {
            args.add(id);
            jdbc.update("UPDATE users SET " + String.join(", ", fields) + " WHERE id = ?", args.toArray());
        }

        Map<String, Object> row = jdbc.queryForMap(
                "SELECT id, username, real_name, phone, avatar, credit_score, role, status, created_at "
                        + "FROM users WHERE id = ?", id);
        return R.ok(Formatter.user(row), fields.isEmpty() ? "无更新字段" : "更新成功");
    }

    // ==================== 统计 ====================

    private Map<String, Object> buildStats() {
        Integer totalItems = jdbc.queryForObject("SELECT COUNT(*) FROM items", Integer.class);
        Integer lostCount = jdbc.queryForObject("SELECT COUNT(*) FROM items WHERE type = 'lost'", Integer.class);
        Integer foundCount = jdbc.queryForObject("SELECT COUNT(*) FROM items WHERE type = 'found'", Integer.class);
        Integer totalMatches = jdbc.queryForObject("SELECT COUNT(*) FROM matches", Integer.class);
        Integer confirmedMatches = jdbc.queryForObject(
                "SELECT COUNT(*) FROM matches WHERE status = 'confirmed'", Integer.class);
        Integer totalUsers = jdbc.queryForObject("SELECT COUNT(*) FROM users", Integer.class);

        int matches = totalMatches == null ? 0 : totalMatches;
        int confirmed = confirmedMatches == null ? 0 : confirmedMatches;
        double matchRate = matches > 0 ? Math.round((confirmed * 10000.0 / matches)) / 100.0 : 0;

        List<Map<String, Object>> topCategories = jdbc.queryForList(
                "SELECT category, COUNT(*) AS count FROM items WHERE type = 'lost' AND category IS NOT NULL "
                        + "GROUP BY category ORDER BY count DESC LIMIT 5");
        List<Map<String, Object>> topLocations = jdbc.queryForList(
                "SELECT location_name, COUNT(*) AS count FROM items WHERE type = 'lost' "
                        + "AND location_name IS NOT NULL AND location_name != '' "
                        + "GROUP BY location_name ORDER BY count DESC LIMIT 5");
        Integer activeUsers = jdbc.queryForObject(
                "SELECT COUNT(*) FROM users u WHERE EXISTS (SELECT 1 FROM items i WHERE i.user_id = u.id) "
                        + "OR EXISTS (SELECT 1 FROM messages m WHERE m.sender_id = u.id OR m.receiver_id = u.id)",
                Integer.class);

        List<Map<String, Object>> hotItems = new ArrayList<>();
        for (Map<String, Object> row : topCategories) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("name", get(row, "category"));
            item.put("count", get(row, "count"));
            hotItems.add(item);
        }
        List<Map<String, Object>> hotAreas = new ArrayList<>();
        for (Map<String, Object> row : topLocations) {
            Map<String, Object> area = new LinkedHashMap<>();
            area.put("name", get(row, "location_name"));
            area.put("area", get(row, "location_name"));
            area.put("count", get(row, "count"));
            hotAreas.add(area);
        }

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("postCount", totalItems == null ? 0 : totalItems);
        data.put("lostCount", lostCount == null ? 0 : lostCount);
        data.put("foundCount", foundCount == null ? 0 : foundCount);
        data.put("matchCount", confirmed);
        data.put("totalMatchCount", matches);
        data.put("matchRate", matchRate);
        data.put("userCount", totalUsers == null ? 0 : totalUsers);
        data.put("activeUsers", activeUsers == null ? 0 : activeUsers);
        data.put("hotItems", hotItems);
        data.put("hotAreas", hotAreas);
        return data;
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

    private int parseInt(String value, int defaultValue) {
        try {
            return Integer.parseInt(value);
        } catch (Exception e) {
            return defaultValue;
        }
    }
}
