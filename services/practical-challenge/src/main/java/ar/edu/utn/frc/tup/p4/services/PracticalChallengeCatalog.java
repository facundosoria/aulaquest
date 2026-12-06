package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKind;
import ar.edu.utn.frc.tup.p4.exceptions.FrontendKindException;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.entities.ChallengeTypeEntity;
import ar.edu.utn.frc.tup.p4.entities.LanguageEntity;
import ar.edu.utn.frc.tup.p4.entities.ProfileEntity;
import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.repositories.ChallengeTypeJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.LanguageJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.ProfileJpaRepository;

import lombok.RequiredArgsConstructor;

import org.hibernate.Hibernate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Arrays;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Resolves (and lazily creates when needed) the catalog of languages,
 * profiles and challenge types that practical challenges use: one
 * input/output profile per language and one challenge type per
 * (type, language) pair, with identifiers derived from the language code.
 */
@Component
@RequiredArgsConstructor
// Supresión puntual: contrato de dominio, sin cambiar la conducta.
@SuppressWarnings("PMD.CommentSize")
public class PracticalChallengeCatalog {

    /**
     * Slug of each challenge type inside the catalog identifiers.
     */
    private static final Map<ChallengeType, String> TYPE_SLUGS = Map.of(
            ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS, "algorithms-auto-tests",
            ChallengeType.REFACTORING, "refactoring",
            ChallengeType.TIMED_HACKATHON, "timed-hackathon",
            ChallengeType.ARCHITECTURE_AND_MICROSERVICES_MODELING, "architecture-modeling",
            ChallengeType.CODE_COMPLETION, "code-completion",
            ChallengeType.BUG_HUNTING, "bug-hunting",
            ChallengeType.BUG_FIXING, "bug-fixing",
            ChallengeType.VIRTUAL_PEER_CODE_REVIEW, "virtual-code-review",
            ChallengeType.SOKOBAN_CODE_GATES, "sokoban-code-gates",
            ChallengeType.SQL_QUERY, "sql-query");

    /**
     * Suffix that turns a language code into the id of its input/output
     * profile.
     */
    private static final String PROFILE_ID_SUFFIX = "-io-v1";

    /**
     * Suffix that turns a challenge type slug into the id of its version.
     */
    private static final String TYPE_ID_SUFFIX = "-v1";

    /**
     * Suffix of the descriptive name of an input/output profile.
     */
    private static final String PROFILE_NAME_SUFFIX = "-input-output";

    /**
     * Backend languages whose runtime can serve a frontend next to the challenge.
     */
    private static final Set<ProgrammingLanguage> FRONTEND_LANGUAGES =
            Set.of(ProgrammingLanguage.JAVA, ProgrammingLanguage.CSHARP);

    /**
     * Initial version number used when creating a catalog row.
     */
    private static final int INITIAL_VERSION = 1;

    /**
     * Language repository.
     */
    private final LanguageJpaRepository languageRepository;

    /**
     * Profile repository.
     */
    private final ProfileJpaRepository profileRepository;

    /**
     * Challenge type repository.
     */
    private final ChallengeTypeJpaRepository challengeTypeRepository;

    /**
     * Resolves the challenge type of a (type, language) pair, with its
     * profile and language already initialized for the caller.
     * @param type the challenge type chosen by the teacher
     * @param language the programming language chosen by the teacher
     * @return the challenge type resolved for the pair
     */
    // Public: Spring's proxy only applies @Transactional to public methods.
    @Transactional
    public ChallengeTypeEntity resolveType(ChallengeType type, ProgrammingLanguage language) {
        return resolveType(type, language, FrontendKind.NONE);
    }

