package com.lostfound.controller;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

/**
 * 单页应用路由回退：直接访问前端路由时返回 index.html。
 */
@Controller
public class SpaController {

    @GetMapping({
            "/login", "/register", "/post", "/search", "/messages",
            "/notifications", "/profile", "/my-posts", "/admin", "/item/{id}"
    })
    public String forward() {
        return "forward:/index.html";
    }
}
