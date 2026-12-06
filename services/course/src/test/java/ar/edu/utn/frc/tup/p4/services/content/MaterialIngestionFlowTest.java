package ar.edu.utn.frc.tup.p4.services.content;

import ar.edu.utn.frc.tup.p4.support.TestOrganization;
import ar.edu.utn.frc.tup.p4.entities.CohortProfessorRole;
import ar.edu.utn.frc.tup.p4.entities.CohortStatus;
import ar.edu.utn.frc.tup.p4.entities.CourseBase;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.CourseCohortProfessor;
import ar.edu.utn.frc.tup.p4.entities.CourseContent;
import ar.edu.utn.frc.tup.p4.entities.CourseSection;
import ar.edu.utn.frc.tup.p4.entities.Institution;
import ar.edu.utn.frc.tup.p4.entities.MaterialIndexingStatus;
import ar.edu.utn.frc.tup.p4.repositories.CourseBaseRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortProfessorRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseContentRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseSectionRepository;
import ar.edu.utn.frc.tup.p4.repositories.EnrollmentRepository;
import ar.edu.utn.frc.tup.p4.repositories.InstitutionRepository;
import ar.edu.utn.frc.tup.p4.security.RequestLogFilter;
import ar.edu.utn.frc.tup.p4.services.storage.ObjectStorageService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.dockerjava.api.model.ExposedPort;
import com.github.dockerjava.api.model.PortBinding;
import com.github.dockerjava.api.model.Ports;
import org.apache.kafka.clients.admin.AdminClient;
import org.apache.kafka.clients.admin.AdminClientConfig;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.header.Headers;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.containers.Container.ExecResult;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.images.builder.Transferable;

import java.io.IOException;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The whole path a PDF takes to the AI tutor, against a REAL Kafka and a REAL
 * Garage: upload through the signed URL, confirm, the event that announces it
 * (snake_case, keyed by cohort, with a read URL that really serves the bytes and
 * a hash that matches them), the answer of llm-service and the retirement. Only
 * llm-service is played by the test. Skipped when Docker is not available.
 */
@SpringBootTest
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@Tag("integration")
class MaterialIngestionFlowTest {

    /** Bucket created in Garage. */
    private static final String BUCKET = "course-files";

    /** Garage image; the same version the platform runs. */
    private static final String GARAGE_IMAGE = "dxflrs/garage:v2.3.0";

    /** Single-node Kafka (KRaft). */
    private static final String KAFKA_IMAGE = "apache/kafka:3.8.0";

    /** Topic Cursos publishes to. */
    private static final String COURSE_TOPIC = "courses.events";

    /** Topic llm-service publishes to. */
    private static final String LLM_TOPIC = "llm.events";

    /** Upper bound for an asynchronous Kafka round trip. */
    private static final Duration EVENT_TIMEOUT = Duration.ofSeconds(20);

    /** Upper bound for the listener to update persisted indexing state. */
    private static final Duration INDEXING_TIMEOUT = Duration.ofSeconds(10);

    /** Small window used exclusively to prove that no event was emitted. */
    private static final Duration NO_EVENT_WINDOW = Duration.ofSeconds(1);

    /** Poll cadence for Kafka and repository state; keeps feedback responsive. */
    private static final Duration POLL_INTERVAL = Duration.ofMillis(200);

    /** Seconds to wait for the Garage RPC server, which starts after the node id is available. */
    private static final int RPC_READY_ATTEMPTS = 30;

    /** Professor with write access. */
    private static final UUID PROFESSOR_ID = UUID.fromString("2db91e4f-a408-4b4f-85ec-a68804984cad");

    /** Event type of the announcement. */
    private static final String PUBLISHED = "COURSE_MATERIAL_PUBLISHED";

    /** Path of the contents of the cohort under test. */
    private static final String CONTENTS = "/api/course/course-cohorts/";

