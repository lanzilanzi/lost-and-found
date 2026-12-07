package com.lostfound.service;

import com.lostfound.common.Db;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.Map;

@Service
public class NotificationService {

    private final JdbcTemplate jdbc;

    public NotificationService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Map<String, Object> create(int userId, String type, String title, String content, Integer relatedId) {
        long id = Db.insert(jdbc,
                "INSERT INTO notifications (user_id, type, title, content, related_id) VALUES (?, ?, ?, ?, ?)",
                userId, type, title, content, relatedId);
        Map<String, Object> row = jdbc.queryForMap("SELECT * FROM notifications WHERE id = ?", id);
        return Formatter.notification(row);
    }
}
