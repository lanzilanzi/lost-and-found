package com.lostfound.controller;

import com.lostfound.common.ApiException;
import com.lostfound.common.Db;
import com.lostfound.common.R;
import com.lostfound.security.AuthSupport;
import com.lostfound.service.Formatter;
import com.lostfound.service.MatchingService;
import com.lostfound.service.NotificationService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/matches")
public class MatchController {

    private final JdbcTemplate jdbc;
    private final MatchingService matchingService;
    private final NotificationService notificationService;

    public MatchController(JdbcTemplate jdbc, MatchingService matchingService,
                           NotificationService notificationService) {
        this.jdbc = jdbc;
        this.matchingService = matchingService;
        this.notificationService = notificationService;
    }

    @PostMapping("/check")
    public Map<String, Object> check(@RequestBody Map<String, Object> body, HttpServletRequest request) {
        int userId = AuthSupport.requireUserId(request);
        Integer itemId = toInt(body.get("itemId"));
        if (itemId == null) {
            throw new ApiException(400, "itemId为必填");
        }

        List<Map<String, Object>> items = jdbc.queryForList("SELECT * FROM items WHERE id = ?", itemId);
        if (items.isEmpty()) {
            throw new ApiException(404, "物品不存在");
        }
        Map<String, Object> item = items.get(0);
        int ownerId = ((Number) get(item, "user_id")).intValue();
        if (ownerId != userId) {
            throw new ApiException(403, "只能匹配自己的物品");
        }

        boolean itemIsLost = "lost".equals(text(get(item, "type")));
        List<Map<String, Object>> results = new ArrayList<>();

        for (MatchingService.Candidate candidate : matchingService.findMatches(itemId)) {
            int candidateId = ((Number) candidate.candidate().get("id")).intValue();
            int lostId = itemIsLost ? itemId : candidateId;
            int foundId = itemIsLost ? candidateId : itemId;

            List<Map<String, Object>> existing = jdbc.queryForList(
                    "SELECT id FROM matches WHERE lost_item_id = ? AND found_item_id = ?", lostId, foundId);

            Map<String, Object> candidateItem = candidate.candidate();
            long matchId;
            if (!existing.isEmpty()) {
                matchId = ((Number) get(existing.get(0), "id")).longValue();
                jdbc.update("UPDATE matches SET score = ? WHERE lost_item_id = ? AND found_item_id = ?",
                        candidate.score(), lostId, foundId);
            } else {
                matchId = Db.insert(jdbc,
                        "INSERT INTO matches (lost_item_id, found_item_id, score, status) VALUES (?, ?, ?, 'pending')",
                        lostId, foundId, candidate.score());

                // 仅新匹配且相似度较高时通知对方，关联到当前物品便于跳转查看
                int candidateOwner = ((Number) candidateItem.get("user_id")).intValue();
                if (candidate.score() >= 60) {
                    notificationService.create(candidateOwner, "match", "新的匹配提醒",
                            "您发布的\"" + text(candidateItem.get("title")) + "\"可能与\""
                                    + text(get(item, "title")) + "\"相关，匹配度"
                                    + Math.round(candidate.score()) + "%，点击查看详情",
                            itemId);
                }
            }

            Map<String, Object> row = new LinkedHashMap<>();
            row.put("matchId", matchId);
            row.put("score", candidate.score());
            row.put("candidateItem", Formatter.item(candidateItem));
            row.put("details", candidate.details());
            results.add(row);
        }

        return R.ok(results, "匹配完成");
    }

    @GetMapping
    public Map<String, Object> list(HttpServletRequest request) {
        int userId = AuthSupport.requireUserId(request);
        List<Map<String, Object>> matches = jdbc.queryForList(
                "SELECT m.*, li.title AS lost_title, li.user_id AS lost_user_id, "
                        + "fi.title AS found_title, fi.user_id AS found_user_id "
                        + "FROM matches m JOIN items li ON m.lost_item_id = li.id "
                        + "JOIN items fi ON m.found_item_id = fi.id "
                        + "WHERE li.user_id = ? OR fi.user_id = ? ORDER BY m.created_at DESC",
                userId, userId);
        return R.ok(matches);
    }

    @PatchMapping("/{id}")
    public Map<String, Object> update(@PathVariable int id, @RequestBody Map<String, Object> body,
                                      HttpServletRequest request) {
        int userId = AuthSupport.requireUserId(request);
        String status = text(body.get("status"));
        if (!"confirmed".equals(status) && !"rejected".equals(status)) {
            throw new ApiException(400, "状态必须为 confirmed 或 rejected");
        }

        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT m.*, li.user_id AS lost_user_id, fi.user_id AS found_user_id "
                        + "FROM matches m JOIN items li ON m.lost_item_id = li.id "
                        + "JOIN items fi ON m.found_item_id = fi.id WHERE m.id = ?", id);
        if (rows.isEmpty()) {
            throw new ApiException(404, "匹配记录不存在");
        }
        Map<String, Object> match = rows.get(0);
        int lostUserId = ((Number) get(match, "lost_user_id")).intValue();
        int foundUserId = ((Number) get(match, "found_user_id")).intValue();
        if (lostUserId != userId && foundUserId != userId) {
            throw new ApiException(403, "无权操作此匹配");
        }
        if (!"pending".equals(text(get(match, "status")))) {
            throw new ApiException(409, "该匹配已处理，请刷新查看最新状态");
        }

        Object lostItemId = get(match, "lost_item_id");
        Object foundItemId = get(match, "found_item_id");
        if ("confirmed".equals(status)) {
            Integer otherConfirmed = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM matches WHERE status = 'confirmed' AND id != ? "
                            + "AND (lost_item_id IN (?, ?) OR found_item_id IN (?, ?))",
                    Integer.class, id, lostItemId, foundItemId, lostItemId, foundItemId);
            if (otherConfirmed != null && otherConfirmed > 0) {
                throw new ApiException(409, "相关物品已确认其他匹配，不能重复确认");
            }
        }

        jdbc.update("UPDATE matches SET status = ? WHERE id = ?", status, id);

        if ("confirmed".equals(status)) {
            // 同一物品只能保留一个已确认匹配，其余待确认记录自动关闭
            jdbc.update("UPDATE matches SET status = 'rejected' WHERE status = 'pending' AND id != ? "
                            + "AND (lost_item_id IN (?, ?) OR found_item_id IN (?, ?))",
                    id, lostItemId, foundItemId, lostItemId, foundItemId);
            jdbc.update("UPDATE items SET status = 'matched', updated_at = CURRENT_TIMESTAMP "
                    + "WHERE id IN (?, ?)", lostItemId, foundItemId);

            int notifyUserId = lostUserId == userId ? foundUserId : lostUserId;
            int relatedItemId = notifyUserId == lostUserId
                    ? ((Number) get(match, "lost_item_id")).intValue()
                    : ((Number) get(match, "found_item_id")).intValue();
            notificationService.create(notifyUserId, "match_confirmed", "匹配已确认",
                    "您的物品匹配已被对方确认", relatedItemId);
        }

        Map<String, Object> updated = jdbc.queryForMap("SELECT * FROM matches WHERE id = ?", id);
        return R.ok(updated, "操作成功");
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