    /** Minimal single-node Garage configuration. */
    private static final String GARAGE_CONFIG = """
            metadata_dir="/var/lib/garage/meta"
            data_dir="/var/lib/garage/data"
            db_engine="sqlite"
            replication_factor=1
            rpc_bind_addr="[::]:3901"
            rpc_public_addr="127.0.0.1:3901"
            [s3_api]
            s3_region="garage"
            api_bind_addr="[::]:3900"
            [admin]
            api_bind_addr="[::]:3903"
            """;

    /** Garage for this JVM. */
    private static GenericContainer<?> garage;

    /** Kafka for this JVM. */
    private static GenericContainer<?> kafka;

    /** Address the application and the test reach Kafka at. */
    private static String bootstrap;

    /** Garage endpoint, for the application. */
    private static String garageEndpoint;

    /** Garage key id. */
    private static String accessKey;

    /** Garage secret. */
    private static String secretKey;

    /** One producer is sufficient for all methods in this non-parallel test class. */
    private static KafkaProducer<String, String> tutorProducer;

    /** Guards deterministic, once-per-class infrastructure initialization. */
    private static boolean infrastructureStarted;

    /** Reads JSON. */
    private final ObjectMapper json = new ObjectMapper();

    /** Plain HTTP client: stands in for the browser and for llm-service. */
    private final HttpClient http = HttpClient.newHttpClient();

    @Autowired
    private WebApplicationContext webApplicationContext;

    @Autowired
    private CourseContentRepository contentRepository;

    @Autowired
    private CourseSectionRepository sectionRepository;

    @Autowired
    private CourseCohortRepository cohortRepository;

    @Autowired
    private CourseCohortProfessorRepository professorRepository;

    @Autowired
    private EnrollmentRepository enrollmentRepository;

    @Autowired
    private CourseBaseRepository baseRepository;

    @Autowired
    private InstitutionRepository institutionRepository;

    @Autowired
    private ObjectStorageService storage;

    @Autowired
    private RequestLogFilter requestLogFilter;

    private CourseCohort cohort;

    private CourseSection section;

    @BeforeAll
    static void startInfrastructure() throws Exception {
        Assumptions.assumeTrue(DockerClientFactory.instance().isDockerAvailable(), "Docker is not available");
        synchronized (MaterialIngestionFlowTest.class) {
            if (infrastructureStarted) {
                return;
            }
            startGarage();
            startKafka();
            tutorProducer = new KafkaProducer<>(producerConfig());
            infrastructureStarted = true;
        }
    }

    @AfterAll
    static void stopInfrastructure() {
        if (tutorProducer != null) {
            tutorProducer.close();
        }
        if (garage != null) {
            garage.stop();
        }
        if (kafka != null) {
            kafka.stop();
        }
    }

    @DynamicPropertySource
    static void infrastructure(DynamicPropertyRegistry registry) throws Exception {
        // Spring resolves these properties while creating its context, before @BeforeAll.
        // Starting here makes the endpoints available deterministically to that context.
        startInfrastructure();
        registry.add("app.kafka.bootstrap-servers", () -> bootstrap);
        registry.add("app.kafka.listener-auto-startup", () -> "true");
        registry.add("app.kafka.retry-backoff-ms", () -> "200");
        registry.add("app.storage.endpoint", () -> garageEndpoint);
        registry.add("app.storage.public-endpoint", () -> garageEndpoint);
        registry.add("app.storage.bucket", () -> BUCKET);
        registry.add("app.storage.access-key", () -> accessKey);
        registry.add("app.storage.secret-key", () -> secretKey);
    }

