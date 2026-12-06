package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.config.RequirePerson;
import ar.edu.utn.frc.tup.p4.dtos.EvaluationProfileLibraryRequest;
import ar.edu.utn.frc.tup.p4.dtos.EvaluationRubricRequest;
import ar.edu.utn.frc.tup.p4.dtos.EvaluationRubricResponse;
import ar.edu.utn.frc.tup.p4.services.EvaluationRubricService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import java.util.List;
import java.util.UUID;

/** Practical-owned authoring contract, after challenge materialization. */
@RestController
@RequestMapping("${app.api.private-path}")
@RequirePerson
@RequirePermission(value = "practical-challenge.rubric.read", legacyRoles = {"PROFESSOR"})
@RequiredArgsConstructor
@ApiResponses({@ApiResponse(responseCode = "200", description = "Complete evaluation rubric"),
        @ApiResponse(responseCode = "400", description = "Invalid or incompatible rubric selection"),
        @ApiResponse(responseCode = "401", description = "Authentication required"),
        @ApiResponse(responseCode = "403", description = "PRACTICAL_CHALLENGE_EDIT_FORBIDDEN: the caller may not edit "
                + "the challenge; only its creator, or a professor or coordinator of its course cohort, may"),
        @ApiResponse(responseCode = "404", description = "Challenge missing or not visible to the caller"),
        @ApiResponse(responseCode = "409", description = "Concurrent integrity conflict; read back and retry")})
public class EvaluationRubricController {
    /** Legacy professor role retained during authorization rollout. */
    private static final String PROFESSOR_ROLE = "PROFESSOR";

    /** Validated rubric authoring and persistence. */
    private final EvaluationRubricService service;

    /**
     * Returns server-owned presets; clients must not hardcode the catalog.
     * @return the latest active version of each published preset
     */
    @GetMapping("/evaluation-profiles")
    @Operation(summary = "List published evaluation presets", description = "Latest active version of each "
            + "published preset. Custom profiles, whether challenge-scoped or kept in a professor library, "
            + "never appear in this catalog.")
    public List<EvaluationRubricResponse> catalog() {
        return service.catalog();
    }

    /**
     * Lists the reusable profiles of the calling professor.
     * @param authentication the authenticated professor
     * @return the active library profiles of the caller, ordered by name
     */
    @GetMapping("/evaluation-profiles/mine")
    @Operation(summary = "List my reusable evaluation profiles", description = "Active custom profiles saved in "
            + "the private library of the calling professor, ordered by name. Nobody else's profile is returned. "
            + "Each item carries library_name and the language it can be used with.")
    public List<EvaluationRubricResponse> listLibraryProfiles(@Parameter(hidden = true) Authentication authentication) {
        return service.libraryOf(authentication.getName());
    }

