package ar.edu.utn.frc.tup.p4.demo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ApplicationContext;
import org.springframework.test.web.servlet.MockMvc;

/**
 * The demo with the SQL switch off, which is how it ships: only the Java challenge is seeded and SQL is not listed.
 */
@SpringBootTest(properties = {
        DemoMode.PROPERTY + "=true",
        "spring.jpa.open-in-view=false"
})
@AutoConfigureMockMvc
class DemoSqlSeederDisabledIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private PracticalChallengeJpaRepository challenges;

    @Autowired
    private ApplicationContext context;

    @Test
    void seedsNothingOfSqlWhileTheSwitchIsOff() {
        assertThat(context.getBeansOfType(DemoSqlSeeder.class)).isEmpty();
        assertThat(challenges.findById(DemoMode.CHALLENGE_ID)).isPresent();
        for (DemoSqlExercises.Exercise exercise : DemoSqlExercises.ALL) {
            assertThat(challenges.findById(exercise.challengeId())).as(exercise.directory()).isEmpty();
        }
    }

    @Test
    void theSqlTechnologyRemainsVisibleInTheCatalog() throws Exception {
        mockMvc.perform(get("/api/practical-challenge/technology-catalog"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.technologies[?(@.language == 'SQL')].available").value(true));
    }
}
