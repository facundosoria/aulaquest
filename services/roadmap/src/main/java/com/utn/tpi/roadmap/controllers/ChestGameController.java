package com.utn.tpi.roadmap.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.dtos.ChestGameDtos.AttemptOpened;
import com.utn.tpi.roadmap.dtos.ChestGameDtos.AttemptStatus;
import com.utn.tpi.roadmap.dtos.ChestGameDtos.CardPicked;
import com.utn.tpi.roadmap.dtos.ChestGameDtos.CardsDealt;
import com.utn.tpi.roadmap.dtos.ChestGameDtos.ChestConfigRequest;
import com.utn.tpi.roadmap.dtos.ChestGameDtos.ChestConfigResponse;
import com.utn.tpi.roadmap.dtos.ChestGameDtos.PickRequest;
import com.utn.tpi.roadmap.dtos.ChestGameDtos.StudentChestStatus;
import com.utn.tpi.roadmap.security.CohortOwnershipGuard;
import com.utn.tpi.roadmap.services.chest.ChestAttemptKey;
import com.utn.tpi.roadmap.services.chest.ChestGameService;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * Minijuego del cofre (tpi-accounting#417). Solo lo propio: el alumno sale del
 * {@code X-User-Id} que puso el Gateway, y hay que estar inscripto en la cohorte, así que
 * el rol ADMIN que trae el permiso no alcanza para jugar. El navegador nunca pide el
 * crédito: lo hace el servidor después de validar la pareja.
 */
@SuppressWarnings("PMD.CommentSize")
@RestController
@RequestMapping("${app.api.private-path}/courses/{courseId}/chest-game")
@RequiredArgsConstructor
@Tag(name = "Chest game")
public class ChestGameController {

    /** Variable de ruta de la cohorte. */
    private static final String COURSE_ID = "courseId";

    /** Permiso de las jugadas. */
    private static final String PLAY = "roadmap.student-progress.write";

    /**
     * Permiso de la configuración del profesor, para leer y para guardar: es la
     * pantalla de gestión del curso. course-roadmaps.read lo tiene también el alumno.
     */
    private static final String CONFIG = "roadmap.course-roadmaps.write";

    /** Juego del cofre. */
    private final ChestGameService chestGame;

    /** Guardia de pertenencia del curso por cohorte. */
    private final CohortOwnershipGuard cohortOwnership;

    /**
     * Consulta la configuración del cofre para la cohorte.
     * @param courseCohortId cohorte
     * @param authentication identidad del Gateway
     * @return configuración
     */
    @GetMapping("/config")
    @RequirePermission(value = CONFIG, legacyRoles = {Roles.ADMIN, Roles.GESTOR, Roles.COURSE_PROFESSOR})
    @PreAuthorize(Roles.PERSONS_ONLY)
    public ChestConfigResponse getConfig(@PathVariable(COURSE_ID) UUID courseCohortId,
                                         Authentication authentication) {
        cohortOwnership.requireProfessorOwner(courseCohortId, authentication);
        return chestGame.getConfig(courseCohortId);
    }

    /**
     * Guarda la configuración del cofre elegida por el profesor.
     * @param courseCohortId cohorte
     * @param request datos a guardar
     * @param authentication identidad del Gateway
     * @return configuración actualizada
     */
    @PutMapping("/config")
    @RequirePermission(value = CONFIG, legacyRoles = {Roles.ADMIN, Roles.GESTOR, Roles.COURSE_PROFESSOR})
    @PreAuthorize(Roles.PERSONS_ONLY)
    public ChestConfigResponse saveConfig(@PathVariable(COURSE_ID) UUID courseCohortId,
                                          @Valid @RequestBody ChestConfigRequest request,
                                          Authentication authentication) {
        cohortOwnership.requireProfessorOwner(courseCohortId, authentication);
        return chestGame.saveConfig(courseCohortId, request);
    }

    /**
     * Consulta la disponibilidad y tiempo de recarga individual para el alumno.
     * @param courseCohortId cohorte
     * @param studentId X-User-Id que puso el Gateway
     * @return estado de disponibilidad
     */
    @GetMapping("/status")
    @RequirePermission(value = "roadmap.student-progress.read", legacyRoles = {Roles.STUDENT})
    @PreAuthorize(Roles.PERSONS_ONLY)
    public StudentChestStatus getStudentStatus(@PathVariable(COURSE_ID) UUID courseCohortId,
                                               @AuthenticationPrincipal UUID studentId) {
        return chestGame.getStudentStatus(courseCohortId, studentId);
    }

    /**
     * Abre un intento con las cartas en vista previa.
     * @param courseCohortId cohorte (Courses, courseCohortId)
     * @param studentId X-User-Id que puso el Gateway
     * @return el intento y sus cartas
     */
    @PostMapping("/attempts")
    @ResponseStatus(HttpStatus.CREATED)
    @RequirePermission(value = PLAY, legacyRoles = {Roles.STUDENT, Roles.ADMIN})
    @PreAuthorize(Roles.PERSONS_ONLY)
    public AttemptOpened open(@PathVariable(COURSE_ID) UUID courseCohortId,
                              @AuthenticationPrincipal UUID studentId) {
        return chestGame.open(courseCohortId, studentId);
    }

    /**
     * Baraja las cartas. Repetirlo no vuelve a barajar.
     * @param courseCohortId cohorte (Courses, courseCohortId)
     * @param attemptId intento
     * @param studentId X-User-Id que puso el Gateway
     * @return la cantidad de cartas, sin sus símbolos
     */
    @PostMapping("/attempts/{attemptId}/start")
    @RequirePermission(value = PLAY, legacyRoles = {Roles.STUDENT, Roles.ADMIN})
    @PreAuthorize(Roles.PERSONS_ONLY)
    public CardsDealt start(@PathVariable(COURSE_ID) UUID courseCohortId, @PathVariable UUID attemptId,
                            @AuthenticationPrincipal UUID studentId) {
        return chestGame.start(new ChestAttemptKey(courseCohortId, studentId, attemptId));
    }

    /**
     * Elige una carta. Con el intento terminado devuelve el resultado guardado.
     * @param courseCohortId cohorte (Courses, courseCohortId)
     * @param attemptId intento
     * @param studentId X-User-Id que puso el Gateway
     * @param request posición elegida
     * @return estado del intento, símbolo revelado y premio
     */
    @PostMapping("/attempts/{attemptId}/picks")
    @RequirePermission(value = PLAY, legacyRoles = {Roles.STUDENT, Roles.ADMIN})
    @PreAuthorize(Roles.PERSONS_ONLY)
    public CardPicked pick(@PathVariable(COURSE_ID) UUID courseCohortId, @PathVariable UUID attemptId,
                           @AuthenticationPrincipal UUID studentId, @Valid @RequestBody PickRequest request) {
        return chestGame.pick(new ChestAttemptKey(courseCohortId, studentId, attemptId), request.index());
    }

    /**
     * Estado del intento, para seguir un premio pendiente.
     * @param courseCohortId cohorte (Courses, courseCohortId)
     * @param attemptId intento
     * @param studentId X-User-Id que puso el Gateway
     * @return estado del intento y premio
     */
    @GetMapping("/attempts/{attemptId}")
    @RequirePermission(value = "roadmap.student-progress.read", legacyRoles = {Roles.STUDENT})
    @PreAuthorize(Roles.PERSONS_ONLY)
    public AttemptStatus status(@PathVariable(COURSE_ID) UUID courseCohortId, @PathVariable UUID attemptId,
                                @AuthenticationPrincipal UUID studentId) {
        return chestGame.status(new ChestAttemptKey(courseCohortId, studentId, attemptId));
    }
}
