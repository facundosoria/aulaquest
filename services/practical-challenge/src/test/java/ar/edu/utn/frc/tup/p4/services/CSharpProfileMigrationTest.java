package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.entities.EvaluationProfileEntity;
import ar.edu.utn.frc.tup.p4.entities.ProfileDimensionWeightEntity;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationProfileJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.ProfileDimensionWeightJpaRepository;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.init.ScriptUtils;

import java.sql.DriverManager;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class CSharpProfileMigrationTest {

    @Test
    void productionMigrationCreatesTheDefaultCsharpPresetIdempotently() throws Exception {
        try (var connection = DriverManager.getConnection("jdbc:h2:mem:csharp-profile;MODE=PostgreSQL");
                var sql = connection.createStatement()) {
            sql.execute("create table evaluation_profiles(evaluation_profile_id uuid primary key, name varchar, version int,"
                    + " correctness_threshold double precision, language varchar, sandbox_image_id varchar, is_active boolean,"
                    + " style_checks varchar, owner_challenge_id varchar)");
            sql.execute("create table profile_dimension_weights(profile_dimension_weight_id uuid primary key,"
                    + " evaluation_profile_id uuid, dimension varchar, weight int)");
            var resource = new ClassPathResource("db/migration/V106__csharp_correctness_profile.sql");
            ScriptUtils.executeSqlScript(connection, resource);
            ScriptUtils.executeSqlScript(connection, resource);
            try (var rows = sql.executeQuery("select language, style_checks from evaluation_profiles"
                    + " where name='csharp-correctness' and version=1")) {
                assertThat(rows.next()).isTrue();
                assertThat(rows.getString(1)).isEqualTo("CSHARP");
                assertThat(rows.getString(2)).isEmpty();
                assertThat(rows.next()).isFalse();
            }
            try (var rows = sql.executeQuery("select dimension, weight from profile_dimension_weights")) {
                Map<String, Integer> weights = new HashMap<>();
                while (rows.next()) {
                    weights.put(rows.getString(1), rows.getInt(2));
                }
                assertThat(weights).containsExactlyInAnyOrderEntriesOf(Map.of(
                        "CORRECTNESS", 100, "PERFORMANCE", 0, "COMPLEXITY", 0, "STYLE", 0));
            }
        }
    }

    @Test
    void developmentSeederCreatesTheSamePresetAndDoesNotOverwriteIt() {
        var profiles = mock(EvaluationProfileJpaRepository.class);
        var weights = mock(ProfileDimensionWeightJpaRepository.class);
        Map<String, EvaluationProfileEntity> saved = new HashMap<>();
        when(profiles.findByNameAndVersion(any(), org.mockito.ArgumentMatchers.anyInt()))
                .thenAnswer(call -> Optional.ofNullable(saved.get(call.getArgument(0))));
        when(profiles.save(any())).thenAnswer(call -> {
            EvaluationProfileEntity profile = call.getArgument(0);
            saved.put(profile.getName(), profile);
            return profile;
        });
        Map<String, Integer> csharpWeights = new HashMap<>();
        when(weights.save(any())).thenAnswer(call -> {
            ProfileDimensionWeightEntity weight = call.getArgument(0);
            if ("csharp-correctness".equals(weight.getEvaluationProfile().getName())) {
                csharpWeights.put(weight.getDimension(), weight.getWeight());
            }
            return weight;
        });
        var seeder = new EngineProfileSeeder(profiles, weights);
        seeder.seed();
        var original = saved.get("csharp-correctness");
        seeder.seed();
        assertThat(saved.get("csharp-correctness")).isSameAs(original);
        assertThat(original.getLanguage()).isEqualTo(ProgrammingLanguage.CSHARP);
        assertThat(csharpWeights).containsExactlyInAnyOrderEntriesOf(Map.of(
                "CORRECTNESS", 100, "PERFORMANCE", 0, "COMPLEXITY", 0, "STYLE", 0));
    }
}
