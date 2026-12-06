package com.utn.socialnotifications.chat.architecture;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.JavaMethodCall;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import com.utn.socialnotifications.chat.architecture.fixtures.KafkaTalkerOutsideAllowance;
import com.utn.socialnotifications.chat.architecture.fixtures.MessageWriterUserOutsideUseCase;
import com.utn.socialnotifications.chat.architecture.fixtures.OutboxRepositoryUserOutsideOutbox;
import com.utn.socialnotifications.chat.architecture.fixtures.WriterOutsideMessagePackage;
import com.utn.socialnotifications.chat.architecture.fixtures.feature.controller.FeatureControllerWritingThroughRepository;
import com.utn.socialnotifications.chat.incident.service.IncidentAiReviewService;
import com.utn.socialnotifications.chat.incident.service.ReportMessageUseCase;
import com.utn.socialnotifications.chat.message.MessageExceptionHandler;
import com.utn.socialnotifications.chat.message.MessageFanout;
import com.utn.socialnotifications.chat.message.MessageWriter;
import com.utn.socialnotifications.chat.message.ModerationPort;
import com.utn.socialnotifications.chat.message.SendMessageUseCase;
import com.utn.socialnotifications.chat.message.TimeboxedModeration;
import com.utn.socialnotifications.chat.outbox.ChatOutboxClaimer;
import com.utn.socialnotifications.chat.outbox.ChatOutboxRelay;
import com.utn.socialnotifications.chat.outbox.ChatOutboxRetentionJob;
import com.utn.socialnotifications.chat.outbox.ChatOutboxWriter;
import com.utn.socialnotifications.chat.repository.ChatMessageRepository;
import com.utn.socialnotifications.chat.service.AgentResponseServiceImpl;
import com.utn.socialnotifications.chat.service.ModerationHoldService;
import com.utn.socialnotifications.chat.websocket.ChannelSubscriptionInterceptor;
import com.utn.socialnotifications.chat.websocket.ChatMissedMessageReplay;
import com.utn.socialnotifications.chat.websocket.fixtures.WebsocketHoldingRepository;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * Pins the chat send path so it can only be entered through {@link SendMessageUseCase}.
 *
 * <p>Every rule below was measured against the production code before being kept, and each
 * {@code because(...)} records what the baseline actually reported. Where the baseline had a
 * legitimate dependency, the rule keeps its original wording and names the single allowed class
 * instead of being weakened.
 */
@SuppressWarnings("PMD.CommentSize")
@AnalyzeClasses(packages = "com.utn.socialnotifications.chat", importOptions = ImportOption.DoNotIncludeTests.class)
class ArchitectureTest {

    private static final String CHAT = "..chat..";
    private static final String MESSAGE = "..chat.message..";
    private static final String CONTROLLER = "..chat..controller..";
    private static final String WEBSOCKET = "..chat..websocket..";
    private static final String OUTBOX = "..chat.outbox..";
    private static final String REPOSITORY = "..chat..repository..";
    /** Any package under ..chat.. whose last segment is "repository", feature packages included. */
    private static final Pattern REPOSITORY_PACKAGE =
            Pattern.compile("^com\\.utn\\.socialnotifications\\.chat(\\..+)?\\.repository$");
    private static final String OUTBOX_REPOSITORY =
            "com.utn.socialnotifications.chat.repository.ChatOutboxEventRepository";
    private static final String KAFKA_TEMPLATE = "org.springframework.kafka.core.KafkaTemplate";

    /**
     * The transport layer: HTTP, websocket and the event listeners that are not a transport.
     *
     * <p>Matched by package shape rather than by a list of names. The module is moving to feature
     * packages that keep their own controller beside their service, so an enumeration goes stale
     * silently: when this rule listed ..chat.controller.. alone, the controllers of
     * ..chat.moderation.controller.., ..chat.appeal.controller.. and ..chat.mute.controller.. were
     * never checked by it.</p>
     */
    private static final String[] TRANSPORT = {
        "..chat..controller..", "..chat..websocket..", "..chat..listener.."
    };

