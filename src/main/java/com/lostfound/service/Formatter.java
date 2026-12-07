package com.lostfound.service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 将数据库 snake_case 行转换为前端期望的 camelCase 结构。
 */
public final class Formatter {

    private Formatter() {
    }

    private static Object val(Map<String, Object> row, String key) {
        if (row == null) {
            return null;
        }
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

    private static String str(Map<String, Object> row, String key) {
        Object value = val(row, key);
        return value == null ? null : String.valueOf(value);
    }

    private static Integer num(Map<String, Object> row, String key) {
        Object value = val(row, key);
        return value instanceof Number number ? number.intValue() : null;
    }

    private static Double dbl(Map<String, Object> row, String key) {
        Object value = val(row, key);
        return value instanceof Number number ? number.doubleValue() : null;
    }

    private static boolean bool(Map<String, Object> row, String key) {
        Object value = val(row, key);
        if (value instanceof Number number) {
            return number.intValue() != 0;
        }
        return Boolean.TRUE.equals(value);
    }

    public static Map<String, Object> item(Map<String, Object> row) {
        if (row == null) {
            return null;
        }
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("id", num(row, "id"));
        data.put("type", str(row, "type"));
        data.put("title", str(row, "title"));
        data.put("category", str(row, "category"));
        data.put("description", str(row, "description"));
        data.put("location", str(row, "location_name"));
        data.put("lat", dbl(row, "lat"));
        data.put("lng", dbl(row, "lng"));
        String imagePath = str(row, "image_path");
        List<String> images = new ArrayList<>();
        if (imagePath != null && !imagePath.isBlank()) {
            // 多图以逗号分隔存储
            for (String path : imagePath.split(",")) {
                if (!path.isBlank()) {
                    images.add(path.trim());
                }
            }
        }
        data.put("images", images);
        data.put("image", images.isEmpty() ? null : images.get(0));
        String status = str(row, "status");
        data.put("status", "active".equals(status) ? "open" : status);
        data.put("userId", num(row, "user_id"));
        if (val(row, "username") != null) {
            data.put("username", str(row, "username"));
            data.put("avatar", str(row, "avatar"));
            data.put("phone", str(row, "phone"));
        }
        data.put("createdAt", str(row, "created_at"));
        data.put("updatedAt", str(row, "updated_at"));
        return data;
    }

    public static Map<String, Object> user(Map<String, Object> row) {
        if (row == null) {
            return null;
        }
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("id", num(row, "id"));
        data.put("username", str(row, "username"));
        data.put("realName", str(row, "real_name"));
        data.put("phone", str(row, "phone"));
        data.put("avatar", str(row, "avatar"));
        data.put("creditScore", num(row, "credit_score"));
        data.put("role", str(row, "role"));
        data.put("status", str(row, "status"));
        data.put("createdAt", str(row, "created_at"));
        return data;
    }

    public static Map<String, Object> notification(Map<String, Object> row) {
        if (row == null) {
            return null;
        }
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("id", num(row, "id"));
        data.put("type", str(row, "type"));
        data.put("title", str(row, "title"));
        data.put("content", str(row, "content"));
        data.put("isRead", bool(row, "is_read"));
        data.put("itemId", num(row, "related_id"));
        data.put("createdAt", str(row, "created_at"));
        return data;
    }

    public static Map<String, Object> message(Map<String, Object> row) {
        if (row == null) {
            return null;
        }
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("id", num(row, "id"));
        data.put("senderId", num(row, "sender_id"));
        data.put("receiverId", num(row, "receiver_id"));
        data.put("itemId", num(row, "item_id"));
        data.put("content", str(row, "content"));
        data.put("isRead", bool(row, "is_read"));
        data.put("createdAt", str(row, "created_at"));
        return data;
    }

    public static Map<String, Object> conversation(Map<String, Object> row) {
        if (row == null) {
            return null;
        }
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("userId", num(row, "other_user_id"));
        data.put("peerId", num(row, "other_user_id"));
        data.put("username", str(row, "other_username"));
        data.put("avatar", str(row, "other_avatar"));
        data.put("itemId", num(row, "item_id"));
        data.put("itemTitle", str(row, "item_title"));
        data.put("lastMessage", str(row, "last_message"));
        data.put("lastTime", str(row, "last_message_time"));
        data.put("unreadCount", num(row, "unread_count"));
        return data;
    }

    public static Map<String, Object> rating(Map<String, Object> row) {
        if (row == null) {
            return null;
        }
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("id", num(row, "id"));
        data.put("raterId", num(row, "rater_id"));
        data.put("ratedUserId", num(row, "rated_user_id"));
        data.put("itemId", num(row, "item_id"));
        data.put("rating", num(row, "score"));
        data.put("content", str(row, "comment"));
        data.put("raterName", str(row, "rater_name"));
        data.put("raterAvatar", str(row, "rater_avatar"));
        data.put("itemTitle", str(row, "item_title"));
        data.put("createdAt", str(row, "created_at"));
        return data;
    }

    public static Map<String, Object> report(Map<String, Object> row) {
        if (row == null) {
            return null;
        }
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("id", num(row, "id"));
        data.put("reporterId", num(row, "reporter_id"));
        data.put("reportedUserId", num(row, "reported_user_id"));
        data.put("itemId", num(row, "item_id"));
        data.put("reason", str(row, "reason"));
        data.put("status", str(row, "status"));
        data.put("reportedUsername", str(row, "reported_username"));
        data.put("reporterUsername", str(row, "reporter_username"));
        data.put("itemTitle", str(row, "item_title"));
        data.put("createdAt", str(row, "created_at"));
        return data;
    }
}
