package ar.edu.utn.frc.tup.p4.challenges;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.challenges.service.ContentConfirmation;
import com.jayway.jsonpath.JsonPath;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Import;
import org.springframework.test.annotation.DirtiesContext;

/** Same committed-state and HTTP scenarios, without legacy business beans. */
@SpringBootTest(classes = {ChallengeWebFixture.class, ChallengeScenariosTest.Slice.class})
@AutoConfigureMockMvc
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class ChallengeScenariosTest extends ChallengeScenarios {
    @Autowired ContentConfirmation content;

    @Override
    void record(UUID event, UUID challenge, ChallengeType type) {
        content.record(event, challenge, type);
    }

    @Test
    void doesNotInstantiateLegacyBusinessComponents() {
        assertThat(context.getBeanDefinitionNames()).noneMatch(name -> {
            Class<?> type = context.getType(name);
            return type != null && type.getPackageName().startsWith("ar.edu.utn.frc.tup.p4.services");
        });
    }

    /** Rejects a title that is only markup on create and on update, and stores the plain text
     * of a title that carries markup with its words (QA line77). */
    @Test
    void rejectsMarkupOnlyTitlesAndStoresTheirPlainTextInstead() throws Exception {
        String markupOnly = """
                {"title":"<script>alert(1)</script>","description":null,"type":"THEORETICAL","difficulty":"BASIC",
                 "retries":2,"approval_threshold":60}
                """;
        http.perform(user(post(BASE), OWNER, "PROFESSOR").content(markupOnly))
                .andExpect(status().isBadRequest());
        assertThat(challenges.count()).isZero();

        String withMarkup = """
                {"title":"<b>Sorting</b> basics","description":null,"type":"THEORETICAL","difficulty":"BASIC",
                 "retries":2,"approval_threshold":60}
                """;
        String created = http.perform(user(post(BASE), OWNER, "PROFESSOR").content(withMarkup))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        assertThat(JsonPath.<String>read(created, "$.title")).isEqualTo("Sorting basics");
        UUID id = UUID.fromString(JsonPath.read(created, "$.id"));

        String markupUpdate = """
                {"title":"<script>alert(1)</script>","description":"x","type":"THEORETICAL","difficulty":"BASIC",
                 "retries":2,"approval_threshold":60,"base_version":1}
                """;
        http.perform(user(put(BASE + "/" + id), OWNER, "PROFESSOR").content(markupUpdate))
                .andExpect(status().isBadRequest());
        assertThat(current(id).getTitle()).isEqualTo("Sorting basics");

        String plainUpdate = """
                {"title":"<i>Sorting</i> algorithms","description":"x","type":"THEORETICAL","difficulty":"BASIC",
                 "retries":2,"approval_threshold":60,"base_version":1}
                """;
        http.perform(user(put(BASE + "/" + id), OWNER, "PROFESSOR").content(plainUpdate))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value("Sorting algorithms"));
        assertThat(current(id).getTitle()).isEqualTo("Sorting algorithms");
    }

    @TestConfiguration(proxyBeanMethods = false)
    @Import({ChallengeWebFixture.class, ChallengesConfiguration.class})
    static class Slice {
    }
}
