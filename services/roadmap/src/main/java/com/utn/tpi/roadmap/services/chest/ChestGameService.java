package com.utn.tpi.roadmap.services.chest;

import com.utn.tpi.roadmap.dtos.ChestGameDtos.AttemptOpened;
import com.utn.tpi.roadmap.dtos.ChestGameDtos.AttemptStatus;
import com.utn.tpi.roadmap.dtos.ChestGameDtos.CardPicked;
import com.utn.tpi.roadmap.dtos.ChestGameDtos.CardView;
import com.utn.tpi.roadmap.dtos.ChestGameDtos.CardsDealt;
import com.utn.tpi.roadmap.dtos.ChestGameDtos.ChestConfigRequest;
import com.utn.tpi.roadmap.dtos.ChestGameDtos.ChestConfigResponse;
import com.utn.tpi.roadmap.dtos.ChestGameDtos.RewardView;
import com.utn.tpi.roadmap.dtos.ChestGameDtos.StudentChestStatus;
import com.utn.tpi.roadmap.entities.ChestAttemptEntity;
import com.utn.tpi.roadmap.models.ChestRewardStatus;
import com.utn.tpi.roadmap.services.EnrollmentResolver;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.UUID;

/**
 * Minijuego del cofre: el servidor reparte, valida la pareja y pide el premio a Accounting.
 * No exige ni consume vidas, y no toca objetos, XP ni progreso. El navegador solo recibe
 * el símbolo de una carta al elegirla.
 */
@SuppressWarnings("PMD.CommentSize")
@Service
@RequiredArgsConstructor
public class ChestGameService {

    /** Azar no predecible: con uno que se pudiera adivinar, el reparto dejaría de ser secreto. */
    private final Random random = new SecureRandom();

    /** Matrícula del alumno. */
    private final EnrollmentResolver enrollments;

    /** Transacciones del intento. */
    private final ChestAttemptStore store;

    /** Crédito del premio. */
    private final ChestRewardSettlement settlement;

    /** Configuración dinámica del profesor y cooldown. */
    private final ChestConfigService configService;

    /**
     * Abre un intento nuevo si el cofre está disponible para el alumno.
     * @param courseCohortId cohorte
     * @param studentId alumno autenticado
     * @return el intento con las cartas en orden de vista previa
     */
    public AttemptOpened open(UUID courseCohortId, UUID studentId) {
        enrollments.requireEnrolled(courseCohortId, studentId);
        ChestAttemptEntity attempt = store.create(courseCohortId, studentId);
        return new AttemptOpened(attempt.getId(), previewCards());
    }

    /**
     * Baraja en el servidor. No devuelve las cartas: el front dibuja el tablero por posición.
     * @param owner cohorte, alumno e intento
     * @return la cantidad de cartas repartidas
     */
    public CardsDealt start(ChestAttemptKey owner) {
        store.deal(owner, ChestDeck.shuffled(random));
        return new CardsDealt(ChestDeck.SIZE);
    }

    /**
     * Elige una carta y, si forma pareja, acredita el premio sin bloquear el intento.
     * @param owner cohorte, alumno e intento
     * @param index posición elegida
     * @return estado del intento, símbolo revelado y premio
     */
    public CardPicked pick(ChestAttemptKey owner, int index) {
        BigDecimal rewardAmount = configService.getRewardAmount(owner.courseCohortId());
        ChestAttemptEntity attempt = store.pick(owner, index, rewardAmount);
        if (attempt.getRewardStatus() == ChestRewardStatus.PENDING) {
            attempt = settlement.settle(attempt);
        }
        return new CardPicked(attempt.getState(), attempt.lastSymbol(), rewardOf(attempt));
    }

    /**
     * Estado actual, para seguir un premio pendiente.
     * @param owner cohorte, alumno e intento
     * @return estado del intento y premio
     */
    public AttemptStatus status(ChestAttemptKey owner) {
        ChestAttemptEntity attempt = store.read(owner);
        return new AttemptStatus(attempt.getState(), rewardOf(attempt));
    }

    /**
     * Obtiene la configuración del cofre para la cohorte.
     * @param courseCohortId cohorte
     * @return configuración
     */
    public ChestConfigResponse getConfig(UUID courseCohortId) {
        return configService.getConfig(courseCohortId);
    }

    /**
     * Guarda la configuración del cofre elegida por el profesor.
     * @param courseCohortId cohorte
     * @param request datos a guardar
     * @return configuración actualizada
     */
    public ChestConfigResponse saveConfig(UUID courseCohortId, ChestConfigRequest request) {
        return configService.saveConfig(courseCohortId, request);
    }

    /**
     * Consulta la disponibilidad y cooldown del alumno.
     * @param courseCohortId cohorte
     * @param studentId alumno
     * @return estado de disponibilidad
     */
    public StudentChestStatus getStudentStatus(UUID courseCohortId, UUID studentId) {
        enrollments.requireEnrolled(courseCohortId, studentId);
        return configService.checkStatus(courseCohortId, studentId);
    }

    private static List<CardView> previewCards() {
        List<String> symbols = ChestDeck.preview();
        List<CardView> cards = new ArrayList<>(symbols.size());
        for (int position = 0; position < symbols.size(); position++) {
            String symbol = symbols.get(position);
            cards.add(new CardView(symbol + "-" + position % 2, symbol));
        }
        return List.copyOf(cards);
    }

    private static RewardView rewardOf(ChestAttemptEntity attempt) {
        return new RewardView(attempt.getRewardStatus(), attempt.getRewardAmount(), attempt.getBalanceAfter());
    }
}
