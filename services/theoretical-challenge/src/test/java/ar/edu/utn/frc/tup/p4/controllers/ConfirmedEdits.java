package ar.edu.utn.frc.tup.p4.controllers;

/**
 * HU51 (CI-66) - Para los tests de otras historias que guardan una edicion que recalcula.
 *
 * <p>Desde HU51 un recalculo se guarda solo con {@code recalculation_confirmed: true}, lo que manda el front
 * despues de que el profesor confirma el impacto. Esos tests prueban lo que pasa despues de guardar, asi que
 * mandan la edicion ya confirmada; lo que pasa sin confirmar lo prueba {@code RecalculationConfirmationTest}.</p>
 */
final class ConfirmedEdits {

    private ConfirmedEdits() {
    }

    /**
     * La misma edicion, con la confirmacion del profesor.
     *
     * @param body el cuerpo JSON de un {@code PUT /items/{id}}, un objeto
     * @return el cuerpo con {@code recalculation_confirmed: true} como primer campo
     */
    static String confirmed(final String body) {
        final int open = body.indexOf('{');
        return body.substring(0, open + 1) + "\"recalculation_confirmed\": true, " + body.substring(open + 1);
    }
}
