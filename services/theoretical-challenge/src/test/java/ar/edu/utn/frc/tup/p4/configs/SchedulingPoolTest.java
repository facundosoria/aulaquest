package ar.edu.utn.frc.tup.p4.configs;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.test.annotation.DirtiesContext;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * HU91: los barridos programados (outbox, vencimiento de HU82, sugerencias de HU91 y respaldo de
 * HU102) no comparten un solo hilo. Si se turnaran, un Tema 07 lento demoraria la publicacion de la
 * nota al motor.
 *
 * <p>Se enciende un barrido para que exista el programador; su espera es larga para que no corra
 * durante el test.</p>
 */
@SpringBootTest(properties = {
        "app.correction.manual-deadline.sweep-enabled=true",
        "app.correction.manual-deadline.sweep-delay=PT1H"
})
@DirtiesContext
class SchedulingPoolTest {

    /** Los cuatro barridos que pueden correr a la vez. */
    private static final int SWEEPS = 4;

    @Autowired
    private ThreadPoolTaskScheduler taskScheduler;

    @Test
    @DisplayName("HU91: el programador tiene un hilo por barrido, asi un Tema 07 lento no frena al outbox")
    void eachSweepHasItsOwnThread() {
        assertThat(taskScheduler.getScheduledThreadPoolExecutor().getCorePoolSize()).isEqualTo(SWEEPS);
    }
}
