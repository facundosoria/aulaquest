package ar.edu.utn.frc.tup.p4.challenges;

import static org.assertj.core.api.Assertions.assertThat;

import ar.edu.utn.frc.tup.p4.shared.api.challenges.ChallengeSettingsBody;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AllowedItemEffect;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Contract verification test suite for wire representation (snake_case)
 * and thread-safe resolution of allowed item effects (G09-HU43).
 */
@DisplayName("G09-HU43: Allowed Item Effects Wire Contract and Concurrency")
class AllowedItemEffectsWireContractTest {

    private ObjectMapper objectMapper;

    @BeforeEach
    void setUp() {
        objectMapper = new ObjectMapper()
                .registerModule(new JavaTimeModule())
                .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
    }

    @Nested
    @DisplayName("1. Jackson Wire Deserialization (snake_case)")
    class WireDeserializationTests {

        /**
         * Verifies deserialization of explicit item effect settings in snake_case.
         *
         * @throws Exception if JSON deserialization fails
         */
        @Test
        @DisplayName("Deserializes complete snake_case item settings payload")
        void deserializesCompleteSnakeCaseItemSettings() throws Exception {
            String json = """
                    {
                      "allowed_item_effects": ["SHIELD", "BOOST_XP"],
                      "items_allowed": true,
                      "max_items_per_attempt": 2
                    }
                    """;

            ChallengeSettingsBody body = objectMapper.readValue(json, ChallengeSettingsBody.class);

            assertThat(body.allowedItemEffects()).containsExactly("SHIELD", "BOOST_XP");
            assertThat(body.itemsAllowed()).isTrue();
            assertThat(body.maxItemsPerAttempt()).isEqualTo(2);
        }

        /**
         * Verifies empty JSON body produces null fields without exception.
         *
         * @throws Exception if JSON deserialization fails
         */
        @Test
        @DisplayName("Deserializes empty payload into null settings members")
        void deserializesEmptyPayloadIntoNullFields() throws Exception {
            String json = "{}";

            ChallengeSettingsBody body = objectMapper.readValue(json, ChallengeSettingsBody.class);

            assertThat(body.allowedItemEffects()).isNull();
            assertThat(body.itemsAllowed()).isNull();
            assertThat(body.maxItemsPerAttempt()).isNull();
        }

        /**
         * Verifies empty list for allowed_item_effects deserializes cleanly.
         *
         * @throws Exception if JSON deserialization fails
         */
        @Test
        @DisplayName("Deserializes explicit empty array for allowed_item_effects")
        void deserializesExplicitEmptyArrayForAllowedEffects() throws Exception {
            String json = """
                    {
                      "allowed_item_effects": [],
                      "items_allowed": false,
                      "max_items_per_attempt": null
                    }
                    """;

            ChallengeSettingsBody body = objectMapper.readValue(json, ChallengeSettingsBody.class);

            assertThat(body.allowedItemEffects()).isEmpty();
            assertThat(body.itemsAllowed()).isFalse();
            assertThat(body.maxItemsPerAttempt()).isNull();
        }

        /**
         * Verifies unknown properties are ignored safely without failure.
         *
         * @throws Exception if JSON deserialization fails
         */
        @Test
        @DisplayName("Ignores unrecognized wire fields without throwing exception")
        void ignoresUnrecognizedWireFieldsSafely() throws Exception {
            String json = """
                    {
                      "allowed_item_effects": ["BOOST_COINS"],
                      "future_item_setting": "extra_option",
                      "another_unknown_field": 12345
                    }
                    """;

            ChallengeSettingsBody body = objectMapper.readValue(json, ChallengeSettingsBody.class);

            assertThat(body.allowedItemEffects()).containsExactly("BOOST_COINS");
        }
    }

    @Nested
    @DisplayName("2. Concurrency and Thread Safety")
    class ConcurrencyTests {

        private static final int THREAD_COUNT = 32;
        private static final int INVOCATIONS_PER_THREAD = 100;

        /**
         * Verifies concurrent lookups on AllowedItemEffect.find() are thread-safe.
         *
         * @throws InterruptedException if concurrent execution is interrupted
         * @throws ExecutionException if task execution fails
         */
        @Test
        @DisplayName("Concurrent lookups on AllowedItemEffect.find are race-free")
        void concurrentLookupsAreThreadSafe() throws InterruptedException, ExecutionException {
            ExecutorService executor = Executors.newFixedThreadPool(THREAD_COUNT);
            List<Callable<Boolean>> tasks = new ArrayList<>();

            for (int i = 0; i < THREAD_COUNT; i++) {
                tasks.add(() -> {
                    for (int j = 0; j < INVOCATIONS_PER_THREAD; j++) {
                        Optional<AllowedItemEffect> shield = AllowedItemEffect.find("SHIELD");
                        Optional<AllowedItemEffect> absorb = AllowedItemEffect.find("absorb_failure");
                        Optional<AllowedItemEffect> invalid = AllowedItemEffect.find("INVALID_EFFECT");

                        if (shield.isEmpty() || shield.get() != AllowedItemEffect.SHIELD) {
                            return false;
                        }
                        if (absorb.isEmpty() || absorb.get() != AllowedItemEffect.ABSORB_FAILURE) {
                            return false;
                        }
                        if (invalid.isPresent()) {
                            return false;
                        }
                    }
                    return true;
                });
            }

            try {
                List<Future<Boolean>> results = executor.invokeAll(tasks);
                for (Future<Boolean> result : results) {
                    assertThat(result.get()).isTrue();
                }
            } finally {
                executor.shutdown();
            }
        }

        /**
         * Verifies concurrent alias canonicalization is deterministic.
         *
         * @throws InterruptedException if execution is interrupted
         * @throws ExecutionException if execution throws exception
         */
        @Test
        @DisplayName("Concurrent canonicalAliasOf invocations are deterministic")
        void concurrentCanonicalAliasOfIsDeterministic() throws InterruptedException, ExecutionException {
            ExecutorService executor = Executors.newFixedThreadPool(THREAD_COUNT);
            List<Callable<Boolean>> tasks = new ArrayList<>();

            for (int i = 0; i < THREAD_COUNT; i++) {
                tasks.add(() -> {
                    for (int j = 0; j < INVOCATIONS_PER_THREAD; j++) {
                        String shield = AllowedItemEffect.canonicalAliasOf("absorb_failure");
                        String xp = AllowedItemEffect.canonicalAliasOf("xp_multiplier");
                        String coins = AllowedItemEffect.canonicalAliasOf("COIN_MULTIPLIER");
                        String custom = AllowedItemEffect.canonicalAliasOf("CUSTOM_EFFECT");

                        if (!"SHIELD".equals(shield) || !"BOOST_XP".equals(xp)
                                || !"BOOST_COINS".equals(coins) || !"CUSTOM_EFFECT".equals(custom)) {
                            return false;
                        }
                    }
                    return true;
                });
            }

            try {
                List<Future<Boolean>> results = executor.invokeAll(tasks);
                for (Future<Boolean> result : results) {
                    assertThat(result.get()).isTrue();
                }
            } finally {
                executor.shutdown();
            }
        }
    }
}
