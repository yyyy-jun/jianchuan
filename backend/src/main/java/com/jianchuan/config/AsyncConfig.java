package com.jianchuan.config;

import com.jianchuan.config.JianChuanProperties.PoolProps;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.task.AsyncTaskExecutor;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.web.servlet.config.annotation.AsyncSupportConfigurer;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.util.concurrent.Executor;
import java.util.concurrent.ThreadPoolExecutor;

/**
 * 异步线程池配置
 *
 * <p>定义三个专用线程池，避免不同业务互相抢资源：
 * <ul>
 *   <li><b>commonExecutor</b>  — 通用业务异步（默认 @Async 用这个）</li>
 *   <li><b>fileIoExecutor</b>  — 文件 IO 异步（上传/下载后处理等）</li>
 *   <li><b>wsExecutor</b>      — WebSocket 消息广播（高并发低延迟）</li>
 * </ul>
 *
 * <p>使用方式：
 * <pre>{@code
 *   @Async("wsExecutor")
 *   public void broadcastMsg(...) { ... }
 * }</pre>
 *
 * <p>拒绝策略：CallerRunsPolicy（满了就让提交线程自己跑，避免丢消息）
 */
@Slf4j
@Configuration
@EnableAsync
@RequiredArgsConstructor
public class AsyncConfig implements WebMvcConfigurer {

    private final JianChuanProperties props;

    /** 通用业务线程池 */
    @Bean("commonExecutor")
    public Executor commonExecutor() {
        return buildExecutor("jianchuan-common-", props.getThreadPool().getCommon());
    }

    /** 文件 IO 线程池 */
    @Bean("fileIoExecutor")
    public Executor fileIoExecutor() {
        return buildExecutor("jianchuan-fileio-", props.getThreadPool().getFileIo());
    }

    /** WebSocket 广播线程池 */
    @Bean("wsExecutor")
    public Executor wsExecutor() {
        return buildExecutor("jianchuan-ws-", props.getThreadPool().getWebsocket());
    }

    /** StreamingResponseBody 下载统一走文件 IO 池，并取消大文件异步请求超时 */
    @Override
    public void configureAsyncSupport(AsyncSupportConfigurer configurer) {
        configurer.setTaskExecutor((AsyncTaskExecutor) fileIoExecutor());
        configurer.setDefaultTimeout(-1L);
    }

    private Executor buildExecutor(String namePrefix, PoolProps p) {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setThreadNamePrefix(namePrefix);
        executor.setCorePoolSize(p.getCoreSize());
        executor.setMaxPoolSize(p.getMaxSize());
        executor.setQueueCapacity(p.getQueueCapacity());
        executor.setKeepAliveSeconds(p.getKeepAliveSeconds());
        // 队列满时，让调用线程自己执行（背压，避免丢任务）
        executor.setRejectedExecutionHandler(new ThreadPoolExecutor.CallerRunsPolicy());
        // 关闭时等待任务执行完
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(30);
        executor.initialize();
        log.info("[简传] 线程池已启动: {} core={} max={} queue={}",
            namePrefix, p.getCoreSize(), p.getMaxSize(), p.getQueueCapacity());
        return executor;
    }
}
