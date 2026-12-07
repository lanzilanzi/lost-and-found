package com.lostfound.service;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 智能匹配：类别 30% + 标题 25% + 描述 20% + 距离 25%。
 */
@Service
public class MatchingService {

    private static final Pattern EN_WORD = Pattern.compile("[a-z]+");
    private static final Pattern NON_WORD = Pattern.compile("[^\\u4e00-\\u9fa5a-z0-9]");
    private static final Pattern CHINESE = Pattern.compile("[\\u4e00-\\u9fa5]");

    private final JdbcTemplate jdbc;

    public MatchingService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public record Candidate(Map<String, Object> candidate, double score, Map<String, Object> details) {
    }

    public List<Candidate> findMatches(int itemId) {
        List<Map<String, Object>> items = jdbc.queryForList("SELECT * FROM items WHERE id = ?", itemId);
        if (items.isEmpty()) {
            return List.of();
        }
        Map<String, Object> item = items.get(0);
        String type = String.valueOf(item.get("type"));
        String targetType = "lost".equals(type) ? "found" : "lost";
        int ownerId = ((Number) item.get("user_id")).intValue();

        // 活跃信息均可参与匹配；已建立匹配记录的信息即使已确认，也继续保留在结果中
        String existingMatch = "lost".equals(type)
                ? "EXISTS (SELECT 1 FROM matches m WHERE m.lost_item_id = ? AND m.found_item_id = items.id)"
                : "EXISTS (SELECT 1 FROM matches m WHERE m.found_item_id = ? AND m.lost_item_id = items.id)";
        List<Map<String, Object>> candidates = jdbc.queryForList(
                "SELECT * FROM items WHERE type = ? AND user_id != ? AND (status = 'active' OR "
                        + existingMatch + ")",
                targetType, ownerId, itemId);

        List<Candidate> results = new ArrayList<>();
        for (Map<String, Object> candidate : candidates) {
            double total = 0;

            boolean categoryMatch = item.get("category") != null && candidate.get("category") != null
                    && String.valueOf(item.get("category")).equals(String.valueOf(candidate.get("category")));
            total += (categoryMatch ? 1 : 0) * 30;

            double titleSimilarity = textSimilarity(str(item.get("title")), str(candidate.get("title")));
            total += titleSimilarity * 25;

            double descSimilarity = textSimilarity(str(item.get("description")), str(candidate.get("description")));
            total += descSimilarity * 20;

            Double distance = distance(
                    dbl(item.get("lat")), dbl(item.get("lng")),
                    dbl(candidate.get("lat")), dbl(candidate.get("lng")));
            double locationScore = 0;
            if (distance != null) {
                locationScore = Math.max(0, 1 - distance / 5.0);
            } else {
                // 表单未填坐标时，使用地点文本相似度，避免地点维度永远为 0
                locationScore = textSimilarity(str(item.get("location_name")), str(candidate.get("location_name")));
            }
            total += locationScore * 25;

            Map<String, Object> details = new LinkedHashMap<>();
            details.put("categoryMatch", categoryMatch);
            details.put("titleSimilarity", round2(titleSimilarity));
            details.put("descriptionSimilarity", round2(descSimilarity));
            details.put("locationSimilarity", round2(locationScore));
            details.put("distance", distance == null ? null : round2(distance));

            results.add(new Candidate(candidate, round2(total), details));
        }
        results.sort((a, b) -> Double.compare(b.score(), a.score()));
        List<Candidate> relevant = new ArrayList<>();
        for (Candidate candidate : results) {
            if (candidate.score() >= 20) {
                relevant.add(candidate);
            }
            if (relevant.size() == 10) {
                break;
            }
        }
        return relevant;
    }

    /**
     * 中文 2-gram + 中文单字 + 英文单词，使用 Jaccard 相似度。
     */
    public double textSimilarity(String text1, String text2) {
        if (text1 == null || text2 == null || text1.isBlank() || text2.isBlank()) {
            return 0;
        }
        Set<String> set1 = tokenize(text1);
        Set<String> set2 = tokenize(text2);
        if (set1.isEmpty() || set2.isEmpty()) {
            return 0;
        }
        int overlap = 0;
        for (String token : set1) {
            if (set2.contains(token)) {
                overlap++;
            }
        }
        int union = set1.size() + set2.size() - overlap;
        return union == 0 ? 0 : (double) overlap / union;
    }

    private Set<String> tokenize(String text) {
        String lower = text.toLowerCase().trim();
        Set<String> tokens = new HashSet<>();

        Matcher english = EN_WORD.matcher(lower);
        while (english.find()) {
            String word = english.group();
            if (word.length() > 1) {
                tokens.add(word);
            }
        }

        String cleaned = NON_WORD.matcher(lower).replaceAll("");
        for (int i = 0; i < cleaned.length() - 1; i++) {
            String bigram = cleaned.substring(i, i + 2);
            if (CHINESE.matcher(bigram.substring(0, 1)).matches()
                    && CHINESE.matcher(bigram.substring(1)).matches()) {
                tokens.add(bigram);
            }
        }
        for (int i = 0; i < cleaned.length(); i++) {
            String ch = cleaned.substring(i, i + 1);
            if (CHINESE.matcher(ch).matches()) {
                tokens.add(ch);
            }
        }
        return tokens;
    }

    /**
     * Haversine 公式，返回公里数。
     */
    public Double distance(Double lat1, Double lng1, Double lat2, Double lng2) {
        if (lat1 == null || lng1 == null || lat2 == null || lng2 == null) {
            return null;
        }
        double earthRadius = 6371.0;
        double dLat = Math.toRadians(lat2 - lat1);
        double dLng = Math.toRadians(lng2 - lng1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                * Math.sin(dLng / 2) * Math.sin(dLng / 2);
        double c = 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
        return earthRadius * c;
    }

    private String str(Object value) {
        return value == null ? null : String.valueOf(value);
    }

    private Double dbl(Object value) {
        return value instanceof Number number ? number.doubleValue() : null;
    }

    private double round2(double value) {
        return Math.round(value * 100) / 100.0;
    }
}
