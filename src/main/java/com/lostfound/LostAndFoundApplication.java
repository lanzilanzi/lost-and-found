package com.lostfound;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

import java.nio.file.Files;
import java.nio.file.Path;

@SpringBootApplication
public class LostAndFoundApplication {

    public static void main(String[] args) throws Exception {
        // SQLite 与上传目录需要在数据源初始化前创建
        Files.createDirectories(Path.of("data"));
        Files.createDirectories(Path.of("uploads"));

        SpringApplication.run(LostAndFoundApplication.class, args);
        System.out.println("=================================================");
        System.out.println(" 寻物启事与失物招领平台已启动");
        System.out.println(" 访问地址: http://localhost:8080");
        System.out.println(" 管理员账号: admin / admin123");
        System.out.println(" 演示账号:   demo  / demo123");
        System.out.println("=================================================");
    }
}
