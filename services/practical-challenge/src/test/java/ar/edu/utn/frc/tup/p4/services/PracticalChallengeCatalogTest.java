package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKind;
import ar.edu.utn.frc.tup.p4.entities.ChallengeTypeEntity;
import ar.edu.utn.frc.tup.p4.entities.LanguageEntity;
import ar.edu.utn.frc.tup.p4.entities.ProfileEntity;
import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.exceptions.FrontendKindException;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.repositories.ChallengeTypeJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.LanguageJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.ProfileJpaRepository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Unit tests of the catalog resolver that lazily materializes the language,
 * profile and challenge type rows of a (type, language) pair.
 */
class PracticalChallengeCatalogTest {

    private static final String LANGUAGE_CODE = "java";
    private static final String PROFILE_ID = "java-io-v1";

    private LanguageJpaRepository languageRepository;
    private ProfileJpaRepository profileRepository;
    private ChallengeTypeJpaRepository challengeTypeRepository;
    private PracticalChallengeCatalog catalog;

    @BeforeEach
    void setUp() {
        languageRepository = mock(LanguageJpaRepository.class);
        profileRepository = mock(ProfileJpaRepository.class);
        challengeTypeRepository = mock(ChallengeTypeJpaRepository.class);
        catalog = new PracticalChallengeCatalog(languageRepository, profileRepository, challengeTypeRepository);
    }

    @Test
    void createsTheWholeCatalogOnFirstUse() {
        stubEmptyCatalog();
        stubSaves();

        ChallengeTypeEntity resolved = catalog.resolveType(
                ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS, ProgrammingLanguage.JAVA);

        assertThat(resolved.getId()).isEqualTo("java-algorithms-auto-tests-v1");
        assertThat(resolved.getProfile().getId()).isEqualTo(PROFILE_ID);
        assertThat(resolved.getProfile().getName()).isEqualTo("java-input-output");
        assertThat(resolved.getProfile().getLanguage().getId()).isEqualTo(LANGUAGE_CODE);
        assertThat(resolved.getProfile().getLanguage().getName()).isEqualTo("JAVA");
        assertThat(resolved.getProfile().getVersion()).isEqualTo(1);
        assertThat(resolved.getProfile().isActive()).isTrue();
        assertThat(resolved.getVersion()).isEqualTo(1);
        assertThat(resolved.isActive()).isTrue();
        assertThat(resolved.isAllowMultifile()).isTrue();
        assertThat(resolved.getModificationDatetime()).isNotNull();
    }

    @Test
    void everyComposedChallengeTypeIdFitsItsColumn() throws NoSuchFieldException {
        int columnLength = ChallengeTypeEntity.class.getDeclaredField("id")
                .getAnnotation(jakarta.persistence.Column.class).length();
        stubEmptyCatalog();
        stubSaves();

        for (ChallengeType type : ChallengeType.values()) {
            for (FrontendKind frontendKind : FrontendKind.values()) {
                if (PracticalChallengeCatalog.frontendProblem(type, frontendKind).isPresent()) {
                    continue;
                }
                String id = catalog.resolveType(type, ProgrammingLanguage.JAVA, frontendKind).getId();
                assertThat(id.length()).as(id).isLessThanOrEqualTo(columnLength);
            }
        }
    }

    @Test
    void refactoringAndTheCodeInlineTypesTakeNoFrontend() {
        for (ChallengeType type : List.of(ChallengeType.REFACTORING, ChallengeType.BUG_HUNTING,
                ChallengeType.CODE_COMPLETION)) {
            assertThat(PracticalChallengeCatalog.frontendProblem(type, FrontendKind.NONE)).isEmpty();
            assertThat(PracticalChallengeCatalog.frontendProblem(type, null)).isEmpty();
            assertThatThrownBy(() -> PracticalChallengeCatalog.requireFrontendAccepted(type, FrontendKind.ANGULAR))
                    .isInstanceOfSatisfying(FrontendKindException.class, failure -> assertThat(failure.code())
                            .isEqualTo(PracticalErrorCode.FRONTEND_KIND_NOT_SUPPORTED));
        }
        assertThat(PracticalChallengeCatalog.frontendProblem(ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS,
                FrontendKind.ANGULAR)).isEmpty();
        assertThat(PracticalChallengeCatalog.frontendProblem(null, FrontendKind.ANGULAR)).isEmpty();
    }

