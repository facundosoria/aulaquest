package com.utn.tpi.roadmap.parameters;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.scheduling.TaskScheduler;

import java.time.Instant;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;

/**
 * El catálogo se publica en el scheduler propio: ApplicationReadyEvent no
 * espera a Kafka.
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("ParameterCatalogStartup")
class ParameterCatalogStartupTest {

    @Mock
    private ParameterCatalogPublisher publisher;

    @Mock
    private TaskScheduler scheduler;

    @Test
    void schedulesTheFirstPublishInsteadOfBlockingStartup() {
        ParameterCatalogStartup startup = new ParameterCatalogStartup(publisher, scheduler);

        startup.publishOnStartup();

        ArgumentCaptor<Runnable> task = ArgumentCaptor.forClass(Runnable.class);
        verify(scheduler).schedule(task.capture(), any(Instant.class));
        task.getValue().run();
        verify(publisher).publishNow();
    }
}
