package ar.edu.utn.frc.tup.p4.tutor.web;

import ar.edu.utn.frc.tup.p4.assessment.session.application.SessionPrincipal;
import ar.edu.utn.frc.tup.p4.tutor.application.AssessmentTutorService;
import ar.edu.utn.frc.tup.p4.tutor.application.TutorConversationService;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorChallengeContext;
import ar.edu.utn.frc.tup.p4.tutor.web.dto.TutorConversationResponse;
import ar.edu.utn.frc.tup.p4.tutor.web.dto.TutorMaterialsResponse;
import ar.edu.utn.frc.tup.p4.tutor.web.dto.TutorMessageResponse;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpHeaders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import java.util.List;
import java.util.UUID;

/** Desktop tutor route authorized by the assessment token filter. */
@RestController
@SuppressWarnings("PMD.CommentSize")
@RequestMapping("${app.api.private-path}/assessment/sessions/{sessionId}/ai")
public class AssessmentTutorController {
    /** Maximum question length from the tutor contract. */
    private static final int MAX_CONTENT_LENGTH = 2000;
    /** Maximum path length of an attached file. */
    private static final int MAX_PATH_LENGTH = 300;
    /** Maximum length of an attached file; the tutor keeps less. */
    private static final int MAX_FILE_LENGTH = 200_000;
    /** Authenticated, idempotent orchestration. */
    private final AssessmentTutorService service;
    /** Opens the chat with the tutor greeting. */
    private final TutorConversationService conversations;

    /**
     * @param tutorService assessment tutor use case
     * @param conversationService conversation opening use case
     */
    public AssessmentTutorController(AssessmentTutorService tutorService,
            TutorConversationService conversationService) {
        this.service = tutorService;
        this.conversations = conversationService;
    }

    /**
     * Opens the tutor chat of the attempt bound to this token. Idempotent: an attempt that
     * already has a conversation gets its id back, without a welcome message and without
     * calling the tutor provider again.
     * @param principal identity resolved by the session token filter
     * @param acceptLanguage optional preferred language of the welcome message (es, en or pt)
     * @return the conversation id and optional welcome message, or an empty body when the tutor
     *         could not open one and the first question will create it
     */
    @PostMapping("/conversation")
    public TutorConversationResponse openConversation(@RequestAttribute(SessionPrincipal.ATTRIBUTE) SessionPrincipal principal,
            @RequestHeader(value = HttpHeaders.ACCEPT_LANGUAGE, required = false) String acceptLanguage) {
        return TutorConversationResponse.from(conversations.open(principal, acceptLanguage));
    }

    /**
     * Lists the material the learner can restrict the tutor to, for the attempt bound to this
     * token. The IDE sends the picked ids as {@code document_ids} with every message.
     * @param principal identity resolved by the session token filter
     * @return the selectable documents of the unit of the attempt and the previous ones
     */
    @GetMapping("/materials")
    public TutorMaterialsResponse listSessionMaterials(
            @RequestAttribute(SessionPrincipal.ATTRIBUTE) SessionPrincipal principal) {
        return new TutorMaterialsResponse(service.listMaterials(principal));
    }

    /**
     * Sends a question for the attempt bound to this token.
     * @param principal identity resolved by the session token filter
     * @param request validated question and stable request id
     * @return safe tutor response
     */
    @PostMapping("/messages")
    public TutorMessageResponse send(@RequestAttribute(SessionPrincipal.ATTRIBUTE) SessionPrincipal principal,
            @Valid @RequestBody MessageRequest request) {
        return TutorMessageResponse.from(service.send(principal, request.clientRequestId(), request.content(),
                new AssessmentTutorService.Attachments(request.documentIds(), request.codeFiles())));
    }

    /**
     * @param content student question
     * @param clientRequestId stable client request identity
     * @param documentIds optional material picked by the learner (1 to 100 ids), sent with every message
     * @param codeContext optional code the learner has open (up to 4 files), sent once and never stored
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record MessageRequest(@NotBlank @Size(max = MAX_CONTENT_LENGTH) String content,
            @NotNull @JsonProperty("client_request_id") UUID clientRequestId,
            @JsonProperty("document_ids") List<String> documentIds,
            @Size(max = TutorChallengeContext.MAX_FILES) @JsonProperty("code_context") List<@Valid CodeFile> codeContext) {

        /**
         * Request without the code.
         * @param text student question
         * @param requestId stable client request identity
         * @param material optional material picked by the learner
         */
        public MessageRequest(String text, UUID requestId, List<String> material) {
            this(text, requestId, material, null);
        }

        /**
         * The attached code in the domain shape.
         * @return the files, or null when none was attached
         */
        public List<TutorChallengeContext.CodeFile> codeFiles() {
            return codeContext == null ? null
                    : codeContext.stream().map(f -> new TutorChallengeContext.CodeFile(f.path(), f.content())).toList();
        }
    }

    /**
     * A file the IDE attaches for the tutor.
     * @param path relative path
     * @param content text of the file, capped when it is sanitized
     */
    public record CodeFile(@NotBlank @Size(max = MAX_PATH_LENGTH) String path,
            @NotNull @Size(max = MAX_FILE_LENGTH) String content) {
    }
}
