package com.lostfound.service;

import com.lostfound.common.Db;
import com.lostfound.realtime.RealtimeHub;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.Map;

@Service
public class MessageService {

    private final JdbcTemplate jdbc;
    private final NotificationService notificationService;
    private final RealtimeHub realtimeHub;

    public MessageService(JdbcTemplate jdbc, NotificationService notificationService, RealtimeHub realtimeHub) {
        this.jdbc = jdbc;
        this.notificationService = notificationService;
        this.realtimeHub = realtimeHub;
    }

    public Map<String, Object> send(int senderId, int receiverId, Integer itemId, String content) {
        long id = Db.insert(jdbc,
                "INSERT INTO messages (sender_id, receiver_id, item_id, content) VALUES (?, ?, ?, ?)",
                senderId, receiverId, itemId, content);
        Map<String, Object> row = jdbc.queryForMap("SELECT * FROM messages WHERE id = ?", id);
        Map<String, Object> data = Formatter.message(row);

        String preview = content.length() > 30 ? content.substring(0, 30) + "..." : content;
        notificationService.create(receiverId, "message", "新消息", "您有一条新消息：" + preview, itemId);

        // 通过 WebSocket 实时推送给接收者
        realtimeHub.send(receiverId, data);
        return data;
    }
}