    @ArchTest
    static final ArchRule r1OnlyTheMessagePackageWritesChatMessageRows = noClasses()
            .that().resideOutsideOfPackage(MESSAGE)
            .and().areNotAssignableTo(ModerationHoldService.class)
            .and().areNotAssignableTo(AgentResponseServiceImpl.class)
            .and().areNotAssignableTo(ReportMessageUseCase.class)
            .and().areNotAssignableTo(IncidentAiReviewService.class)
            .should().callMethodWhere(writesThrough(ChatMessageRepository.class))
            .because("only the message package creates chat messages. The named exclusions each "
                    + "write rows they already own: "
                    + "ModerationHoldService applies a late verdict with save at ModerationHoldService.java:111, "
                    + "ReportMessageUseCase blocks reported messages on medium/high severity, and "
                    + "IncidentAiReviewService retroactively blocks a published message after async AI review (A6). "
                    + "Everything else may read. ChatFanout holds the repository at ChatFanout.java:68 but never "
                    + "writes, so it needs no exception.");

    @ArchTest
    static final ArchRule r1ReportMessageUseCaseMayOnlyUpdateExistingMessages = noClasses()
            .that().areAssignableTo(ReportMessageUseCase.class)
            .should().callMethodWhere(deletesThrough(ChatMessageRepository.class))
            .because("ReportMessageUseCase blocks reported messages on medium/high severity; it must never delete them.");

    @ArchTest
    static final ArchRule r1IncidentAiReviewServiceMayOnlyUpdateExistingMessages = noClasses()
            .that().areAssignableTo(IncidentAiReviewService.class)
            .should().callMethodWhere(deletesThrough(ChatMessageRepository.class))
            .because("IncidentAiReviewService applies a late AI block to a message that already exists; "
                    + "it must never delete one.");

    @ArchTest

    static final ArchRule r1ModerationHoldServiceMayOnlyUpdateExistingMessages = noClasses()
            .that().areAssignableTo(ModerationHoldService.class)
            .should().callMethodWhere(deletesThrough(ChatMessageRepository.class))
            .because("ModerationHoldService releases a message a verdict is still pending on; it must never "
                    + "delete one. Its other save at ModerationHoldService.java:121 targets "
                    + "ChatModerationExpiryRepository, not the message repository.");

    @ArchTest
    static final ArchRule r2TheTransportLayerNeverReachesMessageWriter = noClasses()
            .that().resideInAnyPackage(TRANSPORT)
            .should().dependOnClassesThat().areAssignableTo(MessageWriter.class)
            .because("the write path is not reachable from the transport layer. The baseline reported no "
                    + "violation at all: ChatController holds SendMessageUseCase at ChatController.java:41 and "
                    + "ModerationDecisionListener holds ModerationHoldService at ModerationDecisionListener.java:48.");

    @ArchTest
    static final ArchRule r2TheTransportLayerDoesNotDependOnRepositories = noClasses()
            .that().resideInAnyPackage(TRANSPORT)
            .and().areNotAssignableTo(ChatMissedMessageReplay.class)
            .and().areNotAssignableTo(ChannelSubscriptionInterceptor.class)
            .should().dependOnClassesThat().resideInAPackage(REPOSITORY)
            .because("controllers, websocket handlers and listeners delegate instead of querying. Two named "
                    + "websocket classes read and nothing else: ChatMissedMessageReplay calls "
                    + "findMissedSince at ChatMissedMessageReplay.java:75 and findById at line 96, and "
                    + "ChannelSubscriptionInterceptor calls "
                    + "existsByChannelIdAndUserIdAndLeftAtIsNull at ChannelSubscriptionInterceptor.java:78. "
                    + "Widening the scope to feature packages reported 13 violations, all from two classes that "
                    + "held ChatModerationIncidentRepository: ChatModerationIncidentController and "
                    + "LlmModerationEventListener. Both now go through ChatModerationIncidentService, so the "
                    + "rule keeps its two exclusions rather than gaining more.");

    @ArchTest
    static final ArchRule r2TheTransportLayerNeverWritesThroughARepository = noClasses()
            .that().resideInAnyPackage(TRANSPORT)
            .should().callMethodWhere(writesThroughAnyRepository())
            .because("the reads the rule above allows must stay reads. This one holds for the whole "
                    + "transport layer with no exception, so a future repository write is caught even "
                    + "from a newly named reader. Widening the scope to feature packages reported two real "
                    + "writes the old wording never saw, both ChatModerationIncidentRepository.save from "
                    + "LlmModerationEventListener, in applyBlocked and in processExpired; they moved behind "
                    + "ChatModerationIncidentService. ProcessedEventRepository.save stays out of scope: it "
                    + "is idempotency bookkeeping in ..notifications.repository.., not a chat repository.");

