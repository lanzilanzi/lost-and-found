package com.lostfound.controller;

import com.lostfound.common.ApiException;
import com.lostfound.common.R;
import com.lostfound.security.AuthSupport;
import com.lostfound.service.Formatter;
import com.lostfound.service.MessageService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/messages")
public class MessageController {

    private final JdbcTemplate jdbc;
    private final MessageService messageService;

    public MessageController(JdbcTemplate jdbc, MessageService messageService) {
        this.jdbc = jdbc;
        this.messageService = messageService;
    }

    @GetMapping("/history")
    public Map<String, Object> history(@RequestParam(required = false) String peerId,
                                       HttpServletRequest request) {
        int userId = AuthSupport.requireUserId(request);
        if (isBlank(peerId)) {
            throw new ApiException(400, "peerId 为必填");
        }
        int peer;
        try {
            peer = Integer.parseInt(peerId);
        } catch (NumberFormatException e) {
            throw new ApiException(400, "peerId 格式错误");
        }

        // 打开会话即视为已读对方发来的消息
        jdbc.update("UPDATE messages SET is_read = 1 WHERE sender_id = ? AND receiver_id = ? AND is_read = 0",
                peer, userId);

        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT * FROM messages WHERE (sender_id = ? AND receiver_id = ?) "
                        + "OR (sender_id = ? AND receiver_id = ?) ORDER BY created_at ASC",
                userId, peer, peer, userId);

        List<Map<String, Object>> list = new ArrayList<>();
        for (Map<String, Object> row : rows) {
            list.add(Formatter.message(row));
        }
        return R.ok(list);
    }

    @GetMapping("/conversations")
    public Map<String, Object> conversations(HttpServletRequest request) {
        int userId = AuthSupport.requireUserId(request);

        // 取出与当前用户相关的消息，在内存中按“对方用户”聚合，避免同一用户出现多个会话
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT m.*, u.username AS other_username, u.avatar AS other_avatar, i.title AS item_title "
                        + "FROM messages m "
                        + "JOIN users u ON u.id = CASE WHEN m.sender_id = ? THEN m.receiver_id ELSE m.sender_id END "
                        + "LEFT JOIN items i ON m.item_id = i.id "
                        + "WHERE m.sender_id = ? OR m.receiver_id = ? ORDER BY m.created_at DESC, m.id DESC",
                userId, userId, userId);

        Map<Integer, Map<String, Object>> grouped = new LinkedHashMap<>();
        for (Map<String, Object> row : rows) {
            int sender = ((Number) get(row, "sender_id")).intValue();
            int receiver = ((Number) get(row, "receiver_id")).intValue();
            int other = sender == userId ? receiver : sender;

            Map<String, Object> conv = grouped.get(other);
            if (conv == null) {
                conv = new LinkedHashMap<>();
                conv.put("userId", other);
                conv.put("peerId", other);
                conv.put("username", text(get(row, "other_username")));
                conv.put("avatar", text(get(row, "other_avatar")));
                conv.put("unreadCount", 0);
                // 第一条即最新一条消息
                conv.put("lastMessage", text(get(row, "content")));
                conv.put("lastTime", text(get(row, "created_at")));
                conv.put("itemId", toInt(get(row, "item_id")));
                conv.put("itemTitle", text(get(row, "item_title")));
                grouped.put(other, conv);
            }
            if (receiver == userId && ((Number) get(row, "is_read")).intValue() == 0) {
                conv.put("unreadCount", ((Integer) conv.get("unreadCount")) + 1);
            }
        }
        return R.ok(new ArrayList<>(grouped.values()));
    }

    @GetMapping("/{itemId}")
    public Map<String, Object> byItem(@PathVariable int itemId, HttpServletRequest request) {
        int userId = AuthSupport.requireUserId(request);
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT m.*, u.username AS sender_name, u.avatar AS sender_avatar FROM messages m "
                        + "JOIN users u ON m.sender_id = u.id "
                        + "WHERE m.item_id = ? AND (m.sender_id = ? OR m.receiver_id = ?) "
                        + "ORDER BY m.created_at ASC", itemId, userId, userId);

        List<Map<String, Object>> list = new ArrayList<>();
        for (Map<String, Object> row : rows) {
            list.add(Formatter.message(row));
        }
        return R.ok(list);
    }

    @PostMapping
    public Map<String, Object> send(@RequestBody Map<String, Object> body, HttpServletRequest request) {
        int userId = AuthSupport.requireUserId(request);
        Object receiverValue = body.get("to") != null ? body.get("to") : body.get("receiver_id");
        String content = body.get("content") == null ? null : String.valueOf(body.get("content"));
        Integer receiverId = toInt(receiverValue);

        if (receiverId == null || content == null || content.isBlank()) {
            throw new ApiException(400, "接收者和内容为必填");
        }
        if (receiverId == userId) {
            throw new ApiException(400, "不能给自己发消息");
        }

        Integer itemId = toInt(body.get("itemId") != null ? body.get("itemId") : body.get("item_id"));
        Map<String, Object> message = messageService.send(userId, receiverId, itemId, content);
        return R.ok(message, "发送成功");
    }

    @PatchMapping("/{id}/read")
    public Map<String, Object> markRead(@PathVariable int id, HttpServletRequest request) {
        int userId = AuthSupport.requireUserId(request);
        List<Map<String, Object>> rows = jdbc.queryForList("SELECT * FROM messages WHERE id = ?", id);
        if (rows.isEmpty()) {
            throw new ApiException(404, "消息不存在");
        }
        int receiverId = ((Number) get(rows.get(0), "receiver_id")).intValue();
        if (receiverId != userId) {
            throw new ApiException(403, "只能标记自己的消息");
        }
        jdbc.update("UPDATE messages SET is_read = 1 WHERE id = ?", id);
        return R.ok(null, "已标记为已读");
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
        return value == null ? null : String.valueOf(value);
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

    private boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
