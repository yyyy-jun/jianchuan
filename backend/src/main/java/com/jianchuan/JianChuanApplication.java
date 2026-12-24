package com.jianchuan;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * 简传 - Spring Boot 启动类
 *
 * <p>这是整个后端服务的入口。启动后会：
 * <ol>
 *   <li>在 8080 端口启动 HTTP 服务（REST + WebSocket）</li>
 *   <li>启动 UDP 广播，向局域网宣告自己的存在</li>
 *   <li>监听其他设备的广播，自动发现同网段的简传用户</li>
 * </ol>
 *
 * <p>启动方式：
 * <pre>{@code mvn spring-boot:run}</pre>
 * 或打包后：
 * <pre>{@code java -jar jianchuan-backend.jar}</pre>
 *
 * @author 简传开发
 */
@SpringBootApplication
@EnableScheduling   // 开启定时任务（用于心跳/设备列表刷新）
public class JianChuanApplication {

    public static void main(String[] args) {
        SpringApplication.run(JianChuanApplication.class, args);
        System.out.println("======================================");
        System.out.println("  简传 启动成功！");
        System.out.println("  HTTP 接口: http://localhost:8080/api");
        System.out.println("  WebSocket: ws://localhost:8080/api/ws/chat");
        System.out.println("======================================");
    }
}