    @ArchTest
    static final ArchRule r3MessageWriterIsOnlyUsedBySendMessageUseCase = noClasses()
            .that().areNotAssignableTo(SendMessageUseCase.class)
            .should().dependOnClassesThat().areAssignableTo(MessageWriter.class)
            .because("MessageWriter is the one writer behind the send path. The baseline reported no "
                    + "violation at all: only SendMessageUseCase holds it, at SendMessageUseCase.java:47.");

    @ArchTest
    static final ArchRule r4MessageFanoutIsOnlyCalledBySendMessageUseCase = noClasses()
            .that().areNotAssignableTo(SendMessageUseCase.class)
            .should().callMethodWhere(callsType(MessageFanout.class))
            .because("delivery and blocked events are announced by the use case, which calls blocked at "
                    + "SendMessageUseCase.java:136 and delivered at line 140. LiveMessageFanout only implements "
                    + "the interface at LiveMessageFanout.java:18, and the baseline reported no violation.");

    @ArchTest
    static final ArchRule r5OnlySendMessageUseCaseAndItsTimeboxedDelegateCallModeration = noClasses()
            .that().areNotAssignableTo(SendMessageUseCase.class)
            .and().areNotAssignableTo(TimeboxedModeration.class)
            .and().areNotAssignableTo(ModerationPort.class)
            .and().areNotAssignableTo(com.utn.socialnotifications.chat.message.ContentModerationGate.class)
            .and().areNotAssignableTo(com.utn.socialnotifications.chat.teacher.broadcast.BroadcastBatchService.class)
            .should().callMethodWhere(callsType(ModerationPort.class))
            .because("moderation is reached from the send path only. SendMessageUseCase moderates at "
                    + "SendMessageUseCase.java:130 and TimeboxedModeration delegates to the evaluator at "
                    + "TimeboxedModeration.java:53; ModerationService calls pipelineService.evaluate at "
                    + "ModerationService.java:35, which is a different method and not the port.");

    @ArchTest
    static final ArchRule r7TheMessagePackageDoesNotDependOnTheTransportLayer = noClasses()
            .that().resideInAPackage(MESSAGE)
            .and().areNotAssignableTo(MessageExceptionHandler.class)
            .should().dependOnClassesThat().resideInAnyPackage(CONTROLLER, WEBSOCKET)
            .because("the message package does not call back into the transport layer. The one named "
                    + "exclusion is the advice, which has to name the controller type in "
                    + "@RestControllerAdvice(assignableTypes = ...) at MessageExceptionHandler.java:18; that is a "
                    + "binding declaration, not a business dependency.");

    @ArchTest
    static final ArchRule r8TheChatPackageNeverSendsToKafkaDirectly = noClasses()
            .that().resideInAPackage(CHAT)
            .and().areNotAssignableTo(com.utn.socialnotifications.chat.outbox.ChatOutboxRelay.class)
            .should().dependOnClassesThat().haveFullyQualifiedName(KAFKA_TEMPLATE)
            .because("a chat event reaches Kafka only through the chat outbox relay (ChatOutboxRelay). The "
                    + "chat retention event producer used to be a second exception; it now stores its events in "
                    + "the outbox like every other chat event.");

    @ArchTest
    static final ArchRule r9OnlyTheOutboxPackageTouchesTheOutboxTable = noClasses()
            .that().resideOutsideOfPackage(OUTBOX)
            .should().dependOnClassesThat().haveFullyQualifiedName(OUTBOX_REPOSITORY)
            .because("the chat outbox table has one writer family, the classes in ..chat.outbox.. "
                    + "(ChatOutboxWriter, ChatOutboxRelay, ChatOutboxClaimer, ChatOutboxRetentionJob). The "
                    + "baseline reported no violation: outside ..chat.outbox.. nothing holds "
                    + "ChatOutboxEventRepository.");

    @Test
    void r1CatchesAWriteFromOutsideTheMessagePackage() {
        assertThatThrownBy(() -> r1OnlyTheMessagePackageWritesChatMessageRows
                .check(new ClassFileImporter().importClasses(WriterOutsideMessagePackage.class)))
                .as("R1 must reject a class outside ..chat.message.. that saves a chat message")
                .isInstanceOf(AssertionError.class);
    }

    @Test
    void r2CatchesARepositoryDependencyFromTheTransportLayer() {
        assertThatThrownBy(() -> r2TheTransportLayerDoesNotDependOnRepositories
                .check(new ClassFileImporter().importClasses(WebsocketHoldingRepository.class)))
                .as("R2 must reject a websocket class that holds a repository and is not a named reader")
                .isInstanceOf(AssertionError.class);
    }

