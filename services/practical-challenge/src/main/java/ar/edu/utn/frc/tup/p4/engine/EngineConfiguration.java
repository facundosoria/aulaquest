package ar.edu.utn.frc.tup.p4.engine;

import ar.edu.utn.frc.tup.p4.engine.aggregation.QualityAggregator;
import ar.edu.utn.frc.tup.p4.engine.completion.EvaluationCompletionService;
import ar.edu.utn.frc.tup.p4.engine.dimension.ComplexityEvaluator;
import ar.edu.utn.frc.tup.p4.engine.dimension.CorrectnessEvaluator;
import ar.edu.utn.frc.tup.p4.engine.dimension.Evaluator;
import ar.edu.utn.frc.tup.p4.engine.dimension.PerformanceEvaluator;
import ar.edu.utn.frc.tup.p4.engine.dimension.StyleEvaluator;
import ar.edu.utn.frc.tup.p4.engine.dispatch.SandboxDispatcher;
import ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackGenerator;
import ar.edu.utn.frc.tup.p4.engine.kafka.EngineKafkaProperties;
import ar.edu.utn.frc.tup.p4.engine.kafka.SandboxClientProperties;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.CSharpStaticAnalyzer;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.JavaScriptStaticAnalyzer;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.JavaStaticAnalyzer;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.RefactoringStaticAnalysis;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.StaticAnalyzerRegistry;
import ar.edu.utn.frc.tup.p4.engine.sweeper.EngineSweeperProperties;
import ar.edu.utn.frc.tup.p4.engine.toolchain.JavaToolchainModule;
import ar.edu.utn.frc.tup.p4.engine.toolchain.CSharpToolchainModule;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainProperties;
import ar.edu.utn.frc.tup.p4.engine.toolchain.JavaScriptToolchainModule;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainModule;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainRegistry;
import ar.edu.utn.frc.tup.p4.engine.toolchain.TypeScriptToolchainModule;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

import java.util.List;

/**
 * Registers the engine core as Spring beans. The core classes are plain
 * Java on purpose (no framework annotations), so they are wired here. It is
 * registered in every profile: the engine core is what the asynchronous mode
 * of production runs on. Only the local runner and its dispatcher are
 * development-only.
 */
@Configuration
@EnableConfigurationProperties({EngineKafkaProperties.class, SandboxClientProperties.class, EngineSweeperProperties.class})
@SuppressWarnings("PMD.CommentSize")
public class EngineConfiguration {

    /**
     * Registry of the built-in static analyzers.
     * @return the registry
     */
    @Bean
    public StaticAnalyzerRegistry staticAnalyzerRegistry() {
        return new StaticAnalyzerRegistry();
    }

    /**
     * Static analyzers available to refactoring only, so another challenge type of a language keeps its
     * current static dimensions. The C# analyzer is registered here, and creating a C# refactoring challenge
     * still needs its own switch in ChallengeLanguagePolicy.
     * @return the refactoring static-analysis capability
     */
    @Bean
    public RefactoringStaticAnalysis refactoringStaticAnalysis() {
        return new RefactoringStaticAnalysis(List.of(new JavaStaticAnalyzer(), new JavaScriptStaticAnalyzer(),
                JavaScriptStaticAnalyzer.typeScript(), new CSharpStaticAnalyzer()));
    }

    /**
     * Toolchain module of the Java language. Adding a language means adding one
     * module bean and nothing else.
     * @return the module
     */
    @Bean
    public ToolchainModule javaToolchainModule() {
        return new JavaToolchainModule();
    }

    /**
     * @return the standalone .NET module
     */
    @Bean
    public ToolchainModule csharpToolchainModule() {
        return new CSharpToolchainModule();
    }

    /**
     * Toolchain module of the JavaScript language.
     * @return the module
     */
    @Bean
    public ToolchainModule javascriptToolchainModule() {
        return new JavaScriptToolchainModule();
    }

    /**
     * Toolchain module of the TypeScript language (Angular projects). It is
     * registered but switched off until its flag is set.
     * @return the module
     */
    @Bean
    public ToolchainModule typescriptToolchainModule() {
        return new TypeScriptToolchainModule();
    }

