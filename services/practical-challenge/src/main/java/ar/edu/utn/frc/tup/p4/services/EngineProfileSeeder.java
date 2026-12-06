package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.engine.dimension.DimensionType;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.StyleCheck;
import ar.edu.utn.frc.tup.p4.entities.EvaluationProfileEntity;
import ar.edu.utn.frc.tup.p4.entities.ProfileDimensionWeightEntity;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationProfileJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.ProfileDimensionWeightJpaRepository;

import lombok.RequiredArgsConstructor;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Seeds the development evaluation profiles when the application starts: the two
 * Java ones, {@code introductory} and {@code advanced}, and the Node presets,
 * {@code typescript-correctness} and {@code javascript-correctness}. It is
 * idempotent: a profile that already exists is left alone. It mirrors what the
 * {@code V4}, {@code V55} and {@code V57} migrations seed in prod, where this
 * class is not registered.
 */
@Component
@Profile("!prod")
@RequiredArgsConstructor
public class EngineProfileSeeder implements ApplicationRunner {

    /**
     * Name of the introductory profile.
     */
    static final String INTRODUCTORY = "introductory";

    /**
     * Name of the advanced profile.
     */
    static final String ADVANCED = "advanced";

    /**
     * Name of the TypeScript profile.
     */
    static final String TYPESCRIPT_CORRECTNESS = "typescript-correctness";

    /**
     * Name of the JavaScript profile.
     */
    static final String JAVASCRIPT_CORRECTNESS = "javascript-correctness";

    /** Name of the JavaScript refactoring preset. */
    static final String JAVASCRIPT_REFACTORING = "javascript-refactoring";

    /** Name of the TypeScript refactoring preset, which V192 seeds in prod. */
    static final String TYPESCRIPT_REFACTORING = "typescript-refactoring";

    /** Name of the C# refactoring preset, which V206 seeds in prod. */
    static final String CSHARP_REFACTORING = "csharp-refactoring";

    /**
     * Name of the correctness-only preset of SQL, which V63 seeds in prod.
     */
    static final String SQL_CORRECTNESS = "sql-correctness";

    /**
     * Version every seeded profile starts at.
     */
    private static final int FIRST_VERSION = 1;

    /**
     * Sandbox image every seeded profile runs in.
     */
    private static final String SANDBOX_IMAGE_ID = "java-21-sandbox";

    /**
     * Sandbox image the TypeScript profile runs in.
     */
    private static final String TYPESCRIPT_SANDBOX_IMAGE_ID = "node-22-sandbox";

    /**
     * Weight of the only dimension a language without static analysis has.
     */
    private static final int FULL_WEIGHT = 100;

    /**
     * Minimum correctness of the TypeScript profile.
     */
    private static final double TYPESCRIPT_THRESHOLD = 50;

    /**
     * Weight of the dimension that dominates a rubric.
     */
    private static final int MAIN_WEIGHT = 80;

    /**
     * Weight of a dimension that counts less in a rubric.
     */
    private static final int MINOR_WEIGHT = 20;

    /**
     * Weight of a dimension in the evenly split rubric.
     */
    private static final int EVEN_WEIGHT = 25;

    /** Correctness weight of the JavaScript refactoring preset. */
    private static final int REFACTORING_CORRECTNESS_WEIGHT = 40;

    /** Complexity weight of the JavaScript refactoring preset. */
    private static final int REFACTORING_COMPLEXITY_WEIGHT = 40;

    /** Style weight of the JavaScript refactoring preset. */
    private static final int REFACTORING_STYLE_WEIGHT = 20;

    /**
     * Minimum correctness of the introductory profile.
     */
    private static final double INTRODUCTORY_THRESHOLD = 50;

    /**
     * Minimum correctness of the advanced profile.
     */
    private static final double ADVANCED_THRESHOLD = 60;

    /**
     * Stored profiles.
     */
    private final EvaluationProfileJpaRepository profileRepository;

    /**
     * Stored weights of the profiles' dimensions.
     */
    private final ProfileDimensionWeightJpaRepository weightRepository;

    /**
     * {@inheritDoc}
     */
    @Override
    public void run(ApplicationArguments args) {
        seed();
    }

