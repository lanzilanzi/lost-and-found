package com.lostfound.controller;

import com.lostfound.common.R;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api")
public class StatsController {

    private final JdbcTemplate jdbc;

    public StatsController(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @GetMapping("/health")
    public Map<String, Object> health() {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("status", "ok");
        data.put("time", OffsetDateTime.now().toString());
        return R.ok(data, "服务正常运行");
    }

    @GetMapping("/stats/overview")
    public Map<String, Object> overview() {
        Integer totalItems = jdbc.queryForObject("SELECT COUNT(*) FROM items", Integer.class);
        Integer lostCount = jdbc.queryForObject("SELECT COUNT(*) FROM items WHERE type = 'lost'", Integer.class);
        Integer foundCount = jdbc.queryForObject("SELECT COUNT(*) FROM items WHERE type = 'found'", Integer.class);
        Integer totalMatches = jdbc.queryForObject("SELECT COUNT(*) FROM matches", Integer.class);
        Integer confirmedMatches = jdbc.queryForObject(
                "SELECT COUNT(*) FROM matches WHERE status = 'confirmed'", Integer.class);
        Integer totalUsers = jdbc.queryForObject("SELECT COUNT(*) FROM users", Integer.class);
        Integer todayCount = jdbc.queryForObject(
                "SELECT COUNT(*) FROM items WHERE date(created_at, 'localtime') = date('now', 'localtime')", Integer.class);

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

        List<Map<String, Object>> hotItems = new ArrayList<>();
        for (Map<String, Object> row : topCategories) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("name", row.get("category"));
            item.put("count", row.get("count"));
            hotItems.add(item);
        }
        List<Map<String, Object>> hotAreas = new ArrayList<>();
        for (Map<String, Object> row : topLocations) {
            Map<String, Object> area = new LinkedHashMap<>();
            area.put("name", row.get("location_name"));
            area.put("area", row.get("location_name"));
            area.put("count", row.get("count"));
            hotAreas.add(area);
        }

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("postCount", totalItems == null ? 0 : totalItems);
        data.put("lostCount", lostCount == null ? 0 : lostCount);
        data.put("foundCount", foundCount == null ? 0 : foundCount);
        data.put("matchCount", matches);
        data.put("matched", confirmed);
        data.put("confirmedMatches", confirmed);
        data.put("today", todayCount == null ? 0 : todayCount);
        data.put("matchRate", matchRate);
        data.put("userCount", totalUsers == null ? 0 : totalUsers);
        data.put("hotItems", hotItems);
        data.put("hotAreas", hotAreas);
        return R.ok(data);
    }
}