    @BeforeEach
    void setUp() {
        contentRepository.deleteAll();
        sectionRepository.deleteAll();
        enrollmentRepository.deleteAll();
        professorRepository.deleteAll();
        cohortRepository.deleteAll();
        baseRepository.deleteAll();
        institutionRepository.deleteAll();

        Institution institution = institutionRepository.save(new Institution("UTN " + UUID.randomUUID(), true));
        CourseBase base = baseRepository.save(TestOrganization.courseBase(institution, "Ingles II", "Desc"));
        CourseCohort created = new CourseCohort(base, LocalDate.of(2026, 4, 1), LocalDate.of(2026, 7, 31));
        created.setStatus(CohortStatus.ACTIVE);
        cohort = cohortRepository.save(created);
        professorRepository.save(CourseCohortProfessor.builder().courseCohort(cohort)
                .professorId(PROFESSOR_ID).role(CohortProfessorRole.PROFESSOR).active(true).build());
        CourseSection newSection = new CourseSection(cohort, "Unidad 1", "d", 0);
        newSection.markCreatedBy(PROFESSOR_ID);
        newSection.setVisible(true);
        section = sectionRepository.saveAndFlush(newSection);
    }

    @Test
    void aPdfIsAnnouncedReadableAndIndexedByTheTutor() throws Exception {
        String expectedRequestId = "req-mat-12345";
        String expectedTraceparent = "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01";
        byte[] pdf = bytes(70_000, 1);
        UUID materialId = publishPdf("apunte.pdf", pdf, section, expectedRequestId, expectedTraceparent);

        Seen seen;
        try (TopicReader courses = new TopicReader(COURSE_TOPIC)) {
            seen = courses.waitFor("the announcement", eventOf(PUBLISHED, materialId));
        }

        assertThat(seen.headers().lastHeader("eventId")).isNotNull();
        assertThat(new String(seen.headers().lastHeader("eventType").value(), StandardCharsets.UTF_8)).isEqualTo(PUBLISHED);
        assertThat(new String(seen.headers().lastHeader("X-Request-Id").value(), StandardCharsets.UTF_8)).isEqualTo(expectedRequestId);
        assertThat(new String(seen.headers().lastHeader("traceparent").value(), StandardCharsets.UTF_8)).isEqualTo(expectedTraceparent);

        assertThat(seen.key()).isEqualTo(cohort.getId().toString());
        JsonNode event = seen.event();
        assertThat(event.get("producer").asText()).isEqualTo("tema-02-cursos-matricula");
        assertThat(event.get("event_version").asInt()).isEqualTo(1);
        assertThat(event.has("eventType")).isFalse();
        JsonNode payload = event.get("payload");
        assertThat(payload.get("material_id").asText()).isEqualTo(materialId.toString());
        assertThat(payload.get("course_cohort_id").asText()).isEqualTo(cohort.getId().toString());
        assertThat(payload.get("course_section_id").asText()).isEqualTo(section.getId().toString());
        assertThat(payload.get("unit").asText()).isEqualTo("Unidad 1");
        assertThat(payload.get("topic").asText()).isEqualTo("Apunte");
        assertThat(payload.get("media_type").asText()).isEqualTo("application/pdf");
        assertThat(payload.get("size_bytes").asLong()).isEqualTo(pdf.length);
        assertThat(payload.get("object").get("bucket").asText()).isEqualTo(BUCKET);

        // What llm-service does with the event: download from the URL and check the hash.
        HttpResponse<byte[]> downloaded = http.send(HttpRequest.newBuilder(
                URI.create(payload.get("object").get("uri").asText())).build(),
                HttpResponse.BodyHandlers.ofByteArray());
        assertThat(downloaded.statusCode()).isEqualTo(200);
        assertThat(downloaded.body()).isEqualTo(pdf);
        String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(downloaded.body()));
        assertThat(payload.get("content_hash").get("algorithm").asText()).isEqualTo("SHA-256");
        assertThat(payload.get("content_hash").get("value").asText()).isEqualTo(hash);

        assertThat(contentRepository.findById(materialId).orElseThrow().getIndexingStatus())
                .isEqualTo(MaterialIndexingStatus.PENDING);

        sendFromTheTutor("MATERIAL_INDEXED",
                "{\"material_id\":\"" + materialId + "\",\"version\":1,\"chunk_count\":42}");

