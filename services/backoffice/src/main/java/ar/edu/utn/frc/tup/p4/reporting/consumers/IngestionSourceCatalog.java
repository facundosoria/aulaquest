package ar.edu.utn.frc.tup.p4.reporting.consumers;

import ar.edu.utn.frc.tup.p4.reporting.dtos.ingestion.IngestionDisabledReason;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;

/**
 * Every source the reporting consumers can ingest, with the flag that turns
 * it on (ingestion monitor). ingestion_counter only gets a row once a team
 * publishes, so without this list a disabled source would not show at all.
 *
 * <p>Built from the same properties the consumers read: a source is enabled
 * here exactly when its listener exists and stores what it reads.</p>
 */
@Component
public class IngestionSourceCatalog {

    /** Sources in the order the monitor lists them. */
    private final List<IngestionSource> knownSources;

    /** Tells the T05 records apart from T03 ones on challenges.events. */
    private final PracticeChallengeIngestor practiceChallengeIngestor;

    // Read from the Environment, with the defaults of application.properties,
    // instead of one @Value per property: a test context without them
    // describes the same catalog the application runs with.
    /**
     * Creates the catalog.
     *
     * @param practiceIngestor tells the T05 producer apart on challenges.events
     * @param environment source of the ingestion.* properties
     */
    public IngestionSourceCatalog(PracticeChallengeIngestor practiceIngestor, Environment environment) {
        this.practiceChallengeIngestor = practiceIngestor;
        String challengesTopic = environment.getProperty("ingestion.topics.challenges-events", "challenges.events");
        this.knownSources = List.of(
                new IngestionSource(CourseEventConsumer.SOURCE_TEAM,
                        environment.getProperty("ingestion.topics.courses-events", "courses.events"),
                        CourseEventConsumer.CONSUMER_NAME, null),
                new IngestionSource(ChallengeEventConsumer.SOURCE_TEAM, challengesTopic,
                        ChallengeEventConsumer.CONSUMER_NAME, null),
                new IngestionSource(PracticeChallengeIngestor.SOURCE_TEAM, challengesTopic,
                        PracticeChallengeIngestor.CONSUMER_NAME, practiceReason(
                                flag(environment, "t05"),
                                environment.getProperty("ingestion.sources.t05.event-types", ""))),
                new IngestionSource(LlmEventConsumer.SOURCE_TEAM,
                        environment.getProperty("ingestion.topics.llm-events", "llm.events"),
                        LlmEventConsumer.CONSUMER_NAME, flagReason(flag(environment, "t07"))),
                new IngestionSource(EconomyTransactionConsumer.SOURCE_TEAM,
                        environment.getProperty("ingestion.topics.accounting-events", "accounting.events"),
                        EconomyTransactionConsumer.CONSUMER_NAME, flagReason(flag(environment, "t08"))),
                new IngestionSource(RoadmapEventConsumer.SOURCE_TEAM,
                        environment.getProperty("ingestion.topics.roadmap-events", "roadmap.events"),
                        RoadmapEventConsumer.CONSUMER_NAME, flagReason(flag(environment, "t10"))));
    }

    private static boolean flag(Environment environment, String source) {
        return environment.getProperty("ingestion.sources." + source + ".enabled", Boolean.class, Boolean.FALSE);
    }

    /**
     * Every known source, enabled or not.
     *
     * @return the sources, in the order the monitor lists them
     */
    public List<IngestionSource> sources() {
        return knownSources;
    }

    /**
     * Source of a record read from a topic.
     *
     * @param topic topic the record was read from
     * @param producer producer of its envelope, null when it could not be read
     * @return the source, empty when no reporting consumer reads the topic
     */
    public Optional<IngestionSource> sourceOf(String topic, String producer) {
        boolean practice = practiceChallengeIngestor.isPracticeProducer(producer);
        return knownSources.stream()
                .filter(source -> source.topic().equals(topic))
                .filter(source -> !sharesChallengesTopic(source)
                        || PracticeChallengeIngestor.SOURCE_TEAM.equals(source.sourceTeam()) == practice)
                .findFirst();
    }

    private boolean sharesChallengesTopic(IngestionSource source) {
        return ChallengeEventConsumer.SOURCE_TEAM.equals(source.sourceTeam())
                || PracticeChallengeIngestor.SOURCE_TEAM.equals(source.sourceTeam());
    }

    // Same rule as PracticeChallengeIngestor: with no agreed type, turning the
    // flag on still stores nothing.
    private static IngestionDisabledReason practiceReason(boolean enabled, String eventTypes) {
        if (!enabled) {
            return IngestionDisabledReason.FLAG_OFF;
        }
        boolean anyType = Arrays.stream(eventTypes.split(",")).anyMatch(type -> !type.isBlank());
        return anyType ? null : IngestionDisabledReason.NO_AGREED_EVENT_TYPES;
    }

    private static IngestionDisabledReason flagReason(boolean enabled) {
        return enabled ? null : IngestionDisabledReason.FLAG_OFF;
    }
}