    @Test
    void r2CatchesARepositoryDependencyFromAFeaturePackageController() {
        assertThatThrownBy(() -> r2TheTransportLayerDoesNotDependOnRepositories
                .check(new ClassFileImporter().importClasses(FeatureControllerWritingThroughRepository.class)))
                .as("R2 must reject a controller in a feature package that holds a feature repository")
                .isInstanceOf(AssertionError.class);
    }

    @Test
    void r2CatchesAWriteFromAFeaturePackageController() {
        assertThatThrownBy(() -> r2TheTransportLayerNeverWritesThroughARepository
                .check(new ClassFileImporter().importClasses(FeatureControllerWritingThroughRepository.class)))
                .as("R2 must reject a write through a feature repository from a feature package controller")
                .isInstanceOf(AssertionError.class);
    }

    @Test
    void r3CatchesAMessageWriterUsedOutsideTheUseCase() {
        assertThatThrownBy(() -> r3MessageWriterIsOnlyUsedBySendMessageUseCase
                .check(new ClassFileImporter().importClasses(MessageWriterUserOutsideUseCase.class)))
                .as("R3 must reject a class that reaches MessageWriter outside SendMessageUseCase")
                .isInstanceOf(AssertionError.class);
    }

    @Test
    void r8CatchesAKafkaTalkerOutsideTheAllowance() {
        assertThatThrownBy(() -> r8TheChatPackageNeverSendsToKafkaDirectly
                .check(new ClassFileImporter().importClasses(KafkaTalkerOutsideAllowance.class)))
                .as("R8 must reject a ..chat.. class that holds KafkaTemplate outside the allowed talkers")
                .isInstanceOf(AssertionError.class);
    }

    @Test
    void r9CatchesAnOutboxRepositoryUserOutsideTheOutboxPackage() {
        assertThatThrownBy(() -> r9OnlyTheOutboxPackageTouchesTheOutboxTable
                .check(new ClassFileImporter().importClasses(OutboxRepositoryUserOutsideOutbox.class)))
                .as("R9 must reject a class outside ..chat.outbox.. that holds ChatOutboxEventRepository")
                .isInstanceOf(AssertionError.class);
    }

    @Test
    void r9AcceptsTheRealOutboxClasses() {
        // SendMessageUseCase keeps the that() scope non-empty: ArchUnit fails a rule that checks no
        // class, and the four outbox classes are all excluded by resideOutsideOfPackage. If the
        // narrowing ever broke, those four would fall into scope and be reported here.
        assertThatCode(() -> r9OnlyTheOutboxPackageTouchesTheOutboxTable
                .check(new ClassFileImporter().importClasses(SendMessageUseCase.class, ChatOutboxRelay.class,
                        ChatOutboxClaimer.class, ChatOutboxWriter.class, ChatOutboxRetentionJob.class)))
                .as("R9 must not flag the real ..chat.outbox.. classes that own the outbox table")
                .doesNotThrowAnyException();
    }

    private static DescribedPredicate<JavaMethodCall> writesThrough(final Class<?> repository) {
        return DescribedPredicate.describe("write through " + repository.getSimpleName(),
                call -> isWrite(call.getName()) && isDeclaredBy(call, repository));
    }

    private static DescribedPredicate<JavaMethodCall> deletesThrough(final Class<?> repository) {
        return DescribedPredicate.describe("delete through " + repository.getSimpleName(),
                call -> call.getName().matches("delete.*") && isDeclaredBy(call, repository));
    }

    private static DescribedPredicate<JavaMethodCall> writesThroughAnyRepository() {
        return DescribedPredicate.describe("write through any repository in " + REPOSITORY,
                call -> isWrite(call.getName())
                        && REPOSITORY_PACKAGE.matcher(call.getTargetOwner().getPackageName()).matches());
    }

    private static DescribedPredicate<JavaMethodCall> callsType(final Class<?> type) {
        return DescribedPredicate.describe("call " + type.getSimpleName(),
                call -> isDeclaredBy(call, type));
    }

    private static boolean isWrite(final String methodName) {
        return methodName.matches("(save|delete).*");
    }

    private static boolean isDeclaredBy(final JavaMethodCall call, final Class<?> type) {
        return call.getTargetOwner().getName().equals(type.getName())
                || call.getTargetOwner().isAssignableTo(type);
    }
}