    @Test
    void persistsEveryMissingRow() {
        stubEmptyCatalog();
        stubSaves();

        catalog.resolveType(ChallengeType.BUG_HUNTING, ProgrammingLanguage.JAVA);

        verify(languageRepository).save(any(LanguageEntity.class));
        verify(profileRepository).save(any(ProfileEntity.class));
        verify(challengeTypeRepository).save(any(ChallengeTypeEntity.class));
    }

    @Test
    void reusesExistingCatalogRowsWithoutWriting() {
        ChallengeTypeEntity existing = catalogRow(ChallengeType.REFACTORING);
        when(languageRepository.findById(LANGUAGE_CODE)).thenReturn(Optional.of(existing.getProfile().getLanguage()));
        when(profileRepository.findById(PROFILE_ID)).thenReturn(Optional.of(existing.getProfile()));
        when(challengeTypeRepository.findById("java-refactoring-v1")).thenReturn(Optional.of(existing));

        ChallengeTypeEntity resolved = catalog.resolveType(ChallengeType.REFACTORING, ProgrammingLanguage.JAVA);

        assertThat(resolved).isSameAs(existing);
        verify(languageRepository, never()).save(any(LanguageEntity.class));
        verify(profileRepository, never()).save(any(ProfileEntity.class));
        verify(challengeTypeRepository, never()).save(any(ChallengeTypeEntity.class));
    }

    @Test
    void databaseOnlyFrontendRequiresBindingsForEveryCreatableJavaType() {
        when(challengeTypeRepository.findById(anyString())).thenAnswer(invocation -> {
            String id = invocation.getArgument(0);
            if (id.equals("java-bug-fixing-angular-v1")) {
                return Optional.empty();
            }
            return Optional.of(ChallengeTypeEntity.builder().id(id)
                    .frontendKind(FrontendKind.ANGULAR)
                    .templateRepositoryUrl("org/java-angular")
                    .build());
        });

        assertThat(catalog.hasBoundJavaFrontendTemplates(FrontendKind.ANGULAR)).isFalse();

        when(challengeTypeRepository.findById("java-bug-fixing-angular-v1"))
                .thenReturn(Optional.of(ChallengeTypeEntity.builder()
                        .id("java-bug-fixing-angular-v1")
                        .frontendKind(FrontendKind.ANGULAR)
                        .templateRepositoryUrl("org/java-angular")
                        .build()));

        assertThat(catalog.hasBoundJavaFrontendTemplates(FrontendKind.ANGULAR)).isTrue();
        verify(challengeTypeRepository, never()).save(any(ChallengeTypeEntity.class));
    }

    @Test
    void vpcrInlineTypeDoesNotRequirePersistedFrontendTemplates() {
        when(challengeTypeRepository.findById(anyString())).thenAnswer(invocation -> {
            String id = invocation.getArgument(0);
            if (id.equals("java-virtual-code-review-angular-v1")) {
                return Optional.empty();
            }
            return Optional.of(ChallengeTypeEntity.builder().id(id)
                    .frontendKind(FrontendKind.ANGULAR)
                    .templateRepositoryUrl("org/java-angular")
                    .build());
        });

        assertThat(catalog.hasBoundJavaFrontendTemplates(FrontendKind.ANGULAR)).isTrue();
        verify(challengeTypeRepository, never()).findById("java-virtual-code-review-angular-v1");
    }

