package com.lostfound.common;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 统一响应结构：{ success, data, message }
 */
public final class R {

    private R() {
    }

    public static Map<String, Object> ok(Object data, String message) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("success", true);
        body.put("data", data);
        body.put("message", message);
        return body;
    }

    public static Map<String, Object> ok(Object data) {
        return ok(data, "获取成功");
    }

    public static Map<String, Object> fail(String message) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("success", false);
        body.put("message", message);
        return body;
    }
}
