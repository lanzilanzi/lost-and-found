package com.lostfound.controller;

import com.lostfound.common.ApiException;
import com.lostfound.common.Db;
import com.lostfound.common.R;
import com.lostfound.security.AuthSupport;
import com.lostfound.service.Formatter;
import com.lostfound.service.MatchingService;
import com.lostfound.service.NotificationService;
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
@RequestMapping("/api/items")
public class ItemController {

    private final JdbcTemplate jdbc;
    private final MatchingService matchingService;
    private final NotificationService notificationService;

    @Value("${app.upload-dir:uploads}")
    private String uploadDir;

    public ItemController(JdbcTemplate jdbc, MatchingService matchingService,
                          NotificationService notificationService) {
        this.jdbc = jdbc;
        this.matchingService = matchingService;
        this.notificationService = notificationService;
    }

    // ==================== 发布 ====================

    @PostMapping
    public Map<String, Object> create(@RequestBody Map<String, Object> body, HttpServletRequest request) {
        int userId = AuthSupport.requireUserId(request);

        String type = text(body.get("type"));
        String title = text(body.get("title"));
        if (isBlank(type) || isBlank(title)) {
            throw new ApiException(400, "类型和标题为必填");
        }
        if (!"lost".equals(type) && !"found".equals(type)) {
            throw new ApiException(400, "类型必须为 lost 或 found");
        }

        String imagePath = null;
        Object images = body.get("images");
        if (images instanceof List<?> list && !list.isEmpty()) {
            // 多图以逗号拼接保存
            List<String> paths = new ArrayList<>();
            for (Object img : list) {
                if (img != null && !String.valueOf(img).isBlank()) {
                    paths.add(String.valueOf(img).trim());
                }
            }
            if (!paths.isEmpty()) {
                imagePath = String.join(",", paths);
            }
        } else if (images instanceof String string && !string.isBlank()) {
            imagePath = string;
        }

        long id = Db.insert(jdbc,
                "INSERT INTO items (user_id, type, title, category, description, location_name, lat, lng, image_path) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)",
                userId, type, title,
                text(body.get("category")), text(body.get("description")),
                text(body.get("location") != null ? body.get("location") : body.get("location_name")),
                toDouble(body.get("lat")), toDouble(body.get("lng")),
                imagePath);

        Map<String, Object> item = loadItemWithUser(id);
        return R.ok(Formatter.item(item), "发布成功");
    }

    // ==================== 我的发布 ====================

    @GetMapping({"/my/posts", "/my"})
    public Map<String, Object> myPosts(@RequestParam(required = false) String status,
                                       HttpServletRequest request) {
        int userId = AuthSupport.requireUserId(request);
        String sql = "SELECT i.*, u.username, u.avatar, u.phone FROM items i "
                + "LEFT JOIN users u ON i.user_id = u.id WHERE i.user_id = ? ";
        List<Object> args = new ArrayList<>();
        args.add(userId);
        if (!isBlank(status)) {
            sql += "AND i.status = ? ";
            args.add("open".equals(status) ? "active" : status);
        }
        sql += "ORDER BY i.created_at DESC";
        List<Map<String, Object>> rows = jdbc.queryForList(sql, args.toArray());
        List<Map<String, Object>> list = new ArrayList<>();
        for (Map<String, Object> row : rows) {
            list.add(Formatter.item(row));
        }
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("list", list);
        data.put("total", list.size());
        return R.ok(data);
    }

    // ==================== 列表查询 ====================

    @GetMapping
    public Map<String, Object> list(@RequestParam(required = false) String keyword,
                                    @RequestParam(required = false) String category,
                                    @RequestParam(required = false) String type,
                                    @RequestParam(required = false) String status,
                                    @RequestParam(required = false) String location,
                                    @RequestParam(required = false) String sort,
                                    @RequestParam(defaultValue = "1") String page,
                                    @RequestParam(defaultValue = "10") String pageSize) {
        int pageNum = Math.max(1, parseInt(page, 1));
        int size = Math.min(50, Math.max(1, parseInt(pageSize, 10)));
        int offset = (pageNum - 1) * size;

        List<String> where = new ArrayList<>();
        List<Object> args = new ArrayList<>();

        if (!isBlank(keyword)) {
            where.add("(i.title LIKE ? OR i.description LIKE ? OR i.location_name LIKE ?)");
            args.add("%" + keyword + "%");
            args.add("%" + keyword + "%");
            args.add("%" + keyword + "%");
        }
        if (!isBlank(category)) {
            where.add("i.category = ?");
            args.add(category);
        }
        if (!isBlank(type)) {
            where.add("i.type = ?");
            args.add(type);
        }
        if (!isBlank(status)) {
            where.add("i.status = ?");
            args.add("open".equals(status) ? "active" : status);
        }
        if (!isBlank(location)) {
            where.add("i.location_name LIKE ?");
            args.add("%" + location + "%");
        }

        String whereClause = where.isEmpty() ? "" : "WHERE " + String.join(" AND ", where);

        Integer total = jdbc.queryForObject(
                "SELECT COUNT(*) FROM items i " + whereClause, Integer.class, args.toArray());

        String orderBy = "hot".equals(sort)
                ? "match_count DESC, i.created_at DESC"
                : "i.created_at DESC";

        List<Object> listArgs = new ArrayList<>(args);
        listArgs.add(size);
        listArgs.add(offset);

        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT i.*, u.username, u.avatar, u.phone, "
                        + "(SELECT COUNT(*) FROM matches m WHERE m.lost_item_id = i.id OR m.found_item_id = i.id) AS match_count "
                        + "FROM items i LEFT JOIN users u ON i.user_id = u.id "
                        + whereClause + " ORDER BY " + orderBy + " LIMIT ? OFFSET ?",
                listArgs.toArray());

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

