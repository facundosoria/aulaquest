package ar.edu.utn.frc.tup.p4.acceptance;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * US-12004 T04 on the production engine: every saga scenario of
 * {@link ChestPurchaseSagaAcceptanceTest}, inherited as it is, against PostgreSQL 16 with the
 * Flyway schema, plus the races the chest row lock closes: two purchases with a limit of 1, and the
 * same idempotency key sent twice at once. {@code disabledWithoutDocker = true}: skipped, not
 * failed, without a Docker daemon.
 */
@Testcontainers(disabledWithoutDocker = true)
@DisplayName("US-12004 T04: saga y carreras de la compra de cofres, en PostgreSQL")
class ChestPurchaseSagaPostgresTest extends ChestPurchaseSagaAcceptanceTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    private static final int CALLERS = 6;

    @DynamicPropertySource
    static void postgres(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.datasource.driver-class-name", () -> "org.postgresql.Driver");
        registry.add("spring.flyway.enabled", () -> "true");
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
        registry.add("spring.jpa.defer-datasource-initialization", () -> "false");
    }

    @Test
    @DisplayName("Compras simultáneas con límite 1 por día: una sola orden y las demás 422")
    void concurrentPurchases_withLimitOne_should_leaveOneOrder() throws Exception {
        String course = course("race-limit");
        long chestId = publishedChest(course, "{\"max_per_student\": 1, \"period\": \"DAY\"}",
                rarePrize(shield(course, 10), "EPIC"));

        List<ResponseEntity<String>> answers = race(i -> purchase(course, chestId, "k-race-" + i, STUDENT));

        assertThat(answers).filteredOn(r -> r.getStatusCode().value() == 202).hasSize(1);
        assertThat(answers).filteredOn(r -> r.getStatusCode().value() == 422).hasSize(CALLERS - 1);
        assertThat(orderRepository.findAll().stream().filter(o -> Long.valueOf(chestId).equals(o.getChestId())))
                .hasSize(1);
    }

    @Test
    @DisplayName("La misma clave enviada a la vez: una orden, un sorteo y la misma respuesta para todos")
    void concurrentSameKey_should_leaveOneOrderAndOneDraw() throws Exception {
        String course = course("race-key");
        long chestId = publishedChest(course, "{\"max_per_student\": 1, \"period\": \"DAY\"}",
                rarePrize(shield(course, 10), "EPIC"));

        List<ResponseEntity<String>> answers = race(i -> purchase(course, chestId, "k-race-same", STUDENT));

        assertThat(answers).allSatisfy(r -> assertThat(r.getStatusCode().value()).as("body %s", r.getBody())
                .isEqualTo(202));
        assertThat(answers.stream().map(r -> read(r).path("order_id").asLong()).distinct()).hasSize(1);
        assertThat(drawRepository.findAll().stream().filter(d -> d.getChestId().equals(chestId))).hasSize(1);
    }

    private List<ResponseEntity<String>> race(java.util.function.IntFunction<ResponseEntity<String>> call)
            throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(CALLERS);
        try {
            CountDownLatch start = new CountDownLatch(1);
            List<Future<ResponseEntity<String>>> futures = IntStream.range(0, CALLERS)
                    .mapToObj(i -> pool.submit((Callable<ResponseEntity<String>>) () -> {
                        start.await();
                        return call.apply(i);
                    })).toList();
            start.countDown();
            List<ResponseEntity<String>> answers = new java.util.ArrayList<>();
            for (Future<ResponseEntity<String>> future : futures) {
                answers.add(future.get());
            }
            return answers;
        } finally {
            pool.shutdownNow();
        }
    }
}