    @Test
    void vpcrInlineTypeNeverBreaksTheJavaFrontendTemplateBoundCheck() {
        when(challengeTypeRepository.findById(anyString())).thenAnswer(invocation -> {
            String id = invocation.getArgument(0);
            assertThat(id).doesNotContain("virtual-code-review");
            return Optional.of(ChallengeTypeEntity.builder().id(id)
                    .frontendKind(FrontendKind.ANGULAR)
                    .templateRepositoryUrl("org/java-angular")
                    .build());
        });

        assertThat(catalog.hasBoundJavaFrontendTemplates(FrontendKind.ANGULAR))
                .as("VIRTUAL_PEER_CODE_REVIEW is INLINE, so its missing template row cannot veto the bound check")
                .isTrue();
    }

    @Test
    void databaseOnlyFrontendRequiresBindingsForEveryCreatableCsharpTypeToo() {
        when(challengeTypeRepository.findById(anyString())).thenAnswer(invocation -> Optional
                .of(ChallengeTypeEntity.builder().id(invocation.getArgument(0))
                        .frontendKind(FrontendKind.ANGULAR)
                        .templateRepositoryUrl("org/csharp-angular")
                        .build()));

        assertThat(catalog.hasBoundFrontendTemplates(ProgrammingLanguage.CSHARP, FrontendKind.ANGULAR)).isTrue();

        when(challengeTypeRepository.findById("csharp-bug-fixing-angular-v1")).thenReturn(Optional.empty());

        assertThat(catalog.hasBoundFrontendTemplates(ProgrammingLanguage.CSHARP, FrontendKind.ANGULAR)).isFalse();
        verify(challengeTypeRepository, never()).save(any(ChallengeTypeEntity.class));
    }

    @Test
    void aLanguageThatCannotRunAFrontendNeverBindsOne() {
        assertThat(catalog.hasBoundFrontendTemplates(ProgrammingLanguage.JAVASCRIPT, FrontendKind.ANGULAR))
                .isFalse();
        assertThat(catalog.hasBoundFrontendTemplates(ProgrammingLanguage.JAVA, FrontendKind.NONE)).isFalse();
        verify(challengeTypeRepository, never()).findById(anyString());
    }

    @Test
    void derivesTypeIdsFromTheLanguageCodeAndTypeSlug() {
        stubEmptyCatalog();
        stubSaves();

        assertThat(catalog.resolveType(ChallengeType.REFACTORING, ProgrammingLanguage.JAVA).getId())
                .isEqualTo("java-refactoring-v1");
        assertThat(catalog.resolveType(ChallengeType.TIMED_HACKATHON, ProgrammingLanguage.JAVA).getId())
                .isEqualTo("java-timed-hackathon-v1");
        assertThat(catalog.resolveType(
                ChallengeType.ARCHITECTURE_AND_MICROSERVICES_MODELING, ProgrammingLanguage.JAVA).getId())
                .isEqualTo("java-architecture-modeling-v1");
        assertThat(catalog.resolveType(ChallengeType.CODE_COMPLETION, ProgrammingLanguage.JAVA).getId())
                .isEqualTo("java-code-completion-v1");
        assertThat(catalog.resolveType(ChallengeType.VIRTUAL_PEER_CODE_REVIEW, ProgrammingLanguage.JAVA).getId())
                .isEqualTo("java-virtual-code-review-v1");
        assertThat(catalog.resolveType(ChallengeType.SOKOBAN_CODE_GATES, ProgrammingLanguage.JAVA).getId())
                .isEqualTo("java-sokoban-code-gates-v1");
    }