        await("the content to be marked INDEXED", () -> contentRepository.findById(materialId)
                .map(c -> c.getIndexingStatus() == MaterialIndexingStatus.INDEXED).orElse(false));
        client().perform(get(CONTENTS + cohort.getId() + "/contents")
                        .param("course_section_id", section.getId().toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].indexing_status").value("INDEXED"));
    }

    @Test
    void aFailureOfTheTutorKeepsItsReasonAndDeletingTheFileRetiresIt() throws Exception {
        UUID materialId = publishPdf("otro.pdf", bytes(2_000, 2), null);

        sendFromTheTutor("MATERIAL_INDEXING_FAILED", "{\"material_id\":\"" + materialId
                + "\",\"version\":1,\"failure_reason\":\"HASH_MISMATCH\"}");

        await("the content to be marked FAILED", () -> contentRepository.findById(materialId)
                .map(c -> c.getIndexingStatus() == MaterialIndexingStatus.FAILED).orElse(false));
        CourseContent failed = contentRepository.findById(materialId).orElseThrow();
        assertThat(failed.getIndexingFailureReason()).isEqualTo("HASH_MISMATCH");

        String key = failed.getObjectKey();
        String deleteRequestId = "req-retire-9999";
        String deleteTraceparent = "00-11111111111111111111111111111111-2222222222222222-01";
        client().perform(delete("/api/course/course-contents/" + materialId)
                        .header("X-Request-Id", deleteRequestId)
                        .header("traceparent", deleteTraceparent))
                .andExpect(status().isNoContent());

        try (TopicReader courses = new TopicReader(COURSE_TOPIC)) {
            Seen retired = courses.waitFor("the retirement", eventOf("COURSE_MATERIAL_RETIRED", materialId));
            assertThat(retired.key()).isEqualTo(cohort.getId().toString());
            assertThat(new String(retired.headers().lastHeader("X-Request-Id").value(), StandardCharsets.UTF_8))
                    .isEqualTo(deleteRequestId);
            assertThat(new String(retired.headers().lastHeader("traceparent").value(), StandardCharsets.UTF_8))
                    .isEqualTo(deleteTraceparent);
            JsonNode payload = retired.event().get("payload");
            assertThat(payload.get("version").asInt()).isEqualTo(1);
            assertThat(payload.get("course_cohort_id").asText()).isEqualTo(cohort.getId().toString());
            assertThat(payload.get("retired_by").asText()).isEqualTo(PROFESSOR_ID.toString());
        }
        assertThat(storage.head(key)).isEmpty();
    }

