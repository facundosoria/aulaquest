package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.contents.EditableContentResponse;

import java.util.UUID;

/**
 * Lee el cuestionario vigente de un desafio para editarlo.
 */
public interface ContentEditReader {

    /**
     * El contenido mas nuevo del desafio, con sus claves, y cuantos intentos tiene.
     *
     * @param teacherId   quien lee: el id que trae el gateway, nunca uno del body
     * @param challengeId el desafio del motor
     * @return la vista del profesor y cuantos intentos tiene
     */
    EditableContentResponse forChallenge(String teacherId, UUID challengeId);
}
