package ar.edu.utn.frc.tup.p4.support;

import ar.edu.utn.frc.tup.p4.dtos.contents.ComposeContentRequest;
import ar.edu.utn.frc.tup.p4.dtos.contents.ContentItemRequest;
import ar.edu.utn.frc.tup.p4.entities.ContentEntity;
import ar.edu.utn.frc.tup.p4.repositories.ContentRepository;
import ar.edu.utn.frc.tup.p4.security.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.services.ContentComposer;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/**
 * Piezas comunes de los tests de audiencia: la identidad de un usuario de la organizacion de prueba, y un cuestionario
 * compuesto y asignado a una cohorte.
 */
public final class AudienceFixtures {

    /** Puntaje del unico item de cada cuestionario de prueba. */
    private static final BigDecimal POINTS = new BigDecimal("100.00");

    private AudienceFixtures() {
    }

    /**
     * La peticion como la firma el gateway para un usuario de la organizacion de prueba.
     *
     * @param request la peticion a firmar
     * @param user    el usuario del token
     * @param role    los roles del usuario
     * @return la misma peticion con las cabeceras de identidad
     */
    public static MockHttpServletRequestBuilder asUser(final MockHttpServletRequestBuilder request,
                                                       final String user, final String role) {
        return request.header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER)
                .header(IdentityHeaders.USER_ID, user)
                .header(IdentityHeaders.USER_ROLES, role);
    }

    /**
     * Compone un cuestionario del desafio con un item del banco y lo asigna a la cohorte.
     *
     * @param composer      el compositor de cuestionarios
     * @param contents      el repositorio de cuestionarios
     * @param challengeId   el desafio del motor
     * @param bankVersionId la version del item del banco
     * @param teacher       el profesor que compone
     * @param cohort        la cohorte del cuestionario
     */
    public static void composeInCohort(final ContentComposer composer, final ContentRepository contents,
                                       final UUID challengeId, final Long bankVersionId, final String teacher,
                                       final UUID cohort) {
        final UUID contentId = composer.compose(TestOrganizations.PRIMARY, teacher, new ComposeContentRequest(challengeId,
                List.of(new ContentItemRequest(bankVersionId, 1, POINTS)))).contentId();
        final ContentEntity content = contents.findById(contentId).orElseThrow();
        content.setCourseCohortId(cohort);
        contents.saveAndFlush(content);
    }
}
