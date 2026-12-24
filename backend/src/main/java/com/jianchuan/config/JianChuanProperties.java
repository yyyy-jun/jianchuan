package com.jianchuan.config;

import jakarta.annotation.PostConstruct;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * 简传自定义配置属性
 *
 * <p>对应 application.yml 中的 {@code jianchuan.*} 节点。
 * Spring Boot 会自动把 yaml 的值绑定到这里。
 *
 * <p>这里用 {@code @ConfigurationProperties} 而不是散落在各个类里
 * 用 {@code @Value}，好处是集中管理、类型安全。
 *
 * @author 简传开发
 */
@Getter
@Setter
@Configuration
@ConfigurationProperties(prefix = "jianchuan")
public class JianChuanProperties {

    /** 文件下载/接收保存目录 */
    private String downloadDir = System.getProperty("user.home") + "/jianchuan-files";

    /** 文件中心专用存储根目录（用户主动上传、长期保留的文件） */
    private String fileCenterDir = "D:/workspace/简传/file-center";

    /** 单个分块大小（字节），默认 10MB */
    private long chunkSize = 10 * 1024 * 1024L;

    /** UDP 广播发现端口 */
    private int discoverPort = 9090;

    /** 当前设备名 */
    private String deviceName = System.getenv().getOrDefault("COMPUTERNAME", "简传设备");

    /** WebSocket 消息端点路径 */
    private String wsPath = "/ws/chat";

    /** 业务线程池配置 */
    private ThreadPoolProps threadPool = new ThreadPoolProps();

    /** 文件中心下载优化配置 */
    private FileCenterProps fileCenter = new FileCenterProps();

    @Getter
    @Setter
    public static class ThreadPoolProps {
        private PoolProps common = new PoolProps(8, 32, 500, 60);
        private PoolProps fileIo = new PoolProps(4, 16, 200, 120);
        private PoolProps websocket = new PoolProps(4, 16, 1000, 60);
    }

    @Getter
    @Setter
    public static class PoolProps {
        private int coreSize;
        private int maxSize;
        private int queueCapacity;
        private int keepAliveSeconds;
        public PoolProps() {}
        public PoolProps(int core, int max, int queue, int keep) {
            this.coreSize = core;
            this.maxSize = max;
            this.queueCapacity = queue;
            this.keepAliveSeconds = keep;
        }
    }

    @Getter
    @Setter
    public static class FileCenterProps {
        /** 下载缓冲区大小（字节），默认 1MB */
        private int downloadBufferSize = 1024 * 1024;
        /** 是否支持 HTTP Range（断点续传 / 多线程下载器） */
        private boolean supportRange = true;
    }

    /**
     * 启动时创建下载目录（如果不存在）。
     * 用 {@link PostConstruct} 保证 Spring 注入完成后立即执行。
     */
    @PostConstruct
    public void init() {
        try {
            Path path = Paths.get(downloadDir);
            if (!Files.exists(path)) {
                Files.createDirectories(path);
                System.out.println("[简传] 已创建下载目录: " + path.toAbsolutePath());
            }
        } catch (IOException e) {
            System.err.println("[简传] 创建下载目录失败: " + e.getMessage());
        }
        try {
            Path fc = Paths.get(fileCenterDir);
            if (!Files.exists(fc)) {
                Files.createDirectories(fc);
                System.out.println("[简传] 已创建文件中心目录: " + fc.toAbsolutePath());
            }
        } catch (IOException e) {
            System.err.println("[简传] 创建文件中心目录失败: " + e.getMessage());
        }
    }
}