    @Test
    void includesTheFrontendInTheCatalogIdentityWithoutChangingNoneRows() {
        stubEmptyCatalog();
        stubSaves();

        ChallengeTypeEntity angular = catalog.resolveType(
                ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS, ProgrammingLanguage.JAVA, FrontendKind.ANGULAR);
        ChallengeTypeEntity none = catalog.resolveType(
                ChallengeType.REFACTORING, ProgrammingLanguage.JAVA, FrontendKind.NONE);

        assertThat(angular.getId()).isEqualTo("java-algorithms-auto-tests-angular-v1");
        assertThat(angular.getFrontendKind()).isEqualTo(FrontendKind.ANGULAR);
        assertThat(none.getId()).isEqualTo("java-refactoring-v1");
        assertThat(none.getFrontendKind()).isEqualTo(FrontendKind.NONE);
    }

    @Test
    void acceptsAFrontendForACsharpBackendOnTheSameTermsAsJava() {
        stubEmptyCatalog();
        stubSaves();

        ChallengeTypeEntity angular = catalog.resolveType(
                ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS, ProgrammingLanguage.CSHARP, FrontendKind.ANGULAR);

        assertThat(angular.getId()).isEqualTo("csharp-algorithms-auto-tests-angular-v1");
        assertThat(angular.getFrontendKind()).isEqualTo(FrontendKind.ANGULAR);
        assertThat(angular.getProfile().getLanguage().getId()).isEqualTo("csharp");
    }

    @Test
    void rejectsAFrontendForALanguageThatCannotRunOne() {
        assertThatThrownBy(() -> catalog.resolveType(
                ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS, ProgrammingLanguage.TYPESCRIPT, FrontendKind.ANGULAR))
                .isInstanceOfSatisfying(FrontendKindException.class,
                        exception -> assertThat(exception.code())
                                .isEqualTo(PracticalErrorCode.FRONTEND_KIND_REQUIRES_JAVA))
                .hasMessageContaining("Java or C#")
                .hasMessageNotContaining("requires language JAVA");
    }

    @Test
    void onlyTheBackendLanguagesWhoseRuntimeServesAFrontendAcceptOne() {
        assertThat(PracticalChallengeCatalog.supportsFrontend(ProgrammingLanguage.JAVA)).isTrue();
        assertThat(PracticalChallengeCatalog.supportsFrontend(ProgrammingLanguage.CSHARP)).isTrue();
        for (ProgrammingLanguage language : List.of(ProgrammingLanguage.JAVASCRIPT, ProgrammingLanguage.TYPESCRIPT,
                ProgrammingLanguage.SQL)) {
            assertThat(PracticalChallengeCatalog.supportsFrontend(language)).as(language.name()).isFalse();
        }
        assertThat(PracticalChallengeCatalog.supportsFrontend(null)).isFalse();
    }

    @Test
    void derivesTheTypeFromAFrontendSpecificCatalogId() {
        assertThat(PracticalChallengeCatalog.typeOfId("java-algorithms-auto-tests-angular-v1"))
                .contains(ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS);
    }

    @Test
    void resolvesTheTypeOfEveryCreatedCatalogRow() {
        stubEmptyCatalog();
        stubSaves();

        for (ChallengeType type : ChallengeType.values()) {
            ChallengeTypeEntity resolved = catalog.resolveType(type, ProgrammingLanguage.JAVA);
            assertThat(catalog.typeOf(resolved)).isEqualTo(type);
        }
    }

    @Test
    void resolvesTheTypeOfAnExistingCatalogRow() {
        ChallengeTypeEntity existing = catalogRow(ChallengeType.SOKOBAN_CODE_GATES);

        assertThat(catalog.typeOf(existing)).isEqualTo(ChallengeType.SOKOBAN_CODE_GATES);
    }

    @Test
    void rejectsRowsThatAreNotPartOfTheCatalog() {
        LanguageEntity language = LanguageEntity.builder().id(LANGUAGE_CODE).name("JAVA").build();
        ProfileEntity profile = ProfileEntity.builder()
                .id(PROFILE_ID).name("java-input-output").language(language).version(1).active(true).build();
        ChallengeTypeEntity unknown = ChallengeTypeEntity.builder()
                .id("java-unknown-type-v1").profile(profile).version(1).active(true).build();

        assertThatThrownBy(() -> catalog.typeOf(unknown))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Unknown challenge type");
    }

