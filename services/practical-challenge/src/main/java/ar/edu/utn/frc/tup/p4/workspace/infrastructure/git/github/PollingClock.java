package ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.github;

import java.util.concurrent.TimeUnit;

/**
 * Time source and sleeper of the readiness polling, injectable so a test can
 * drive the wait without sleeping.
 */
interface PollingClock {

    /**
     * Clock backed by the monotonic system clock and {@link Thread#sleep(long)}.
     */
    PollingClock SYSTEM = new PollingClock() {
        @Override
        public long nowMillis() {
            return TimeUnit.NANOSECONDS.toMillis(System.nanoTime());
        }

        @Override
        public void sleep(long millis) throws InterruptedException {
            Thread.sleep(millis);
        }
    };

    /**
     * Reads a monotonic instant.
     * @return a monotonic reading in milliseconds, only meaningful as a difference
     */
    long nowMillis();

    /**
     * Waits for the given time.
     * @param millis the time to wait in milliseconds
     * @throws InterruptedException when the waiting thread is interrupted
     */
    void sleep(long millis) throws InterruptedException;
}
