package ar.edu.utn.frc.tup.p4.assessment.session.web.dto;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.ConsentText;

import com.fasterxml.jackson.annotation.JsonProperty;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * The consent text the app must show before pairing (CON-205).
 *
 * @param version the version, to send back with the acceptance
 * @param locale the language of the text
 * @param text the text, in Markdown
 * @param textHash hash to send back, which identifies the exact words
 */
@Schema(description = "Current consent text")
public record ConsentTextResponse(String version, String locale, String text,
        @JsonProperty("text_hash") String textHash) {

    /**
     * Gives the response for a text.
     * @param consent the text
     * @return the response
     */
    public static ConsentTextResponse from(ConsentText consent) {
        return new ConsentTextResponse(consent.version(), consent.locale(), consent.text(), consent.textHash());
    }
}
