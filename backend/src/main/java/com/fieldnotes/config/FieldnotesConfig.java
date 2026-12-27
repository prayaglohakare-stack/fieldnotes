package com.fieldnotes.config;

import com.fieldnotes.ingestion.TarballDependencyParser;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
public class FieldnotesConfig implements WebMvcConfigurer {

    private final FieldnotesProperties properties;

    public FieldnotesConfig(FieldnotesProperties properties) {
        this.properties = properties;
    }

    @Override
    public void addCorsMappings(CorsRegistry registry) {
        registry.addMapping("/api/**")
                .allowedOrigins(properties.cors().allowedOriginList().toArray(String[]::new))
                .allowedMethods("GET", "POST", "OPTIONS")
                .allowedHeaders("Content-Type", "Idempotency-Key", "Accept")
                .maxAge(3600);
    }

    /**
     * Bounded executor with explicit AbortPolicy so excessive submissions fail fast
     * with HTTP 429 QUEUE_FULL rather than exhausting JVM memory.
     */
    @Bean(destroyMethod = "shutdownNow")
    public ExecutorService analysisExecutor() {
        int core = Math.max(1, properties.analysis().coreThreads());
        int max = Math.max(core, properties.analysis().maxThreads());
        int capacity = Math.max(1, properties.analysis().queueCapacity());
        AtomicInteger counter = new AtomicInteger(1);
        ThreadFactory factory = r -> {
            Thread t = new Thread(r, "fieldnotes-analysis-" + counter.getAndIncrement());
            t.setDaemon(true);
            return t;
        };
        return new ThreadPoolExecutor(
                core,
                max,
                60L,
                TimeUnit.SECONDS,
                new ArrayBlockingQueue<>(capacity),
                factory,
                new ThreadPoolExecutor.AbortPolicy()
        );
    }

    @Bean
    public TarballDependencyParser tarballDependencyParser() {
        return new TarballDependencyParser(
                properties.github().maxParsedSourceFiles(),
                properties.github().maxSourceFileBytes(),
                properties.github().maxDecompressedTarballBytes(),
                properties.github().maxArchiveEntries()
        );
    }
}
