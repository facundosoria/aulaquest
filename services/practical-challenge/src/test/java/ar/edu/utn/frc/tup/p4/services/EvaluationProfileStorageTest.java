package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.engine.dimension.DimensionType;
import ar.edu.utn.frc.tup.p4.engine.profile.EvaluationProfile;
import ar.edu.utn.frc.tup.p4.entities.EvaluationProfileEntity;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationProfileJpaRepository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The seeded profiles and their resolution from the database.
 */
@DataJpaTest(properties = "spring.jpa.hibernate.ddl-auto=create-drop")
@Import({EngineProfileSeeder.class, DatabaseEvaluationProfileProvider.class, EvaluationProfileMapper.class})
class EvaluationProfileStorageTest {

    @Autowired
    private EngineProfileSeeder seeder;

    @Autowired
    private DatabaseEvaluationProfileProvider provider;

    @Autowired
    private EvaluationProfileJpaRepository profileRepository;

    @BeforeEach
    void seedsTheProfiles() {
        seeder.seed();
    }

    @Test
    void seedsTheIntroductoryProfileWithItsWeights() {
        EvaluationProfile profile = provider.findProfile("introductory").orElseThrow();

        assertEquals("java-21-sandbox", profile.getSandboxImageId());
        assertEquals(ProgrammingLanguage.JAVA, profile.getLanguage());
        assertEquals(0, BigDecimal.valueOf(50).compareTo(profile.getCorrectnessThreshold()));
        assertEquals(0, BigDecimal.valueOf(80).compareTo(profile.weightOf(DimensionType.CORRECTNESS)));
        assertEquals(0, BigDecimal.valueOf(20).compareTo(profile.weightOf(DimensionType.STYLE)));
        assertEquals(0, BigDecimal.ZERO.compareTo(profile.weightOf(DimensionType.COMPLEXITY)));
    }

    @Test
    void seedsTheAdvancedProfileEvenlySplit() {
        EvaluationProfile profile = provider.findProfile("advanced").orElseThrow();

        assertEquals(0, BigDecimal.valueOf(60).compareTo(profile.getCorrectnessThreshold()));
        for (DimensionType dimension : new DimensionType[] {DimensionType.CORRECTNESS, DimensionType.PERFORMANCE,
                DimensionType.COMPLEXITY, DimensionType.STYLE}) {
            assertEquals(0, BigDecimal.valueOf(25).compareTo(profile.weightOf(dimension)));
        }
        assertEquals(0, BigDecimal.ZERO.compareTo(profile.weightOf(DimensionType.CUSTOM_CRITERIA)));
    }

    @Test
    void seedingTwiceDoesNotDuplicateTheProfiles() {
        seeder.seed();

        // The two Java presets plus TypeScript, JavaScript, their two refactoring presets, SQL and the two C# ones, each once.
        assertEquals(9, profileRepository.count());
        assertEquals(ProgrammingLanguage.CSHARP, provider.findProfile("csharp-refactoring").orElseThrow().getLanguage());
        assertTrue(provider.findProfile("typescript-refactoring").isPresent());
        assertEquals(ProgrammingLanguage.CSHARP, provider.findProfile("csharp-correctness").orElseThrow().getLanguage());
    }

    @Test
    void doesNotResolveAnUnknownProfile() {
        assertTrue(provider.findProfile("missing").isEmpty());
    }

    @Test
    void resolvesTheNewestActiveVersionAndIgnoresInactiveOnes() {
        profileRepository.save(version("introductory", 2, true));
        profileRepository.save(version("introductory", 3, false));

        assertEquals(2, provider.findProfile("introductory").orElseThrow().getVersion());
    }

    @Test
    void theDefaultProfileIsTheIntroductoryOne() {
        assertEquals("introductory", provider.defaultProfileId());
    }

    private EvaluationProfileEntity version(String name, int version, boolean active) {
        return EvaluationProfileEntity.builder()
                .name(name)
                .version(version)
                .correctnessThreshold(50.0)
                .language(ProgrammingLanguage.JAVA)
                .sandboxImageId("java-21-sandbox")
                .active(active)
                .build();
    }
}