    // ==================== 智能匹配 ====================

    @GetMapping("/{id}/match")
    public Map<String, Object> match(@PathVariable int id, HttpServletRequest request) {
        // 允许匿名查看匹配结果，确认匹配时才要求登录
        Map<String, Object> item = findItem(id);
        if (item == null) {
            throw new ApiException(404, "物品不存在");
        }
        boolean itemIsLost = "lost".equals(text(get(item, "type")));

        List<Map<String, Object>> matches = new ArrayList<>();
        for (MatchingService.Candidate candidate : matchingService.findMatches(id)) {
            int candidateId = ((Number) candidate.candidate().get("id")).intValue();
            int lostId = itemIsLost ? id : candidateId;
            int foundId = itemIsLost ? candidateId : id;

            // 落地匹配记录，便于后续确认/拒绝以及热门排序
            List<Map<String, Object>> existing = jdbc.queryForList(
                    "SELECT id, status FROM matches WHERE lost_item_id = ? AND found_item_id = ?", lostId, foundId);
            long matchId;
            String matchStatus = "pending";
            if (!existing.isEmpty()) {
                matchId = ((Number) get(existing.get(0), "id")).longValue();
                matchStatus = text(get(existing.get(0), "status"));
                jdbc.update("UPDATE matches SET score = ? WHERE id = ?", candidate.score(), matchId);
            } else {
                matchId = Db.insert(jdbc,
                        "INSERT INTO matches (lost_item_id, found_item_id, score, status) VALUES (?, ?, ?, 'pending')",
                        lostId, foundId, candidate.score());

                // 高相似度的新匹配给对方推送通知，关联到当前物品便于跳转
                if (candidate.score() >= 60) {
                    int candidateOwner = ((Number) candidate.candidate().get("user_id")).intValue();
                    notificationService.create(candidateOwner, "match", "新的匹配提醒",
                            "您发布的\"" + text(candidate.candidate().get("title"))
                                    + "\"可能与\"" + text(get(item, "title")) + "\"相关，匹配度"
                                    + Math.round(candidate.score()) + "%，点击查看详情",
                            id);
                }
            }

            Map<String, Object> formatted = Formatter.item(loadItemWithUser(candidateId));
            formatted.put("matchId", matchId);
            formatted.put("matchStatus", matchStatus);
            formatted.put("score", candidate.score());
            formatted.put("details", candidate.details());
            matches.add(formatted);
        }

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("matches", matches);
        return R.ok(data, "匹配完成");
    }

    // ==================== 评价 ====================

