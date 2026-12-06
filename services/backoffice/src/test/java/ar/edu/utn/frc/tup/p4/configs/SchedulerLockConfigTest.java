package ar.edu.utn.frc.tup.p4.configs;

import net.javacrumbs.shedlock.core.LockProvider;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.type.filter.AnnotationTypeFilter;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/**
 * Every scheduled task of the service must take a lock, so a second replica
 * never runs it at the same time as the first one.
 */
@Tag("unit")
@DisplayName("SchedulerLockConfig: one replica at a time per scheduled task")
class SchedulerLockConfigTest {

    private static final String BASE_PACKAGE = "ar.edu.utn.frc.tup.p4";

    // Shared on purpose: the risk refresh must not run in one replica while
    // the projection runs in another (ReadModelProjectionJob.LOCK_NAME).
    /** Lock names that more than one method of the same class may take. */
    private static final Set<String> SHARED_LOCKS = Set.of("readModelProjection");

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(SchedulerLockConfig.class)
            .withBean(DataSource.class, () -> mock(DataSource.class));

    @Test
    @DisplayName("every @Scheduled method of a bean also has @SchedulerLock, with a name of its own unless shared on purpose")
    void scheduledMethods_allOfThem_takeALockWithAUniqueName() throws ClassNotFoundException {
        // GIVEN
        ClassPathScanningCandidateComponentProvider scanner = new ClassPathScanningCandidateComponentProvider(false);
        scanner.addIncludeFilter(new AnnotationTypeFilter(Component.class));
        List<String> unlocked = new ArrayList<>();
        List<String> names = new ArrayList<>();
        Map<String, Set<String>> classesBySharedName = new HashMap<>();

        // WHEN
        for (BeanDefinition definition : scanner.findCandidateComponents(BASE_PACKAGE)) {
            Class<?> type = Class.forName(definition.getBeanClassName());
            for (Method method : type.getDeclaredMethods()) {
                if (method.isAnnotationPresent(Scheduled.class)) {
                    SchedulerLock lock = method.getAnnotation(SchedulerLock.class);
                    if (lock == null) {
                        unlocked.add(type.getSimpleName() + "." + method.getName());
                    } else if (SHARED_LOCKS.contains(lock.name())) {
                        classesBySharedName.computeIfAbsent(lock.name(), name -> new HashSet<>())
                                .add(type.getName());
                    } else {
                        names.add(lock.name());
                    }
                }
            }
        }

        // THEN: new scheduled tasks cannot be added without a lock
        assertThat(unlocked).as("scheduled methods without @SchedulerLock").isEmpty();
        assertThat(names).as("lock names of the scheduled methods").isNotEmpty().doesNotHaveDuplicates();
        assertThat(classesBySharedName).as("classes taking each shared lock")
                .containsOnlyKeys(SHARED_LOCKS)
                .allSatisfy((name, classes) -> assertThat(classes).hasSize(1));
    }

    @Test
    @DisplayName("the lock provider is on by default")
    void lockProvider_noProperty_isRegistered() {
        runner.run(context -> assertThat(context).hasSingleBean(LockProvider.class));
    }

    @Test
    @DisplayName("the lock provider is not registered when app.scheduling.lock.enabled is false")
    void lockProvider_disabledByProperty_isNotRegistered() {
        runner.withPropertyValues("app.scheduling.lock.enabled=false")
                .run(context -> assertThat(context).doesNotHaveBean(LockProvider.class));
    }
}
