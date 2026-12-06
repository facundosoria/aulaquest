package ar.edu.utn.frc.tup.p4.composition.application;

import ar.edu.utn.frc.tup.p4.entities.ChallengeTypeEntity;
import ar.edu.utn.frc.tup.p4.entities.LanguageEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.entities.ProfileEntity;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ChallengeLanguageTest {

    private static PracticalChallengeEntity challengeOf(String language) {
        ProfileEntity profile = ProfileEntity.builder()
                .language(LanguageEntity.builder().name(language).build()).build();
        return PracticalChallengeEntity.builder().id("c-1")
                .challengeType(ChallengeTypeEntity.builder().id("t-1").profile(profile).build()).build();
    }

    @Test
    void readsTheLanguageOfTheTypeProfile() {
        assertThat(ChallengeLanguage.of(challengeOf("JAVA"))).contains(ProgrammingLanguage.JAVA);
        assertThat(ComponentTemplateSources.languageOf(challengeOf("JAVA"))).isEqualTo(ProgrammingLanguage.JAVA);
    }

    @Test
    void isEmptyWhenTheCatalogNamesNoneOrAnUnknownOne() {
        assertThat(ChallengeLanguage.of(null)).isEmpty();
        assertThat(ChallengeLanguage.of(PracticalChallengeEntity.builder().id("c-1").build())).isEmpty();
        assertThat(ChallengeLanguage.of(PracticalChallengeEntity.builder().id("c-1")
                .challengeType(ChallengeTypeEntity.builder().id("t-1").build()).build())).isEmpty();
        assertThat(ChallengeLanguage.of(challengeOf("COBOL"))).isEmpty();
    }
}
