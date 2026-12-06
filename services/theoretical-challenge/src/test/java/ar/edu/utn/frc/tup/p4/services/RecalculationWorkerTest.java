package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.configs.RecalculationSettings;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationRevisionRepository;
import ar.edu.utn.frc.tup.p4.repositories.RecalculationRepository;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Pageable;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.scheduling.annotation.ScheduledAnnotationBeanPostProcessor;
import ar.edu.utn.frc.tup.p4.configs.RecalculationSchedulingConfig;
import org.mockito.ArgumentCaptor;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** HU53 #4849/#4858: una falla no impide avanzar ni borra trabajo durable. */
class RecalculationWorkerTest {

    @Test
    @DisplayName("HU53: una evaluacion fallida no revierte ni oculta las siguientes")
    void aFailureDoesNotBlockTheFollowingEvaluations() {
        final EvaluationRevisionRepository queue = mock(EvaluationRevisionRepository.class);
        final RecalculationRepository jobs = mock(RecalculationRepository.class);
        final RecalculationProcessor processor = mock(RecalculationProcessor.class);
        final TenantJobOrganizations organizations = mock(TenantJobOrganizations.class);
        final UUID otherOrganization = UUID.randomUUID();
        when(organizations.findAll()).thenReturn(List.of(TestOrganizations.PRIMARY, otherOrganization));
        final UUID broken = UUID.randomUUID();
        final UUID healthy = UUID.randomUUID();
        when(queue.findPending(eq(TestOrganizations.PRIMARY), any()))
                .thenReturn(List.of(broken), List.of(healthy), List.of());
        when(queue.findPending(eq(otherOrganization), any())).thenReturn(List.of());
        doThrow(new IllegalStateException("datos incompletos")).when(processor).process(broken);
        final RecalculationWorker worker = new RecalculationWorker(queue, processor, new RecalculationSettings(1),
                jobs, organizations);

        worker.runBatch();
        worker.runBatch();
        worker.runBatch();

        verify(processor, times(2)).process(healthy);
        verify(jobs, times(3)).refreshProgress();
        final ArgumentCaptor<Pageable> pages = ArgumentCaptor.forClass(Pageable.class);
        verify(queue, times(3)).findPending(eq(TestOrganizations.PRIMARY), pages.capture());
        verify(queue, times(3)).findPending(eq(otherOrganization), any());
        assertThat(pages.getAllValues()).extracting(Pageable::getPageNumber).containsExactly(0, 1, 0);
    }

    @Test
    @DisplayName("HU53: un lote no positivo falla al iniciar")
    void rejectsAnUnboundedOrInvalidBatch() {
        assertThatThrownBy(() -> new RecalculationSettings(0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new RecalculationSettings(-1)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("HU53: habilitar solo el recalculo activa el scheduler, sin depender de Kafka")
    void schedulingIsIndependentOfTheOtherWorkers() {
        final ApplicationContextRunner runner = new ApplicationContextRunner()
                .withUserConfiguration(RecalculationSchedulingConfig.class);
        runner.withPropertyValues("app.recalculation.enabled=true").run(context ->
                assertThat(context).hasSingleBean(ScheduledAnnotationBeanPostProcessor.class));
        runner.withPropertyValues("app.recalculation.enabled=false").run(context ->
                assertThat(context).doesNotHaveBean(ScheduledAnnotationBeanPostProcessor.class));
    }
}
