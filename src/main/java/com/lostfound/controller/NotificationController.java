package com.lostfound.controller;

import com.lostfound.common.ApiException;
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
@RequestMapping("/api/notifications")
public class NotificationController {

    private final JdbcTemplate jdbc;

    public NotificationController(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @GetMapping
    public Map<String, Object> list(@RequestParam(required = false) String unread,
                                    HttpServletRequest request) {
        int userId = AuthSupport.requireUserId(request);
        boolean onlyUnread = "1".equals(unread) || "true".equals(unread);
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT * FROM notifications WHERE user_id = ? "
                        + (onlyUnread ? "AND is_read = 0 " : "")
                        + "ORDER BY created_at DESC", userId);

        List<Map<String, Object>> list = new ArrayList<>();
        for (Map<String, Object> row : rows) {
            list.add(Formatter.notification(row));
        }
        Integer unreadCount = jdbc.queryForObject(
                "SELECT COUNT(*) FROM notifications WHERE user_id = ? AND is_read = 0", Integer.class, userId);

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("list", list);
        data.put("unreadCount", unreadCount == null ? 0 : unreadCount);
        return R.ok(data);
    }

    @GetMapping("/unread-count")
    public Map<String, Object> unreadCount(HttpServletRequest request) {
        int userId = AuthSupport.requireUserId(request);
        Integer unread = jdbc.queryForObject(
                "SELECT COUNT(*) FROM notifications WHERE user_id = ? AND is_read = 0", Integer.class, userId);
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("count", unread == null ? 0 : unread);
        return R.ok(data);
    }

    @PatchMapping("/read-all")
    public Map<String, Object> readAll(HttpServletRequest request) {
        int userId = AuthSupport.requireUserId(request);
        jdbc.update("UPDATE notifications SET is_read = 1 WHERE user_id = ? AND is_read = 0", userId);
        return R.ok(null, "全部已读成功");
    }

    @PatchMapping("/{id}/read")
    public Map<String, Object> read(@PathVariable int id, HttpServletRequest request) {
        int userId = AuthSupport.requireUserId(request);
        Integer count = jdbc.queryForObject(
                "SELECT COUNT(*) FROM notifications WHERE id = ? AND user_id = ?", Integer.class, id, userId);
        if (count == null || count == 0) {
            throw new ApiException(404, "通知不存在");
        }
        jdbc.update("UPDATE notifications SET is_read = 1 WHERE id = ?", id);
        return R.ok(null, "已标记为已读");
    }
}