    @Test
    void derivesTheLanguageCodeFromTheStoredNameWithoutParsingItIntoTheEnum() {
        ChallengeTypeEntity mixedCaseName = catalogRowWithLanguageName("Java", ChallengeType.REFACTORING);

        assertThat(catalog.typeOf(mixedCaseName)).isEqualTo(ChallengeType.REFACTORING);
    }

    @Test
    void rejectsARowWhoseLanguageMatchesNoCatalogId() {
        ChallengeTypeEntity unknownLanguage = catalogRowWithLanguageName("KOTLIN", ChallengeType.REFACTORING);

        assertThatThrownBy(() -> catalog.typeOf(unknownLanguage))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Unknown challenge type");
    }

    @Test
    void rejectsARowThatCarriesNoLanguage() {
        ChallengeTypeEntity withoutLanguage = catalogRowWithLanguageName("  ", ChallengeType.REFACTORING);

        assertThatThrownBy(() -> catalog.typeOf(withoutLanguage))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("carries no language");
    }

    private ChallengeTypeEntity catalogRow(ChallengeType type) {
        LanguageEntity language = LanguageEntity.builder().id(LANGUAGE_CODE).name("JAVA").build();
        ProfileEntity profile = ProfileEntity.builder()
                .id(PROFILE_ID).name("java-input-output").language(language).version(1).active(true).build();
        return ChallengeTypeEntity.builder()
                .id(typeId(type))
                .profile(profile)
                .modificationDatetime(Instant.now())
                .version(1)
                .active(true)
                .allowMultifile(true)
                .frontendKind(FrontendKind.NONE)
                .build();
    }

    private ChallengeTypeEntity catalogRowWithLanguageName(String languageName, ChallengeType type) {
        LanguageEntity language = LanguageEntity.builder().id(LANGUAGE_CODE).name(languageName).build();
        ProfileEntity profile = ProfileEntity.builder()
                .id(PROFILE_ID).name("java-input-output").language(language).version(1).active(true).build();
        return ChallengeTypeEntity.builder()
                .id(typeId(type))
                .profile(profile)
                .modificationDatetime(Instant.now())
                .version(1)
                .active(true)
                .allowMultifile(true)
                .frontendKind(FrontendKind.NONE)
                .build();
    }

    private String typeId(ChallengeType type) {
        return switch (type) {
            case ALGORITHMS_WITH_AUTOMATIC_TESTS -> "java-algorithms-auto-tests-v1";
            case REFACTORING -> "java-refactoring-v1";
            case TIMED_HACKATHON -> "java-timed-hackathon-v1";
            case ARCHITECTURE_AND_MICROSERVICES_MODELING -> "java-architecture-modeling-v1";
            case CODE_COMPLETION -> "java-code-completion-v1";
            case BUG_HUNTING -> "java-bug-hunting-v1";
            case BUG_FIXING -> "java-bug-fixing-v1";
            case VIRTUAL_PEER_CODE_REVIEW -> "java-virtual-code-review-v1";
            case SOKOBAN_CODE_GATES -> "java-sokoban-code-gates-v1";
            case SQL_QUERY -> "sql-sql-query-v1";
        };
    }

    private void stubEmptyCatalog() {
        when(languageRepository.findById(anyString())).thenReturn(Optional.empty());
        when(profileRepository.findById(anyString())).thenReturn(Optional.empty());
        when(challengeTypeRepository.findById(anyString())).thenReturn(Optional.empty());
    }

    private void stubSaves() {
        when(languageRepository.save(any(LanguageEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        when(profileRepository.save(any(ProfileEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        when(challengeTypeRepository.save(any(ChallengeTypeEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
    }
}
