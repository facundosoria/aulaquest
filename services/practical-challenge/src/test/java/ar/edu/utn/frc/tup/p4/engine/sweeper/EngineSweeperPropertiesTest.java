package ar.edu.utn.frc.tup.p4.engine.sweeper;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The retry schedule the defaults give, and the knobs that reshape it.
 */
class EngineSweeperPropertiesTest {

    private final EngineSweeperProperties properties = new EngineSweeperProperties();

    @Test
    void theDefaultsSpaceElevenRetriesPastTwoHoursAndKeepThreeHoursAsTheFinalCut() {
        assertEquals(11, properties.getMaxRetries());
        assertEquals(Duration.ofMinutes(2), properties.getMinAge());
        assertEquals(Duration.ofMinutes(180), properties.getMaxAge());
        assertEquals(2.0, properties.getRetryBackoffMultiplier());
        assertEquals(Duration.ofMinutes(15), properties.getMaxRetryInterval());
    }

    @Test
    void theRetriesAreDueAtGrowingMinutesUpToTheCapAndOneComesAfterTheTwoHourMark() {
        long[] minutes = IntStream.range(0, 11).mapToLong(retries -> properties.retryDueAfter(retries).toMinutes())
                .toArray();

        assertEquals("[2, 6, 14, 29, 44, 59, 74, 89, 104, 119, 134]", java.util.Arrays.toString(minutes));
    }

    @Test
    void theGiveUpOfTheLastRetryComesBeforeTheMaximumAge() {
        Duration giveUpAt = properties.retryDueAfter(properties.getMaxRetries());

        assertEquals(149, giveUpAt.toMinutes());
        assertTrue(giveUpAt.compareTo(properties.getMaxAge()) < 0);
    }

    @Test
    void aUnitMultiplierWithTheCapAtTheMinimumAgeSpacesTheRetriesEvenly() {
        properties.setRetryBackoffMultiplier(1.0);
        properties.setMaxRetryInterval(properties.getMinAge());

        assertEquals(Duration.ofMinutes(2), properties.retryDueAfter(0));
        assertEquals(Duration.ofMinutes(10), properties.retryDueAfter(4));
    }

    @Test
    void aMultiplierBelowOneIsTreatedAsOne() {
        properties.setRetryBackoffMultiplier(0.5);

        assertEquals(Duration.ofMinutes(6), properties.retryDueAfter(2));
    }

    @Test
    void aCapShorterThanTheMinimumAgeIsTreatedAsTheMinimumAge() {
        properties.setMaxRetryInterval(Duration.ofSeconds(30));

        assertEquals(Duration.ofMinutes(6), properties.retryDueAfter(2));
    }

    @Test
    void aHugeMultiplierIsCappedInsteadOfOverflowing() {
        properties.setRetryBackoffMultiplier(1_000_000.0);

        assertEquals(Duration.ofMinutes(2 + 15 * 49), properties.retryDueAfter(49));
    }
}