    /**
     * What the deployment decides about each toolchain: whether it is on and the
     * sandbox profile and image it runs on.
     * @param environment the application environment
     * @return the properties of every language they mention
     */
    @Bean
    public ToolchainProperties toolchainProperties(Environment environment) {
        return ToolchainProperties.from(environment);
    }

    /**
     * Registry of the toolchains of every enabled language a module serves.
     * @param modules the toolchain module of each language
     * @param properties what the deployment decides about each language
     * @return the registry
     */
    @Bean
    public ToolchainRegistry toolchainRegistry(List<ToolchainModule> modules, ToolchainProperties properties) {
        return new ToolchainRegistry(modules, properties);
    }

    /**
     * Aggregator of dimension scores into the weighted quality.
     * @return the aggregator
     */
    @Bean
    public QualityAggregator qualityAggregator() {
        return new QualityAggregator();
    }

    /**
     * Generator of the student-facing feedback.
     * @return the generator
     */
    @Bean
    public FeedbackGenerator feedbackGenerator() {
        return new FeedbackGenerator();
    }

    /**
     * Evaluator of the correctness dimension.
     * @return the evaluator
     */
    @Bean
    public Evaluator correctnessEvaluator() {
        return new CorrectnessEvaluator();
    }

    /**
     * Evaluator of the performance dimension.
     * @return the evaluator
     */
    @Bean
    public Evaluator performanceEvaluator() {
        return new PerformanceEvaluator();
    }

    /**
     * Evaluator of the complexity dimension.
     * @return the evaluator
     */
    @Bean
    public Evaluator complexityEvaluator() {
        return new ComplexityEvaluator();
    }

    /**
     * Evaluator of the style dimension.
     * @return the evaluator
     */
    @Bean
    public Evaluator styleEvaluator() {
        return new StyleEvaluator();
    }

    /**
     * Finalizer shared by every sandbox transport.
     * @param aggregator aggregates the scores
     * @param generator builds the feedback
     * @param evaluators one evaluator per dimension
     * @return the finalizer
     */
    @Bean
    public EvaluationCompletionService evaluationCompletionService(QualityAggregator aggregator,
            FeedbackGenerator generator, List<Evaluator> evaluators) {
        return new EvaluationCompletionService(aggregator, generator, evaluators);
    }

    /**
     * Startup guard of the sandbox mode.
     * @param environment the environment, to know the active profiles
     * @param mode the value of {@code app.engine.sandbox.mode}
     * @return the guard, which fails the startup if the mode is not allowed
     */
    @Bean
    public SandboxModeGuard sandboxModeGuard(Environment environment,
            @Value("${app.engine.sandbox.mode:local}") String mode) {
        return new SandboxModeGuard(environment, mode);
    }

    /**
     * The engine entry point, over whichever dispatcher the
     * {@code app.engine.sandbox.mode} property selected.
     * @param guard the mode guard, listed first so it fails before anything else
     * @param registry looks up the static analyzer
     * @param completion aggregates the data into the result
     * @param dispatcher transport to the sandbox
     * @param catalog the closed catalog of criteria, when the application has one
     * @return the engine
     */
    @Bean
    @SuppressWarnings("PMD.UnusedFormalParameter")
    public EngineService engineService(SandboxModeGuard guard, StaticAnalyzerRegistry registry,
            EvaluationCompletionService completion, SandboxDispatcher dispatcher,
            org.springframework.beans.factory.ObjectProvider<ar.edu.utn.frc.tup.p4.criteria.catalog.CriteriaCatalog>
                    catalog) {
        ar.edu.utn.frc.tup.p4.criteria.catalog.CriteriaCatalog criteria = catalog.getIfAvailable();
        return new EngineService(registry, completion, dispatcher, criteria == null ? null
                : new ar.edu.utn.frc.tup.p4.criteria.eval.CriteriaEvaluator(criteria));
    }

    /**
     * Evaluator of the criteria dimension, which exists only for rubrics that configure it.
     * @return the evaluator
     */
    @Bean
    public Evaluator customCriteriaEvaluator() {
        return new ar.edu.utn.frc.tup.p4.engine.dimension.CustomCriteriaEvaluator();
    }
}