    /**
     * Pure check of the frontend and language pairing; it persists nothing, so
     * callers can reject a request before any side effect. A frontend needs a
     * backend language whose runtime serves it, which today is Java or C#.
     * @param frontendKind the frontend next to the backend language, null means none
     * @param language the backend programming language
     * @throws FrontendKindException when a frontend is paired with a language that cannot run one
     */
    public static void requireFrontendSupported(FrontendKind frontendKind, ProgrammingLanguage language) {
        if (frontendKind != null && frontendKind != FrontendKind.NONE && !supportsFrontend(language)) {
            throw new FrontendKindException(PracticalErrorCode.FRONTEND_KIND_REQUIRES_JAVA,
                    "The frontend_kind '" + frontendKind.name()
                            + "' requires a backend language that runs a frontend: Java or C#");
        }
    }

    /**
     * Tells whether new challenges may pick a frontend. It is the one source of the rule, so creation and the
     * catalogs cannot disagree. It never judges a stored challenge: one that already has the kind keeps working.
     * @param frontendKind the frontend, null means none
     * @return false for {@link FrontendKind#STATIC}, which is retired for new challenges
     */
    public static boolean offersFrontend(FrontendKind frontendKind) {
        return frontendKind != FrontendKind.STATIC;
    }

    /**
     * The reason a new challenge cannot pick a frontend.
     * @param frontendKind the frontend, null means none
     * @return the reason, empty when the frontend is offered
     */
    public static Optional<String> retiredFrontendProblem(FrontendKind frontendKind) {
        return offersFrontend(frontendKind) ? Optional.empty()
                : Optional.of("The frontend_kind '" + frontendKind.name() + "' is no longer offered for new challenges");
    }

    /**
     * Pure check of {@link #retiredFrontendProblem}; it persists nothing, so creation can reject a request before
     * any side effect.
     * @param frontendKind the frontend, null means none
     * @throws FrontendKindException when the frontend is no longer offered
     */
    public static void requireFrontendOffered(FrontendKind frontendKind) {
        retiredFrontendProblem(frontendKind).ifPresent(reason -> {
            throw new FrontendKindException(PracticalErrorCode.FRONTEND_KIND_UNAVAILABLE, reason);
        });
    }

    /**
     * Tells whether a backend language has a runtime that serves a frontend next
     * to the challenge. It is the one source of the pairing rule, so creation,
     * composition and the catalogs cannot disagree.
     * @param language the backend language, may be null
     * @return true for Java and C#
     */
    public static boolean supportsFrontend(ProgrammingLanguage language) {
        return language != null && FRONTEND_LANGUAGES.contains(language);
    }

    /**
     * Tells why a challenge type cannot take a frontend. Refactoring is analysed
     * on its backend alone, and bug hunting and code completion show the student
     * one source file, so none of them has a frontend.
     * @param type the challenge type, may be null
     * @param frontendKind the frontend next to the backend language, null means none
     * @return the reason, empty when the type accepts the frontend
     */
    public static Optional<String> frontendProblem(ChallengeType type, FrontendKind frontendKind) {
        boolean noFrontend = type == ChallengeType.REFACTORING
                || ChallengeType.isCodeInline(type)
                || type == ChallengeType.VIRTUAL_PEER_CODE_REVIEW;
        return noFrontend && frontendKind != null && frontendKind != FrontendKind.NONE
                ? Optional.of("The challenge type " + type + " does not accept a frontend_kind")
                : Optional.empty();
    }

    /**
     * Pure check of {@link #frontendProblem}; it persists nothing, so creation
     * can reject a request before any side effect.
     * @param type the challenge type, may be null
     * @param frontendKind the frontend next to the backend language, null means none
     * @throws FrontendKindException when the type does not accept the frontend
     */
    public static void requireFrontendAccepted(ChallengeType type, FrontendKind frontendKind) {
        frontendProblem(type, frontendKind).ifPresent(reason -> {
            throw new FrontendKindException(PracticalErrorCode.FRONTEND_KIND_NOT_SUPPORTED, reason);
        });
    }

