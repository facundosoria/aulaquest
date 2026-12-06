package ar.edu.utn.frc.tup.p4.assessment.robotskin.web;

import ar.edu.utn.frc.tup.p4.assessment.robotskin.application.RobotSkin;
import ar.edu.utn.frc.tup.p4.assessment.robotskin.application.RobotSkinSelection;
import ar.edu.utn.frc.tup.p4.assessment.robotskin.application.RobotSkinService;
import ar.edu.utn.frc.tup.p4.assessment.robotskin.web.dto.EquipRobotSkinRequest;
import ar.edu.utn.frc.tup.p4.assessment.robotskin.web.dto.EquippedRobotSkinResponse;
import ar.edu.utn.frc.tup.p4.assessment.robotskin.web.dto.RobotSkinsResponse;
import ar.edu.utn.frc.tup.p4.assessment.session.application.SessionPrincipal;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;

import lombok.RequiredArgsConstructor;

import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * Robot skins of the paired desktop. The desktop only holds an assessment token, so this controller
 * is its bridge to the Roadmap and the Market. The student always comes from the authenticated
 * session, never from the path or the body.
 */
@Tag(name = "Assessment robot skins", description = "Equipped and owned robot skins of the paired desktop")
@RestController
@RequestMapping("${app.api.private-path}/assessment/sessions/{sessionId}")
@RequiredArgsConstructor
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidDuplicateLiterals"})
public class RobotSkinController {

    /** Use cases of the bridge. */
    private final RobotSkinService service;

    /**
     * Reads the skin the robot wears and the skins the student owns.
     * @param sessionId the session of the path
     * @param principal the session the token filter authenticated
     * @return the selection, or 404 when the path names another session
     */
    @Operation(summary = "List the robot skins of the session student",
            description = "Requires the assessment session token and INGEST scope. equipped comes from the "
                    + "Roadmap and owned from the Market; a paid skin that is no longer owned is shown as the "
                    + "default one without writing anything. Answers 503 when either service is unavailable, "
                    + "and nothing else of the session is affected.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Equipped, owned and default skins"),
            @ApiResponse(responseCode = "404", description = "The path names another session"),
            @ApiResponse(responseCode = "503", description = "Roadmap or Market unavailable")
    })
    @GetMapping("/robot-skins")
    public ResponseEntity<RobotSkinsResponse> skins(@PathVariable UUID sessionId,
            @RequestAttribute(SessionPrincipal.ATTRIBUTE) SessionPrincipal principal) {
        if (!sessionId.equals(principal.sessionId())) {
            return ResponseEntity.notFound().build();
        }
        RobotSkinSelection selection = service.selection(principal);
        // Private per-student data: never stored by a cache.
        return ResponseEntity.ok().cacheControl(CacheControl.noStore().cachePrivate())
                .body(new RobotSkinsResponse(selection.equipped().name(),
                        selection.owned().stream().map(RobotSkin::name).toList(),
                        selection.defaultSkin().name()));
    }

    /**
     * Equips a skin for the student of the session.
     * @param sessionId the session of the path
     * @param request the skin to equip
     * @param principal the session the token filter authenticated
     * @return the equipped skin, or 404 when the path names another session
     */
    @Operation(summary = "Equip a robot skin",
            description = "Requires the assessment session token and INGEST scope. The Roadmap validates that "
                    + "the student owns the skin; the free blue skin is always allowed.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "The skin now equipped"),
            @ApiResponse(responseCode = "400", description = "Unknown skin"),
            @ApiResponse(responseCode = "403", description = "robot-skin-not-owned"),
            @ApiResponse(responseCode = "404", description = "The path names another session"),
            @ApiResponse(responseCode = "503", description = "Roadmap or Market unavailable")
    })
    @PutMapping("/robot-skin")
    public ResponseEntity<EquippedRobotSkinResponse> equip(@PathVariable UUID sessionId,
            @RequestBody EquipRobotSkinRequest request,
            @RequestAttribute(SessionPrincipal.ATTRIBUTE) SessionPrincipal principal) {
        if (!sessionId.equals(principal.sessionId())) {
            return ResponseEntity.notFound().build();
        }
        RobotSkin equipped = service.equip(principal, request.skinId());
        return ResponseEntity.ok(new EquippedRobotSkinResponse(equipped.name()));
    }
}
