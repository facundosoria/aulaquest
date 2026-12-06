package ar.edu.utn.frc.tup.p4.support;

import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.ChallengeTypeEntity;
import ar.edu.utn.frc.tup.p4.entities.LanguageEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.entities.ProfileEntity;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.ChallengeTypeJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.LanguageJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.ProfileJpaRepository;

import org.springframework.context.ApplicationContext;

import java.time.Instant;
import java.util.UUID;

/**
 * Creates, straight in the repositories, the chain of rows an attempt needs
 * (language, technical profile, challenge type, challenge). Every call uses
 * fresh ids, so tests sharing a database never collide.
 */
public class AttemptFixture {

    /** Organization used by legacy test resources backfilled by V84. */
    private static final UUID TEST_ORGANIZATION_ID = UUID.fromString("7e570000-0000-4000-8000-000000000001");

    private static final int SUFFIX_LENGTH = 8;

    /** Id of the shared JAVA language row, the same one production resolves for JAVA challenges. */
    private static final String JAVA_LANGUAGE_ID = "java";

    private final LanguageJpaRepository languageRepository;

    private final ProfileJpaRepository profileRepository;

    private final ChallengeTypeJpaRepository challengeTypeRepository;

    private final PracticalChallengeJpaRepository challengeRepository;

    private final AttemptJpaRepository attemptRepository;

    public AttemptFixture(ApplicationContext context) {
        this(context.getBean(LanguageJpaRepository.class), context.getBean(ProfileJpaRepository.class),
                context.getBean(ChallengeTypeJpaRepository.class),
                context.getBean(PracticalChallengeJpaRepository.class), context.getBean(AttemptJpaRepository.class));
    }

    public AttemptFixture(LanguageJpaRepository languageRepository, ProfileJpaRepository profileRepository,
            ChallengeTypeJpaRepository challengeTypeRepository, PracticalChallengeJpaRepository challengeRepository,
            AttemptJpaRepository attemptRepository) {
        this.languageRepository = languageRepository;
        this.profileRepository = profileRepository;
        this.challengeTypeRepository = challengeTypeRepository;
        this.challengeRepository = challengeRepository;
        this.attemptRepository = attemptRepository;
    }

    /**
     * Saves an attempt of a student on a brand new challenge.
     * @param studentId the student who owns the attempt
     * @return the saved attempt
     */
    public AttemptEntity createAttempt(String studentId) {
        return createAttempt(studentId, null);
    }

    /**
     * Saves an attempt with an optional tutor conversation id.
     * @param studentId the student who owns the attempt
     * @param llmConversationId the tutor session, or null when not initialized
     * @return the saved attempt
     */
    public AttemptEntity createAttempt(String studentId, String llmConversationId) {
        return createAttempt(studentId, llmConversationId, null);
    }

    /**
     * Saves an attempt on a challenge that has a creator, so the checks that only
     * the creator passes can be exercised on their positive side.
     * @param studentId the student who owns the attempt
     * @param creatorId the professor who created the challenge
     * @return the saved attempt
     */
    public AttemptEntity createAttemptOnChallengeOf(String studentId, String creatorId) {
        return createAttempt(studentId, null, creatorId);
    }

    /**
     * Saves an attempt with explicit LLM permission.
     * @param studentId the student who owns the attempt
     * @param llmAllowed whether LLM assistance is allowed
     * @return the saved attempt
     */
    public AttemptEntity createAttemptWithLlmAllowed(String studentId, boolean llmAllowed) {
        return createAttempt(studentId, null, null, llmAllowed);
    }

    private AttemptEntity createAttempt(String studentId, String llmConversationId, String creatorId) {
        return createAttempt(studentId, llmConversationId, creatorId, true);
    }

    /**
     * Saves an attempt whose challenge type id ends with the given catalog suffix, so the catalog resolves the
     * type of the challenge.
     * @param studentId the student who owns the attempt
     * @param typeIdSuffix suffix appended to the generated type id, for example {@code -bug-fixing-v1}
     * @return the saved attempt
     */
    public AttemptEntity createAttemptOfType(String studentId, String typeIdSuffix) {
        return createAttempt(studentId, null, null, true, typeIdSuffix);
    }

    private AttemptEntity createAttempt(String studentId, String llmConversationId, String creatorId,
            boolean llmAllowed) {
        return createAttempt(studentId, llmConversationId, creatorId, llmAllowed, "");
    }

    private AttemptEntity createAttempt(String studentId, String llmConversationId, String creatorId,
            boolean llmAllowed, String typeIdSuffix) {
        String suffix = UUID.randomUUID().toString().substring(0, SUFFIX_LENGTH);
        LanguageEntity language = languageRepository.findById(JAVA_LANGUAGE_ID)
                .orElseGet(() -> languageRepository.save(LanguageEntity.builder()
                        .id(JAVA_LANGUAGE_ID)
                        .name(ProgrammingLanguage.JAVA.name())
                        .build()));
        ProfileEntity profile = profileRepository.save(ProfileEntity.builder()
                .id("profile-" + suffix)
                .name("java-input-output")
                .language(language)
                .version(1)
                .active(true)
                .build());
        ChallengeTypeEntity challengeType = challengeTypeRepository.save(ChallengeTypeEntity.builder()
                .id("type-" + suffix + typeIdSuffix)
                .profile(profile)
                .modificationDatetime(Instant.now())
                .version(1)
                .active(true)
                .allowMultifile(true)
                .build());
        PracticalChallengeEntity challenge = challengeRepository.save(PracticalChallengeEntity.builder()
                .id(UUID.randomUUID().toString())
                .organizationId(TEST_ORGANIZATION_ID)
                .challengeId("challenge-" + suffix)
                .challengeType(challengeType)
                .statement("Read two numbers and print their sum.")
                .repositoryUrl("https://github.com/org/challenge")
                .versionCommitSha("abc123")
                .userCreatorId(creatorId)
                .creationDatetime(Instant.now())
                .version(1)
                .build());
        return attemptRepository.save(AttemptEntity.builder()
                .id(UUID.randomUUID().toString())
                .organizationId(TEST_ORGANIZATION_ID)
                .practicalChallenge(challenge)
                .repositoryUrl("https://github.com/org/attempt")
                .authorLogin(studentId)
                .authorEmail(studentId + "@example.edu")
                .studentLegajo("12345678")
                .creationDatetime(Instant.now())
                .studentId(studentId)
                .courseCohortId(UUID.randomUUID().toString())
                .llmConversationId(llmConversationId)
                .llmAllowed(llmAllowed)
                .build());
    }

    public AttemptEntity createAttemptWithDeadlineSentinel(String studentId) {
        AttemptEntity attempt = createAttempt(studentId);
        return attempt;
    }
}