    /**
     * Saves a reusable custom profile in the private library of the calling professor.
     * @param request display name, exact base preset and custom weights
     * @param authentication the authenticated professor
     * @return the saved profile
     */
    @PostMapping("/evaluation-profiles/mine")
    @RequirePerson
    @RequirePermission(value = "practical-challenge.rubric.write", legacyRoles = {PROFESSOR_ROLE})
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Save a reusable evaluation profile", description = "Saves a custom profile in the "
            + "private library of the calling professor, to be selected later on any of their challenges of the "
            + "same language (PUT /challenges/{challenge_id}/evaluation-rubric with mode=library). Weights and "
            + "style_checks are validated like mode=custom. The profile is immutable: to change it, save a new one "
            + "and retire the old one.")
    @ApiResponse(responseCode = "201", description = "Profile saved in the library")
    public EvaluationRubricResponse saveLibraryProfile(
            @io.swagger.v3.oas.annotations.parameters.RequestBody(required = true,
                content = @Content(mediaType = "application/json",
                    schema = @Schema(implementation = EvaluationProfileLibraryRequest.class), examples = {
                    @ExampleObject(name = "Reusable profile", value = """
                        {"name":"Algorithms - correctness first","preset_name":"introductory","preset_version":1,
                         "weights":{"correctness":70,"performance":0,"complexity":20,"style":10}}
                        """)
                }))
            @RequestBody EvaluationProfileLibraryRequest request,
            @Parameter(hidden = true) Authentication authentication) {
        return service.createLibraryProfile(authentication.getName(), request);
    }

    /**
     * Retires a reusable profile of the calling professor.
     * @param profileId the exact library profile identifier
     * @param authentication the authenticated professor
     */
    @DeleteMapping("/evaluation-profiles/mine/{evaluation_profile_id}")
    @RequirePerson
    @RequirePermission(value = "practical-challenge.rubric.write", legacyRoles = {PROFESSOR_ROLE})
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Retire a reusable evaluation profile", description = "Removes the profile from the "
            + "library: it is no longer listed nor selectable. Attempts that already pinned it keep their rubric. "
            + "A profile that a challenge still selects answers 409; select another rubric there first. "
            + "Another professor's or unknown profile answers 404.")
    @ApiResponse(responseCode = "204", description = "Profile retired")
    public void retireLibraryProfile(@PathVariable("evaluation_profile_id") UUID profileId,
            @Parameter(hidden = true) Authentication authentication) {
        service.deleteLibraryProfile(authentication.getName(), profileId);
    }

    /**
     * Returns the full configuration authorized for the creator.
     * @param challengeId the challenge whose rubric is read
     * @param authentication the authenticated professor
     * @return the rubric configuration the creator may see
     */
    @GetMapping("/challenges/{challenge_id}/evaluation-rubric")
    @Operation(summary = "Read the challenge evaluation rubric", description = "Visible to the creator and to the "
            + "teachers of its course cohort. "
            + "Returns mode, exact identity, preset/base version, raw weights and read-only correctness cap.")
    public EvaluationRubricResponse read(@PathVariable("challenge_id") String challengeId,
            @Parameter(hidden = true) Authentication authentication) {
        return service.read(challengeId, authentication.getName());
    }

    /**
     * Saves a preset or custom version without changing existing attempts.
     * @param challengeId the challenge receiving the rubric
     * @param request the preset or custom selection
     * @param authentication the authenticated professor
     * @return the saved rubric configuration
     */
    @RequirePerson
    @RequirePermission(value = "practical-challenge.rubric.write", legacyRoles = {PROFESSOR_ROLE})
    @PutMapping("/challenges/{challenge_id}/evaluation-rubric")
    @Operation(summary = "Select the challenge evaluation rubric", description = "Editable by the creator, or by a "
            + "professor or coordinator of the challenge's course cohort, after POST /challenges materializes the "
            + "authorized course/cohort context. Use mode=preset with "
            + "preset_name and preset_version, mode=custom with the same base reference and all four weights, or "
            + "mode=library with library_profile_id to reuse one of your saved profiles (same language as the "
            + "challenge; another professor's or unknown id answers 400). "
            + "Integer weights 0..100 must total 100; correctness=100 and style=0 are valid. Equivalent retries "
            + "reuse the current immutable version. Changes affect new attempts only; zero weights retain evidence.")
    public EvaluationRubricResponse select(@PathVariable("challenge_id") String challengeId,
            @io.swagger.v3.oas.annotations.parameters.RequestBody(required = true,
                content = @Content(mediaType = "application/json",
                    schema = @Schema(implementation = EvaluationRubricRequest.class), examples = {
                    @ExampleObject(name = "Published preset", value = """
                        {"mode":"preset","preset_name":"advanced","preset_version":1}
                        """),
                    @ExampleObject(name = "Correctness only, preserving evidence", value = """
                        {"mode":"custom","preset_name":"introductory","preset_version":1,
                         "weights":{"correctness":100,"performance":0,"complexity":0,"style":0}}
                        """),
                    @ExampleObject(name = "Custom distribution", value = """
                        {"mode":"custom","preset_name":"introductory","preset_version":1,
                         "weights":{"correctness":70,"performance":0,"complexity":20,"style":10}}
                        """),
                    @ExampleObject(name = "Reusable profile from my library", value = """
                        {"mode":"library","library_profile_id":"5b0e8d62-3f0e-4a57-9a43-1f1a3a1c2d10"}
                        """)
                }))
            @RequestBody EvaluationRubricRequest request, @Parameter(hidden = true) Authentication authentication) {
        return service.select(challengeId, authentication.getName(), request);
    }
}