    /**
     * Creates the development profiles that are missing.
     */
    public void seed() {
        seedProfile(INTRODUCTORY, INTRODUCTORY_THRESHOLD, weights(MAIN_WEIGHT, 0, 0, MINOR_WEIGHT));
        seedProfile(ADVANCED, ADVANCED_THRESHOLD, weights(EVEN_WEIGHT, EVEN_WEIGHT, EVEN_WEIGHT, EVEN_WEIGHT));
        seedCorrectnessOnly(TYPESCRIPT_CORRECTNESS, ProgrammingLanguage.TYPESCRIPT);
        seedCorrectnessOnly(JAVASCRIPT_CORRECTNESS, ProgrammingLanguage.JAVASCRIPT);
        seedProfile(JAVASCRIPT_REFACTORING, TYPESCRIPT_THRESHOLD,
                weights(REFACTORING_CORRECTNESS_WEIGHT, 0, REFACTORING_COMPLEXITY_WEIGHT,
                        REFACTORING_STYLE_WEIGHT),
                ProgrammingLanguage.JAVASCRIPT, TYPESCRIPT_SANDBOX_IMAGE_ID,
                StyleCheck.toStored(StyleCheck.defaults()));
        seedProfile(TYPESCRIPT_REFACTORING, TYPESCRIPT_THRESHOLD,
                weights(REFACTORING_CORRECTNESS_WEIGHT, 0, REFACTORING_COMPLEXITY_WEIGHT,
                        REFACTORING_STYLE_WEIGHT),
                ProgrammingLanguage.TYPESCRIPT, TYPESCRIPT_SANDBOX_IMAGE_ID,
                StyleCheck.toStored(StyleCheck.defaults()));
        seedProfile("csharp-correctness", INTRODUCTORY_THRESHOLD, weights(FULL_WEIGHT, 0, 0, 0),
                ProgrammingLanguage.CSHARP, "dotnet-sdk-10-proposed", "");
        seedProfile(CSHARP_REFACTORING, INTRODUCTORY_THRESHOLD,
                weights(REFACTORING_CORRECTNESS_WEIGHT, 0, REFACTORING_COMPLEXITY_WEIGHT,
                        REFACTORING_STYLE_WEIGHT),
                ProgrammingLanguage.CSHARP, "dotnet-sdk-10-proposed", StyleCheck.toStored(StyleCheck.defaults()));
        seedProfile(SQL_CORRECTNESS, TYPESCRIPT_THRESHOLD, weights(FULL_WEIGHT, 0, 0, 0), ProgrammingLanguage.SQL,
                null, "");
    }

    /**
     * Creates a Node preset that V55 and V57 seed in prod. These languages have
     * no static analyzer, so only correctness carries weight.
     * @param name the name of the preset
     * @param language the language the preset belongs to
     */
    private void seedCorrectnessOnly(String name, ProgrammingLanguage language) {
        seedProfile(name, TYPESCRIPT_THRESHOLD, weights(FULL_WEIGHT, 0, 0, 0), language,
                TYPESCRIPT_SANDBOX_IMAGE_ID, "");
    }

    private void seedProfile(String name, double threshold, Map<DimensionType, Integer> weights) {
        seedProfile(name, threshold, weights, ProgrammingLanguage.JAVA, SANDBOX_IMAGE_ID,
                StyleCheck.toStored(StyleCheck.defaults()));
    }

    private void seedProfile(String name, double threshold, Map<DimensionType, Integer> weights,
            ProgrammingLanguage language, String sandboxImageId, String styleChecks) {
        if (profileRepository.findByNameAndVersion(name, FIRST_VERSION).isPresent()) {
            return;
        }
        EvaluationProfileEntity profile = profileRepository.save(EvaluationProfileEntity.builder()
                .name(name)
                .version(FIRST_VERSION)
                .correctnessThreshold(threshold)
                .language(language)
                .sandboxImageId(sandboxImageId)
                .styleChecks(styleChecks)
                .active(true)
                .build());
        weights.forEach((dimension, weight) -> weightRepository.save(ProfileDimensionWeightEntity.builder()
                .evaluationProfile(profile)
                .dimension(dimension.name())
                .weight(weight)
                .build()));
    }

    private Map<DimensionType, Integer> weights(int correctness, int performance, int complexity, int style) {
        Map<DimensionType, Integer> weights = new LinkedHashMap<>();
        weights.put(DimensionType.CORRECTNESS, correctness);
        weights.put(DimensionType.PERFORMANCE, performance);
        weights.put(DimensionType.COMPLEXITY, complexity);
        weights.put(DimensionType.STYLE, style);
        return weights;
    }
}