    @Test
    void aLinkIsAnnouncedWithItsUrlAndRetiredWhenDeleted() throws Exception {
        String created = client().perform(post(CONTENTS + cohort.getId() + "/contents")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"LINK\",\"title\":\"Guia\",\"external_url\":\"https://example.com/g\"}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        UUID linkId = UUID.fromString(json.readTree(created).get("content").get("id").asText());

        try (TopicReader courses = new TopicReader(COURSE_TOPIC)) {
            Seen seen = courses.waitFor("the announcement", eventOf(PUBLISHED, linkId));
            assertThat(seen.key()).isEqualTo(cohort.getId().toString());
            JsonNode payload = seen.event().get("payload");
            assertThat(payload.get("source_type").asText()).isEqualTo("LINK");
            assertThat(payload.get("url").asText()).isEqualTo("https://example.com/g");
            assertThat(payload.has("object")).isFalse();
            assertThat(payload.has("content_hash")).isFalse();
        }
        assertThat(contentRepository.findById(linkId).orElseThrow().getIndexingStatus())
                .isEqualTo(MaterialIndexingStatus.PENDING);

        sendFromTheTutor("MATERIAL_INDEXED",
                "{\"material_id\":\"" + linkId + "\",\"version\":1,\"chunk_count\":3}");
        await("the link to be marked INDEXED", () -> contentRepository.findById(linkId)
                .map(c -> c.getIndexingStatus() == MaterialIndexingStatus.INDEXED).orElse(false));

        client().perform(delete("/api/course/course-contents/" + linkId)).andExpect(status().isNoContent());
        try (TopicReader courses = new TopicReader(COURSE_TOPIC)) {
            courses.waitFor("the retirement", eventOf("COURSE_MATERIAL_RETIRED", linkId));
        }
    }

    // ---------------------------------------------------------------- the user's side

    // Asks for the URL, uploads the bytes to Garage and confirms: the three steps of the front.
    private UUID publishPdf(String fileName, byte[] pdf, CourseSection inSection) throws Exception {
        return publishPdf(fileName, pdf, inSection, null, null);
    }

    private UUID publishPdf(String fileName, byte[] pdf, CourseSection inSection,
                            String requestId, String traceparent) throws Exception {
        String sectionField = inSection == null ? "" : ",\"course_section_id\":\"" + inSection.getId() + "\"";
        String created = client().perform(post(CONTENTS + cohort.getId() + "/contents")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"FILE\",\"title\":\"Apunte\",\"file_name\":\"" + fileName
                                + "\",\"content_type\":\"application/pdf\",\"size\":" + pdf.length + sectionField + "}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        JsonNode body = json.readTree(created);
        UUID id = UUID.fromString(body.get("content").get("id").asText());

        HttpResponse<String> upload = http.send(HttpRequest.newBuilder(
                        URI.create(body.get("upload").get("upload_url").asText()))
                .header("Content-Type", body.get("upload").get("content_type").asText())
                .PUT(HttpRequest.BodyPublishers.ofByteArray(pdf)).build(), HttpResponse.BodyHandlers.ofString());
        assertThat(upload.statusCode()).isEqualTo(200);

        var confirmRequest = post("/api/course/course-contents/" + id + "/confirm");
        if (requestId != null) {
            confirmRequest.header("X-Request-Id", requestId);
        }
        if (traceparent != null) {
            confirmRequest.header("traceparent", traceparent);
        }
        client().perform(confirmRequest)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("READY"))
                .andExpect(jsonPath("$.indexing_status").value("PENDING"));
        return id;
    }

    // RequestLogFilter leaves the correlation ids in the MDC, where the async dispatchers read them.
    private MockMvc client() {
        return MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .addFilters(requestLogFilter)
                .apply(springSecurity())
                .defaultRequest(get("/")
                        .header("X-Principal-Type", "user")
                        .header("X-User-Id", PROFESSOR_ID.toString())
                        .header("X-User-Roles", "PROFESSOR"))
                .build();
    }

    // ---------------------------------------------------------------- Kafka

    // A message as llm-service would receive it: its key, its envelope and its headers.
    private record Seen(String key, JsonNode event, Headers headers) {
    }

    // Reads a topic from the beginning with its own consumer group, like a new consumer would.
    private final class TopicReader implements AutoCloseable {

        private final KafkaConsumer<String, String> consumer;

        private final List<Seen> seen = new ArrayList<>();

        TopicReader(String topic) {
            Map<String, Object> config = Map.of(
                    ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrap,
                    ConsumerConfig.GROUP_ID_CONFIG, "test-" + UUID.randomUUID(),
                    ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest",
                    ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class,
                    ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
            consumer = new KafkaConsumer<>(config);
            consumer.subscribe(List.of(topic));
        }

        // Keeps reading until a message matches, or fails once the patience runs out.
        Seen waitFor(String what, Predicate<Seen> matches) {
            long deadline = System.nanoTime() + EVENT_TIMEOUT.toNanos();
            int checked = 0;
            while (System.nanoTime() < deadline) {
                for (; checked < seen.size(); checked++) {
                    if (matches.test(seen.get(checked))) {
                        return seen.get(checked);
                    }
                }
                poll();
            }
            throw new AssertionError("Timed out waiting for " + what);
        }

        // What arrived in the next few seconds: for checking that something did NOT happen.
        List<Seen> drain() {
            long deadline = System.nanoTime() + NO_EVENT_WINDOW.toNanos();
            while (System.nanoTime() < deadline) {
                poll();
            }
            return seen;
        }

        private void poll() {
            for (ConsumerRecord<String, String> record : consumer.poll(POLL_INTERVAL)) {
                seen.add(new Seen(record.key(), parse(record.value()), record.headers()));
            }
        }

        @Override
        public void close() {
            consumer.close();
        }
    }

    private Predicate<Seen> eventOf(String type, UUID materialId) {
        return seen -> type.equals(seen.event().get("event_type").asText())
                && materialId.toString().equals(seen.event().get("payload").get("material_id").asText());
    }

    private void sendFromTheTutor(String type, String payload) throws Exception {
        String envelope = "{\"event_id\":\"" + UUID.randomUUID() + "\",\"event_type\":\"" + type
                + "\",\"event_version\":1,\"timestamp\":\"2026-10-11T12:00:00Z\","
                + "\"producer\":\"tema-07-llm-service\",\"payload\":" + payload + "}";
        tutorProducer.send(new ProducerRecord<>(LLM_TOPIC, UUID.randomUUID().toString(), envelope)).get();
    }

    private static Map<String, Object> producerConfig() {
        return Map.of(
                ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrap,
                ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class,
                ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
    }

    private JsonNode parse(String value) {
        try {
            return json.readTree(value);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void await(String what, BooleanSupplier condition) {
        long deadline = System.nanoTime() + INDEXING_TIMEOUT.toNanos();
        while (System.nanoTime() < deadline) {
            if (condition.getAsBoolean()) {
                return;
            }
            try {
                Thread.sleep(POLL_INTERVAL.toMillis());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(e);
            }
        }
        throw new AssertionError("Timed out waiting for " + what);
    }

    // ---------------------------------------------------------------- containers

    private static void startKafka() throws Exception {
        int port;
        try (ServerSocket socket = new ServerSocket(0)) {
            port = socket.getLocalPort();
        }
        bootstrap = "localhost:" + port;
        kafka = new GenericContainer<>(KAFKA_IMAGE)
                .withEnv("KAFKA_NODE_ID", "1")
                .withEnv("KAFKA_PROCESS_ROLES", "broker,controller")
                .withEnv("KAFKA_LISTENERS", "PLAINTEXT://:9092,CONTROLLER://:9093")
                .withEnv("KAFKA_ADVERTISED_LISTENERS", "PLAINTEXT://" + bootstrap)
                .withEnv("KAFKA_CONTROLLER_LISTENER_NAMES", "CONTROLLER")
                .withEnv("KAFKA_LISTENER_SECURITY_PROTOCOL_MAP", "CONTROLLER:PLAINTEXT,PLAINTEXT:PLAINTEXT")
                .withEnv("KAFKA_CONTROLLER_QUORUM_VOTERS", "1@localhost:9093")
                .withEnv("KAFKA_INTER_BROKER_LISTENER_NAME", "PLAINTEXT")
                .withEnv("KAFKA_OFFSETS_TOPIC_REPLICATION_FACTOR", "1")
                .withEnv("KAFKA_TRANSACTION_STATE_LOG_REPLICATION_FACTOR", "1")
                .withEnv("KAFKA_TRANSACTION_STATE_LOG_MIN_ISR", "1")
                .withEnv("KAFKA_GROUP_INITIAL_REBALANCE_DELAY_MS", "0")
                .withExposedPorts(9092)
                .withCreateContainerCmdModifier(cmd -> cmd.getHostConfig().withPortBindings(
                        new PortBinding(Ports.Binding.bindPort(port), new ExposedPort(9092))))
                .waitingFor(Wait.forLogMessage(".*Kafka Server started.*", 1)
                        .withStartupTimeout(Duration.ofSeconds(60)));
        kafka.start();
        createTopics();
    }

    // The broker accepts connections before every partition is ready; create the flow's topics
    // deterministically instead of relying on auto-creation during the first async send.
    private static void createTopics() throws Exception {
        Map<String, Object> config = Map.of(
                AdminClientConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrap);
        try (AdminClient admin = AdminClient.create(config)) {
            admin.createTopics(List.of(
                    new NewTopic(COURSE_TOPIC, 1, (short) 1),
                    new NewTopic(LLM_TOPIC, 1, (short) 1))).all().get(30, TimeUnit.SECONDS);
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
            while (System.nanoTime() < deadline) {
                if (admin.listTopics().names().get().containsAll(List.of(COURSE_TOPIC, LLM_TOPIC))) {
                    return;
                }
                Thread.sleep(200);
            }
            throw new IllegalStateException("Kafka did not report the pre-created topics");
        }
    }

    private static void startGarage() throws IOException, InterruptedException {
        garage = new GenericContainer<>(GARAGE_IMAGE)
                .withExposedPorts(3900)
                .withEnv("GARAGE_RPC_SECRET",
                        "7c73e7304a117d6d3a2419d559f293929866a8c8d5d9d76887e02410aabad8a5")
                .withEnv("GARAGE_ADMIN_TOKEN", "test-admin-token")
                .withEnv("GARAGE_METRICS_TOKEN", "test-metrics-token")
                .withCopyToContainer(Transferable.of(GARAGE_CONFIG), "/etc/garage.toml")
                .waitingFor(Wait.forListeningPort());
        garage.start();
        garageEndpoint = "http://" + garage.getHost() + ":" + garage.getMappedPort(3900);
        String nodeId = null;
        long deadline = System.nanoTime() + Duration.ofSeconds(10).toNanos();
        while (nodeId == null && System.nanoTime() < deadline) {
            ExecResult out = garage.execInContainer("/garage", "node", "id", "-q");
            if (out.getExitCode() == 0 && out.getStdout().contains("@")) {
                nodeId = out.getStdout().trim().split("@")[0];
            } else {
                Thread.sleep(POLL_INTERVAL.toMillis());
            }
        }
        if (nodeId == null) {
            throw new IllegalStateException("Garage did not report its node id");
        }
        awaitRpcReady();
        garageCommand("layout", "assign", "-z", "tpi", "-c", "1G", nodeId);
        garageCommand("layout", "apply", "--version", "1");
        garageCommand("bucket", "create", BUCKET);
        String key = garageCommand("key", "create", "course-service");
        garageCommand("bucket", "allow", "--read", "--write", BUCKET, "--key", "course-service");
        accessKey = field(key, "Key ID:");
        secretKey = field(key, "Secret key:");
    }

    // The node id is read locally; status proves the RPC server actually answers.
    private static void awaitRpcReady() throws IOException, InterruptedException {
        boolean ready = false;
        for (int attempt = 0; !ready && attempt < RPC_READY_ATTEMPTS; attempt++) {
            ready = garage.execInContainer("/garage", "status").getExitCode() == 0;
            if (!ready) {
                Thread.sleep(1000);
            }
        }
        if (!ready) {
            throw new IllegalStateException("Garage RPC was not ready");
        }
    }

    private static String garageCommand(String... args) throws IOException, InterruptedException {
        String[] command = new String[args.length + 1];
        command[0] = "/garage";
        System.arraycopy(args, 0, command, 1, args.length);
        ExecResult result = garage.execInContainer(command);
        if (result.getExitCode() != 0) {
            throw new IllegalStateException("garage " + String.join(" ", args) + " failed: " + result.getStderr());
        }
        return result.getStdout();
    }

    private static String field(String output, String label) {
        for (String line : output.split("\\R")) {
            if (line.trim().startsWith(label)) {
                return line.substring(line.indexOf(':') + 1).trim();
            }
        }
        throw new IllegalStateException("Garage output has no '" + label + "'");
    }

    private static byte[] bytes(int size, long seed) {
        byte[] data = new byte[size];
        new Random(seed).nextBytes(data);
        return data;
    }
}
