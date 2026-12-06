package ar.edu.utn.frc.tup.p4.engine.feedback;

import ar.edu.utn.frc.tup.p4.parameters.OrganizationParameterReader;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class FeedbackLanguageResolverTest {

    @Test
    void normalizesSupportedAcceptLanguageTagsAndPrefersHeaderOverSys01() {
        OrganizationParameterReader parameters = mock(OrganizationParameterReader.class);
        UUID orgId = UUID.randomUUID();

        assertThat(FeedbackLanguageResolver.resolveForSubmission(orgId, "es-AR,en;q=0.9", parameters))
                .isEqualTo("es");
        assertThat(FeedbackLanguageResolver.resolveForSubmission(orgId, "en-US", parameters))
                .isEqualTo("en");
        assertThat(FeedbackLanguageResolver.resolveForSubmission(orgId, "pt-BR,pt;q=0.8", parameters))
                .isEqualTo("pt");
        assertThat(FeedbackLanguageResolver.resolveForSubmission(orgId, "fr-FR, pt-BR;q=0.7", parameters))
                .isEqualTo("pt");

        verifyNoInteractions(parameters);
    }

    @Test
    void fallsBackToSys01WhenHeaderIsAbsentOrUnsupportedThenToSpanish() {
        OrganizationParameterReader parameters = mock(OrganizationParameterReader.class);
        UUID orgId = UUID.randomUUID();
        when(parameters.getOptionalString(orgId, FeedbackLanguageResolver.PLATFORM_DEFAULT_LANGUAGE_KEY))
                .thenReturn(Optional.of("en-US"));

        assertThat(FeedbackLanguageResolver.resolveForSubmission(orgId, null, parameters)).isEqualTo("en");
        assertThat(FeedbackLanguageResolver.resolveForSubmission(orgId, "fr-FR,de;q=0.8", parameters)).isEqualTo("en");

        when(parameters.getOptionalString(orgId, FeedbackLanguageResolver.PLATFORM_DEFAULT_LANGUAGE_KEY))
                .thenReturn(Optional.of("de"));
        assertThat(FeedbackLanguageResolver.resolveForSubmission(orgId, null, parameters)).isEqualTo("es");

        when(parameters.getOptionalString(orgId, FeedbackLanguageResolver.PLATFORM_DEFAULT_LANGUAGE_KEY))
                .thenReturn(Optional.empty());
        assertThat(FeedbackLanguageResolver.resolveForSubmission(orgId, "not a valid header;;;", parameters))
                .isEqualTo("es");
    }

    @Test
    void readsAcceptLanguageFromCurrentServletRequestWhenPresent() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("Accept-Language", "pt-PT");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        try {
            assertThat(FeedbackLanguageResolver.resolveForSubmission(null, null)).isEqualTo("pt");
        } finally {
            RequestContextHolder.resetRequestAttributes();
        }
    }

    @Test
    void resolveWithoutBlockingPrefersTheRequestHeaderAndOtherwiseReadsOnlyTheCachedPlatformDefault() {
        PlatformDefaultLanguageProvider cached = mock(PlatformDefaultLanguageProvider.class);
        UUID orgId = UUID.randomUUID();
        when(cached.languageFor(orgId)).thenReturn("en");

        assertThat(FeedbackLanguageResolver.resolveWithoutBlocking(orgId, cached)).isEqualTo("en");
        assertThat(FeedbackLanguageResolver.resolveWithoutBlocking(orgId, null)).isEqualTo("es");

        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("Accept-Language", "pt-BR");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        try {
            assertThat(FeedbackLanguageResolver.resolveWithoutBlocking(orgId, cached)).isEqualTo("pt");
        } finally {
            RequestContextHolder.resetRequestAttributes();
        }
    }

    @Test
    void effectiveForGenerationCarriesALanguageOnlyForScoringGuidanceGenerations() {
        assertThat(FeedbackLanguageResolver.effectiveForGeneration(true, "en")).isEqualTo("en");
        assertThat(FeedbackLanguageResolver.effectiveForGeneration(true, null)).isEqualTo("es");
        assertThat(FeedbackLanguageResolver.effectiveForGeneration(false, "en")).isNull();
        assertThat(FeedbackLanguageResolver.effectiveForGeneration(false, null)).isNull();
    }
}