    /**
     * Resolves a challenge type and frontend pair. Frontends are a Java or C#
     * extension; NONE keeps the identifiers of all existing catalog rows.
     * @param type the challenge type chosen by the teacher
     * @param language the programming language chosen by the teacher
     * @param frontendKind the frontend next to the backend language
     * @return the challenge type resolved for the pair
     */
    @Transactional
    public ChallengeTypeEntity resolveType(ChallengeType type, ProgrammingLanguage language,
            FrontendKind frontendKind) {
        FrontendKind selectedFrontendKind = frontendKind == null ? FrontendKind.NONE : frontendKind;
        requireFrontendSupported(selectedFrontendKind, language);
        requireFrontendAccepted(type, selectedFrontendKind);
        String languageCode = languageCode(language);
        LanguageEntity languageEntity = languageRepository.findById(languageCode)
                .orElseGet(() -> languageRepository.save(LanguageEntity.builder()
                        .id(languageCode)
                        .name(language.name())
                        .build()));
        String profileId = languageCode + PROFILE_ID_SUFFIX;
        ProfileEntity profile = profileRepository.findById(profileId)
                .orElseGet(() -> profileRepository.save(ProfileEntity.builder()
                        .id(profileId)
                        .name(languageCode + PROFILE_NAME_SUFFIX)
                        .language(languageEntity)
                        .version(INITIAL_VERSION)
                        .active(true)
                        .build()));
        String typeId = challengeTypeId(type, languageCode, selectedFrontendKind);
        ChallengeTypeEntity challengeType = challengeTypeRepository.findById(typeId)
                .orElseGet(() -> challengeTypeRepository.save(ChallengeTypeEntity.builder()
                        .id(typeId)
                        .profile(profile)
                        .modificationDatetime(Instant.now())
                        .version(INITIAL_VERSION)
                        .active(true)
                        .allowMultifile(true)
                        .frontendKind(selectedFrontendKind)
                        .build()));
        Hibernate.initialize(challengeType.getProfile());
        Hibernate.initialize(challengeType.getProfile().getLanguage());
        return challengeType;
    }

    /**
     * Finds the challenge type row of a (type, language) pair without creating
     * it, for read-only callers that must not write to the catalog.
     * @param type the challenge type
     * @param language the programming language
     * @return the catalog row, empty when the pair was never used
     */
    @Transactional(readOnly = true)
    public Optional<ChallengeTypeEntity> findType(ChallengeType type, ProgrammingLanguage language) {
        return challengeTypeRepository.findById(challengeTypeId(type, languageCode(language)));
    }

    /**
     * Finds the row of a selected frontend without creating it.
     * @param type challenge type
     * @param language backend language
     * @param frontendKind selected frontend
     * @return the matching row, if one is already bound
     */
    @Transactional(readOnly = true)
    public Optional<ChallengeTypeEntity> findType(ChallengeType type, ProgrammingLanguage language,
            FrontendKind frontendKind) {
        requireFrontendSupported(frontendKind, language);
        FrontendKind selected = frontendKind == null ? FrontendKind.NONE : frontendKind;
        return challengeTypeRepository.findById(challengeTypeId(type, languageCode(language), selected));
    }

    /**
     * Tells whether the row of a (type, language) pair already carries a base
     * template. The row is not created.
     * @param type the challenge type
     * @param language the programming language
     * @return true when the row exists and its template repository is set
     */
    @Transactional(readOnly = true)
    public boolean hasBoundTemplate(ChallengeType type, ProgrammingLanguage language) {
        return challengeTypeRepository.findById(challengeTypeId(type, languageCode(language)))
                .map(ChallengeTypeEntity::getTemplateRepositoryUrl)
                .filter(repository -> !repository.isBlank()).isPresent();
    }

    /**
     * Tells whether every creatable Java type has a composite base template.
     * The language catalog has no selected type. Partial bindings cannot
     * make a frontend available for the whole language.
     * @param frontendKind frontend to inspect
     * @return true when every creatable Java type can use its bound template
     */
    @Transactional(readOnly = true)
    public boolean hasBoundJavaFrontendTemplates(FrontendKind frontendKind) {
        return hasBoundFrontendTemplates(ProgrammingLanguage.JAVA, frontendKind);
    }

