package ar.edu.utn.frc.tup.p4.assistant;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.StudentKeyMode;
import ar.edu.utn.frc.tup.p4.assistant.infrastructure.HttpStudentKeyModeSource;
import ar.edu.utn.frc.tup.p4.config.ServiceTokenClient;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.time.Duration;
import java.util.UUID;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class HttpStudentKeyModeSourceTest {

    private static final String PATH = "/api/llm/assistant/student-key-mode";
    private static final String COURSE = "b1b54a05-0000-4000-8000-000000000004";

    @RegisterExtension
    static WireMockExtension wireMock = WireMockExtension.newInstance()
            .options(wireMockConfig().dynamicPort()).build();

    private ServiceTokenClient tokens;
    private HttpStudentKeyModeSource source;

    @BeforeEach
    void setUp() {
        tokens = mock(ServiceTokenClient.class);
        when(tokens.token(any(), any(), any(UUID.class))).thenReturn("service-token");
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setReadTimeout(Duration.ofSeconds(2));
        RestClient http = RestClient.builder().baseUrl(wireMock.baseUrl()).requestFactory(factory).build();
        source = new HttpStudentKeyModeSource(http, tokens, AssistantKit.properties(false, true, 1000));
    }

    @Test
    void readsThePracticeModeWithTheServiceTokenAndTheCourse() {
        wireMock.stubFor(get(urlPathEqualTo(PATH)).willReturn(aResponse()
                .withHeader("Content-Type", "application/json")
                .withBody("{\"course_id\":\"" + COURSE + "\",\"practice_mode\":\"STUDENT_THEN_SYSTEM\"}")));

        assertThat(source.practiceMode(AssistantKit.ORGANIZATION, COURSE))
                .isEqualTo(StudentKeyMode.STUDENT_THEN_SYSTEM);
        wireMock.verify(getRequestedFor(urlPathEqualTo(PATH)).withQueryParam("course_id", equalTo(COURSE))
                .withQueryParam("organization_id", equalTo(AssistantKit.ORGANIZATION.toString()))
                .withHeader("Authorization", equalTo("Bearer service-token")));
    }

    @Test
    void absentPolicyIsSystemOnlyButErrorsAndTimeoutsAreUnresolved() {
        wireMock.stubFor(get(urlPathEqualTo(PATH)).willReturn(aResponse().withStatus(404)));
        assertThat(source.practiceMode(AssistantKit.ORGANIZATION, COURSE)).isEqualTo(StudentKeyMode.SYSTEM_ONLY);

        wireMock.stubFor(get(urlPathEqualTo(PATH)).willReturn(aResponse().withStatus(500)));
        assertThat(source.practiceMode(AssistantKit.ORGANIZATION, COURSE)).isEqualTo(StudentKeyMode.UNRESOLVED);

        wireMock.stubFor(get(urlPathEqualTo(PATH)).willReturn(aResponse()
                .withHeader("Content-Type", "application/json").withBody("{\"practice_mode\":\"FUTURE_MODE\"}")));
        assertThat(source.practiceMode(AssistantKit.ORGANIZATION, COURSE)).isEqualTo(StudentKeyMode.UNRESOLVED);

        wireMock.stubFor(get(urlPathEqualTo(PATH)).willReturn(aResponse().withFixedDelay(4000)
                .withHeader("Content-Type", "application/json").withBody("{\"practice_mode\":\"STUDENT_ONLY\"}")));
        assertThat(source.practiceMode(AssistantKit.ORGANIZATION, COURSE)).isEqualTo(StudentKeyMode.UNRESOLVED);
    }

    @Test
    void aTokenFailureIsUnresolvedAndNoCohortIsSystemOnly() {
        when(tokens.token(any(), any(), any(UUID.class))).thenThrow(new IllegalStateException("no token"));
        assertThat(source.practiceMode(AssistantKit.ORGANIZATION, COURSE)).isEqualTo(StudentKeyMode.UNRESOLVED);

        ServiceTokenClient unused = mock(ServiceTokenClient.class);
        HttpStudentKeyModeSource none = new HttpStudentKeyModeSource(RestClient.builder()
                .baseUrl(wireMock.baseUrl()).build(), unused, AssistantKit.properties(false, true, 1000));
        assertThat(none.practiceMode(AssistantKit.ORGANIZATION, null)).isEqualTo(StudentKeyMode.SYSTEM_ONLY);
        verifyNoInteractions(unused);
    }
}
