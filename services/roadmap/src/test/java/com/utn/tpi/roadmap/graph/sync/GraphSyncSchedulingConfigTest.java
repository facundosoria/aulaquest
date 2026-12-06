package com.utn.tpi.roadmap.graph.sync;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.task.TaskSchedulingAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * El respaldo de la copia a Neo4j corre en su propio planificador (T-18.3): una
 * pasada lenta no atrasa al outbox, que usa el planificador por defecto.
 */
@DisplayName("GraphSyncSchedulingConfig")
class GraphSyncSchedulingConfigTest {

    private final ApplicationContextRunner context = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(TaskSchedulingAutoConfiguration.class))
            .withUserConfiguration(GraphSyncSchedulingConfig.class, ThreadProbe.class);

    @Test
    void keepsTheDefaultSchedulerForTheOtherTasks() {
        context.run(app -> {
            assertThat(app).hasBean("taskScheduler").hasBean(GraphSyncSchedulingConfig.SCHEDULER);
            assertThat(app.getBean(TaskScheduler.class)).isSameAs(app.getBean("taskScheduler"));
        });
    }

    @Test
    void boundsTheImmediateCopyQueue() {
        context.withPropertyValues("app.features.graph-sync.executor-queue-capacity=7").run(app -> {
            ThreadPoolTaskExecutor executor =
                    (ThreadPoolTaskExecutor) app.getBean(GraphSyncSchedulingConfig.EXECUTOR);
            assertThat(executor.getThreadPoolExecutor().getQueue().remainingCapacity()).isEqualTo(7);
        });
    }

    @Test
    void rejectsTheImmediateCopyWhenTheQueueIsFull() throws Exception {
        context.withPropertyValues("app.features.graph-sync.executor-queue-capacity=1").run(app -> {
            ThreadPoolTaskExecutor executor =
                    (ThreadPoolTaskExecutor) app.getBean(GraphSyncSchedulingConfig.EXECUTOR);
            CountDownLatch running = new CountDownLatch(1);
            CountDownLatch release = new CountDownLatch(1);
            executor.execute(() -> {
                running.countDown();
                try {
                    release.await(5, TimeUnit.SECONDS);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                }
            });
            try {
                assertThat(running.await(5, TimeUnit.SECONDS)).isTrue();
                executor.execute(() -> { });
                assertThatThrownBy(() -> executor.execute(() -> { }))
                        .isInstanceOf(TaskRejectedException.class);
            } finally {
                release.countDown();
            }
        });
    }

    @Test
    void runsTheGraphSyncRetryOnItsOwnThread() {
        context.run(app -> {
            ThreadProbe probe = app.getBean(ThreadProbe.class);

            assertThat(probe.defaultThread.get(5, TimeUnit.SECONDS)).doesNotStartWith("graph-sync-retry-");
            assertThat(probe.graphSyncThread.get(5, TimeUnit.SECONDS)).startsWith("graph-sync-retry-");
        });
    }

    /** Una tarea en cada planificador que anota en qué hilo corrió. */
    @Configuration(proxyBeanMethods = false)
    static class ThreadProbe {

        private final CompletableFuture<String> defaultThread = new CompletableFuture<>();

        private final CompletableFuture<String> graphSyncThread = new CompletableFuture<>();

        @Scheduled(fixedDelay = 10)
        void likeTheOutbox() {
            defaultThread.complete(Thread.currentThread().getName());
        }

        @Scheduled(fixedDelay = 10, scheduler = GraphSyncSchedulingConfig.SCHEDULER)
        void likeTheRetry() {
            graphSyncThread.complete(Thread.currentThread().getName());
        }
    }
}