    /**
     * Tells whether every creatable type of a language has a composite base
     * template bound to its row. A language whose runtime cannot serve a
     * frontend has none. Partial bindings cannot make a frontend available for
     * the whole language.
     * @param language backend language to inspect
     * @param frontendKind frontend to inspect
     * @return true when every creatable type of the language can use its bound template
     */
    @Transactional(readOnly = true)
    public boolean hasBoundFrontendTemplates(ProgrammingLanguage language, FrontendKind frontendKind) {
        if (!supportsFrontend(language) || frontendKind == null || frontendKind == FrontendKind.NONE) {
            return false;
        }
        return Arrays.stream(ChallengeType.values())
                .filter(type -> type.isSupported() && type != ChallengeType.SQL_QUERY
                        && type != ChallengeType.VIRTUAL_PEER_CODE_REVIEW)
                .allMatch(type -> challengeTypeRepository.findById(
                        challengeTypeId(type, languageCode(language), frontendKind))
                        .filter(row -> row.getFrontendKind() == frontendKind)
                        .map(ChallengeTypeEntity::getTemplateRepositoryUrl)
                        .filter(repository -> !repository.isBlank())
                        .isPresent());
    }

    /**
     * Resolves the domain challenge type of a catalog row, undoing the
     * identifier scheme of {@link #resolveType(ChallengeType, ProgrammingLanguage)}.
     * @param challengeType the challenge type row to resolve
     * @return the challenge type it represents
     */
    public ChallengeType typeOf(ChallengeTypeEntity challengeType) {
        String languageCode = languageCodeOf(challengeType);
        for (ChallengeType type : ChallengeType.values()) {
            FrontendKind frontendKind = challengeType.getFrontendKind() == null
                    ? FrontendKind.NONE : challengeType.getFrontendKind();
            if (challengeTypeId(type, languageCode, frontendKind).equals(challengeType.getId())) {
                return type;
            }
        }
        throw new IllegalStateException("Unknown challenge type: " + challengeType.getId());
    }

    /**
     * Language code stored in the profile of a catalog row. It is read as the
     * name the row holds, without parsing it back into the enum: a row written
     * by another version must not fail with a parse error.
     * @param challengeType the challenge type row
     * @return the stored name, lowercased
     * @throws IllegalStateException if the row carries no language
     */
    private static String languageCodeOf(ChallengeTypeEntity challengeType) {
        String name = challengeType.getProfile().getLanguage().getName();
        if (name == null || name.isBlank()) {
            throw new IllegalStateException("The challenge type carries no language: " + challengeType.getId());
        }
        return name.toLowerCase(Locale.ROOT);
    }

    /**
     * Resolves the domain challenge type from the id of its catalog row,
     * without reading the row: the id alone carries the type slug, so a lazy
     * association is never initialized.
     * @param challengeTypeId the id of the challenge type row, may be null
     * @return the challenge type it represents, empty for an unknown id
     */
    public static Optional<ChallengeType> typeOfId(String challengeTypeId) {
        if (challengeTypeId == null) {
            return Optional.empty();
        }
        return TYPE_SLUGS.entrySet().stream()
                .filter(slug -> Arrays.stream(FrontendKind.values()).anyMatch(frontendKind -> challengeTypeId.endsWith(
                                "-" + slug.getValue()
                                        + (frontendKind == FrontendKind.NONE
                                                ? "" : "-" + frontendKind.name().toLowerCase(Locale.ROOT))
                                        + TYPE_ID_SUFFIX)))
                .map(Map.Entry::getKey)
                .findFirst();
    }

    private static String languageCode(ProgrammingLanguage language) {
        return language.name().toLowerCase(Locale.ROOT);
    }

    private static String challengeTypeId(ChallengeType type, String languageCode) {
        return challengeTypeId(type, languageCode, FrontendKind.NONE);
    }

    private static String challengeTypeId(ChallengeType type, String languageCode, FrontendKind frontendKind) {
        String frontendSuffix = frontendKind == FrontendKind.NONE
                ? "" : "-" + frontendKind.name().toLowerCase(Locale.ROOT);
        return languageCode + "-" + TYPE_SLUGS.get(type) + frontendSuffix + TYPE_ID_SUFFIX;
    }
}