    @GetMapping("/{id}/reviews")
    public Map<String, Object> reviews(@PathVariable int id) {
        if (findItem(id) == null) {
            throw new ApiException(404, "物品不存在");
        }
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT r.*, u.username AS rater_name, u.avatar AS rater_avatar, i.title AS item_title "
                        + "FROM ratings r JOIN users u ON r.rater_id = u.id "
                        + "LEFT JOIN items i ON r.item_id = i.id WHERE r.item_id = ? "
                        + "ORDER BY r.created_at DESC", id);
        List<Map<String, Object>> list = new ArrayList<>();
        for (Map<String, Object> row : rows) {
            list.add(Formatter.rating(row));
        }
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("list", list);
        return R.ok(data);
    }

    @PostMapping("/{id}/reviews")
    public Map<String, Object> addReview(@PathVariable int id, @RequestBody Map<String, Object> body,
                                         HttpServletRequest request) {
        int userId = AuthSupport.requireUserId(request);
        Map<String, Object> item = findItem(id);
        if (item == null) {
            throw new ApiException(404, "物品不存在");
        }

        Object ratingValue = body.get("rating") != null ? body.get("rating") : body.get("score");
        Integer score = toInt(ratingValue);
        if (score == null || score < 1 || score > 5) {
            throw new ApiException(400, "评分需为1-5之间的整数");
        }

        int ratedUserId = ((Number) get(item, "user_id")).intValue();
        if (ratedUserId == userId) {
            throw new ApiException(400, "不能评价自己的物品");
        }
        Integer existing = jdbc.queryForObject(
                "SELECT COUNT(*) FROM ratings WHERE rater_id = ? AND item_id = ?", Integer.class, userId, id);
        if (existing != null && existing > 0) {
            throw new ApiException(409, "已评价过该物品");
        }

        String content = text(body.get("content") != null ? body.get("content") : body.get("comment"));
        long ratingId = Db.insert(jdbc,
                "INSERT INTO ratings (rater_id, rated_user_id, item_id, score, comment) VALUES (?, ?, ?, ?, ?)",
                userId, ratedUserId, id, score, content);

        // 评价后按平均分刷新被评价人的信用分（5 分对应 100）
        refreshCreditScore(ratedUserId);

        Map<String, Object> row = jdbc.queryForMap(
                "SELECT r.*, u.username AS rater_name, u.avatar AS rater_avatar, i.title AS item_title "
                        + "FROM ratings r JOIN users u ON r.rater_id = u.id "
                        + "LEFT JOIN items i ON r.item_id = i.id WHERE r.id = ?", ratingId);
        return R.ok(Formatter.rating(row), "评价成功");
    }

    // ==================== 详情 ====================

    @GetMapping("/{id}")
    public Map<String, Object> detail(@PathVariable int id) {
        Map<String, Object> row = loadItemWithUser(id);
        if (row == null) {
            throw new ApiException(404, "物品不存在");
        }
        Map<String, Object> item = Formatter.item(row);
        Map<String, Object> user = new LinkedHashMap<>();
        user.put("id", toInt(get(row, "user_id")));
        user.put("username", text(get(row, "username")));
        user.put("avatar", text(get(row, "avatar")));
        user.put("creditScore", toInt(get(row, "credit_score")));
        item.put("user", user);
        return R.ok(item);
    }

    // ==================== 更新 ====================

    @PatchMapping("/{id}/status")
    public Map<String, Object> updateStatus(@PathVariable int id, @RequestBody Map<String, Object> body,
                                            HttpServletRequest request) {
        int userId = AuthSupport.requireUserId(request);
        String role = AuthSupport.role(request);
        String status = text(body.get("status"));
        if ("open".equals(status)) {
            status = "active";
        }
        if (!List.of("active", "matched", "closed").contains(status)) {
            throw new ApiException(400, "状态值无效");
        }

        Map<String, Object> item = findItem(id);
        if (item == null) {
            throw new ApiException(404, "物品不存在");
        }
        int ownerId = ((Number) get(item, "user_id")).intValue();
        if (ownerId != userId && !"admin".equals(role)) {
            throw new ApiException(403, "无权操作");
        }

        jdbc.update("UPDATE items SET status = ?, updated_at = CURRENT_TIMESTAMP WHERE id = ?", status, id);
        return R.ok(Formatter.item(loadItemWithUser(id)), "状态更新成功");
    }

    @PatchMapping("/{id}")
    public Map<String, Object> patch(@PathVariable int id, @RequestBody Map<String, Object> body,
                                     HttpServletRequest request) {
        int userId = AuthSupport.requireUserId(request);
        String role = AuthSupport.role(request);
        Map<String, Object> item = findItem(id);
        if (item == null) {
            throw new ApiException(404, "物品不存在");
        }
        int ownerId = ((Number) get(item, "user_id")).intValue();
        if (ownerId != userId && !"admin".equals(role)) {
            throw new ApiException(403, "无权操作");
        }

        List<String> fields = new ArrayList<>();
        List<Object> args = new ArrayList<>();

        if (body.containsKey("status")) {
            String status = text(body.get("status"));
            if ("open".equals(status)) {
                status = "active";
            }
            if (!List.of("active", "matched", "closed").contains(status)) {
                throw new ApiException(400, "状态值无效");
            }
            fields.add("status = ?");
            args.add(status);
        }
        if (body.containsKey("title")) {
            fields.add("title = ?");
            args.add(text(body.get("title")));
        }
        if (body.containsKey("category")) {
            fields.add("category = ?");
            args.add(text(body.get("category")));
        }
        if (body.containsKey("description")) {
            fields.add("description = ?");
            args.add(text(body.get("description")));
        }
        if (body.containsKey("location")) {
            fields.add("location_name = ?");
            args.add(text(body.get("location")));
        }
        if (body.containsKey("lat")) {
            fields.add("lat = ?");
            args.add(toDouble(body.get("lat")));
        }
        if (body.containsKey("lng")) {
            fields.add("lng = ?");
            args.add(toDouble(body.get("lng")));
        }

        if (fields.isEmpty()) {
            throw new ApiException(400, "无更新字段");
        }

        fields.add("updated_at = CURRENT_TIMESTAMP");
        args.add(id);
        jdbc.update("UPDATE items SET " + String.join(", ", fields) + " WHERE id = ?", args.toArray());

        return R.ok(Formatter.item(loadItemWithUser(id)), "更新成功");
    }

    @PutMapping("/{id}")
    public Map<String, Object> put(@PathVariable int id, @RequestBody Map<String, Object> body,
                                   HttpServletRequest request) {
        int userId = AuthSupport.requireUserId(request);
        Map<String, Object> item = findItem(id);
        if (item == null) {
            throw new ApiException(404, "物品不存在");
        }
        if (((Number) get(item, "user_id")).intValue() != userId) {
            throw new ApiException(403, "只能更新自己的物品");
        }

        List<String> fields = new ArrayList<>();
        List<Object> args = new ArrayList<>();

        if (body.containsKey("title")) {
            fields.add("title = ?");
            args.add(text(body.get("title")));
        }
        if (body.containsKey("category")) {
            fields.add("category = ?");
            args.add(text(body.get("category")));
        }
        if (body.containsKey("description")) {
            fields.add("description = ?");
            args.add(text(body.get("description")));
        }
        if (body.containsKey("location") || body.containsKey("location_name")) {
            fields.add("location_name = ?");
            args.add(text(body.get("location") != null ? body.get("location") : body.get("location_name")));
        }
        if (body.containsKey("lat")) {
            fields.add("lat = ?");
            args.add(toDouble(body.get("lat")));
        }
        if (body.containsKey("lng")) {
            fields.add("lng = ?");
            args.add(toDouble(body.get("lng")));
        }
        if (body.containsKey("images")) {
            String imagePath = null;
            Object images = body.get("images");
            if (images instanceof List<?> list) {
                List<String> paths = new ArrayList<>();
                for (Object img : list) {
                    if (img != null && !String.valueOf(img).isBlank()) {
                        paths.add(String.valueOf(img).trim());
                    }
                }
                imagePath = paths.isEmpty() ? null : String.join(",", paths);
            } else if (images instanceof String string && !string.isBlank()) {
                imagePath = string;
            }
            fields.add("image_path = ?");
            args.add(imagePath);
        }
        if (body.containsKey("status")) {
            String status = text(body.get("status"));
            fields.add("status = ?");
            args.add("open".equals(status) ? "active" : status);
        }

        if (fields.isEmpty()) {
            return R.ok(Formatter.item(loadItemWithUser(id)), "无更新字段");
        }

        fields.add("updated_at = CURRENT_TIMESTAMP");
        args.add(id);
        jdbc.update("UPDATE items SET " + String.join(", ", fields) + " WHERE id = ?", args.toArray());

        return R.ok(Formatter.item(loadItemWithUser(id)), "更新成功");
    }

    @DeleteMapping("/{id}")
    public Map<String, Object> delete(@PathVariable int id, HttpServletRequest request) {
        int userId = AuthSupport.requireUserId(request);
        String role = AuthSupport.role(request);
        Map<String, Object> item = findItem(id);
        if (item == null) {
            throw new ApiException(404, "物品不存在");
        }
        int ownerId = ((Number) get(item, "user_id")).intValue();
        if (ownerId != userId && !"admin".equals(role)) {
            throw new ApiException(403, "无权删除");
        }

        String imagePath = text(get(item, "image_path"));
        if (imagePath != null) {
            for (String path : imagePath.split(",")) {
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

    // ==================== 工具方法 ====================

    // 根据收到的评价平均分刷新用户信用分
    private void refreshCreditScore(int userId) {
        jdbc.update("UPDATE users SET credit_score = COALESCE("
                + "(SELECT CAST(ROUND(AVG(score) * 20) AS INTEGER) FROM ratings WHERE rated_user_id = ?), 100) "
                + "WHERE id = ?", userId, userId);
    }

    private Map<String, Object> findItem(int id) {
        List<Map<String, Object>> rows = jdbc.queryForList("SELECT * FROM items WHERE id = ?", id);
        return rows.isEmpty() ? null : rows.get(0);
    }

    private Map<String, Object> loadItemWithUser(long id) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT i.*, u.username, u.avatar, u.phone, u.credit_score FROM items i "
                        + "LEFT JOIN users u ON i.user_id = u.id WHERE i.id = ?", id);
        return rows.isEmpty() ? null : rows.get(0);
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

    private int parseInt(String value, int defaultValue) {
        try {
            return Integer.parseInt(value);
        } catch (Exception e) {
            return defaultValue;
        }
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

    private Double toDouble(Object value) {
        if (value == null || String.valueOf(value).isBlank()) {
            return null;
        }
        try {
            return Double.valueOf(String.valueOf(value).trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
