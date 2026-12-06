package ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.protocol;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Strict policy for the ref updates of a teacher push: every branch under
 * {@code refs/heads/} is accepted, including creations, deletions and force
 * pushes (except the deletion of {@code main} and {@code tests}), while other namespaces and malformed refs are rejected before the
 * request reaches the upstream provider.
 *
 * <p>The refname grammar follows {@code git check-ref-format}: no control
 * characters, space, tilde, caret, colon, question mark, asterisk, open bracket
 * or backslash; no {@code ..}, {@code @{}; no empty, dot-leading or
 * {@code .lock}-ending component; no leading or trailing slash; no trailing
 * dot. Unicode names are accepted as decoded strict UTF-8. The command-section
 * bound is the resource limit; no artificial branch-name length cap is added.
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.CognitiveComplexity", "PMD.AvoidDuplicateLiterals",
        "PMD.AvoidLiteralsInIfCondition", "PMD.LiteralsFirstInComparisons"})
public final class TeacherGitRefPolicy {

    /** Prefix every teacher ref update must carry. */
    public static final String BRANCH_PREFIX = "refs/heads/";

    /** Branches that carry the template and the private tests: they can be updated but never deleted. */
    private static final Set<String> UNDELETABLE = Set.of(BRANCH_PREFIX + "main", BRANCH_PREFIX + "tests",
            BRANCH_PREFIX + "test");

    /** The all-zeroes sha, meaning the ref did not exist or stops existing. */
    public static final String ZERO_SHA = "0000000000000000000000000000000000000000";

    /** A Git object id, sha-1 or sha-256, in lowercase hexadecimal. */
    private static final Pattern SHA = Pattern.compile("[0-9a-f]{40}|[0-9a-f]{64}");

    /** Separator of refname components. */
    private static final char SLASH = '/';

    /** First printable ASCII code. */
    private static final int FIRST_PRINTABLE = 0x20;

    /** DEL control code. */
    private static final int DELETE_CODE = 0x7f;

    /** One dot. */
    private static final char DOT = '.';

    /** Suffix of a locked refname component. */
    private static final String LOCK_SUFFIX = ".lock";

    /** Capability of the modern report status. */
    private static final String REPORT_STATUS_V2 = "report-status-v2";

    /** Capability of the classic report status. */
    private static final String REPORT_STATUS = "report-status";

    /** Capability of a signed push certificate, unsupported by this proxy. */
    private static final String PUSH_CERT = "push-cert";

    /**
     * Utility class: not instantiable.
     */
    private TeacherGitRefPolicy() {
        // no instances
    }

    /**
     * Validates a full branch refname.
     * @param refName the refname received in a push command
     * @return the same refname when it is a valid branch
     * @throws TeacherGitProtocolException when the refname is not a valid branch
     */
    public static String validateRefName(String refName) {
        if (refName == null || refName.isEmpty()) {
            throw new TeacherGitRefPolicyException("The push contains an empty ref name");
        }
        if (!refName.startsWith(BRANCH_PREFIX) || refName.length() == BRANCH_PREFIX.length()) {
            throw new TeacherGitRefPolicyException("Only branches under refs/heads are accepted");
        }
        if (refName.charAt(refName.length() - 1) == SLASH || refName.charAt(refName.length() - 1) == DOT) {
            throw new TeacherGitRefPolicyException("The push contains an invalid ref name");
        }
        if (refName.contains("..") || refName.contains("@{") || refName.contains("//")) {
            throw new TeacherGitRefPolicyException("The push contains an invalid ref name");
        }
        if ("@".equals(refName)) {
            throw new TeacherGitRefPolicyException("The push contains an invalid ref name");
        }
        for (int index = 0; index < refName.length(); index++) {
            char value = refName.charAt(index);
            if (value < FIRST_PRINTABLE || value == DELETE_CODE || value == ' ' || value == '~' || value == '^'
                    || value == ':' || value == '?' || value == '*' || value == '[' || value == '\\') {
                throw new TeacherGitRefPolicyException("The push contains an invalid ref name");
            }
        }
        for (String component : refName.split("/", -1)) {
            if (component.isEmpty() || component.charAt(0) == DOT || component.endsWith(LOCK_SUFFIX)) {
                throw new TeacherGitRefPolicyException("The push contains an invalid ref name");
            }
        }
        return refName;
    }

    /**
     * Validates and classifies one ref command.
     * @param oldSha old sha token
     * @param newSha new sha token
     * @param refName full refname
     * @return the validated command
     * @throws TeacherGitProtocolException when the command is not valid
     */
    public static TeacherGitRefCommand command(String oldSha, String newSha, String refName) {
        String ref = validateRefName(refName);
        if (oldSha == null || newSha == null || !SHA.matcher(oldSha).matches()
                || !SHA.matcher(newSha).matches() || oldSha.length() != newSha.length()) {
            throw new TeacherGitRefPolicyException("The push contains an invalid object id");
        }
        boolean oldZero = ZERO_SHA.equals(oldSha) || isZero(newSha.length(), oldSha);
        boolean newZero = ZERO_SHA.equals(newSha) || isZero(newSha.length(), newSha);
        if (oldZero && newZero) {
            throw new TeacherGitRefPolicyException("The push contains an empty ref update");
        }
        if (oldZero) {
            return new TeacherGitRefCommand(ref, zeroOf(newSha.length()), newSha, TeacherGitRefKind.CREATE);
        }
        if (newZero) {
            return new TeacherGitRefCommand(ref, oldSha, zeroOf(oldSha.length()), TeacherGitRefKind.DELETE);
        }
        if (oldSha.equals(newSha)) {
            throw new TeacherGitRefPolicyException("The push contains a no-op ref update");
        }
        return new TeacherGitRefCommand(ref, oldSha, newSha, TeacherGitRefKind.UPDATE);
    }

    /**
     * Requires the capabilities that make an upstream acceptance provable and
     * rejects the signed-push variant this proxy does not parse.
     * @param capabilities capabilities declared by the client
     */
    public static void validateCapabilities(Set<String> capabilities) {
        if (capabilities.stream().anyMatch(value -> value.equals(PUSH_CERT) || value.startsWith(PUSH_CERT + "="))) {
            throw new TeacherGitRefPolicyException("Signed pushes are not supported by this route");
        }
        if (!capabilities.contains(REPORT_STATUS) && !capabilities.contains(REPORT_STATUS_V2)) {
            throw new TeacherGitRefPolicyException("The push must request report-status");
        }
    }

    /**
     * Tells whether a command deletes one of the branches that hold the template or the private tests
     * ({@code main}, {@code tests} and the legacy {@code test}). They are the platform's canonical state of a
     * challenge and cannot be rebuilt through Git, so a deletion is refused whatever the credential.
     * @param command a validated command
     * @return true when the command deletes a protected branch
     */
    public static boolean deletesProtectedBranch(TeacherGitRefCommand command) {
        return command.isDelete() && UNDELETABLE.contains(command.refName());
    }

    /**
     * Ensures no refname is repeated in the same push.
     * @param commands validated commands
     * @return the commands in request order
     * @throws TeacherGitProtocolException when a refname is repeated
     */
    public static List<TeacherGitRefCommand> unique(List<TeacherGitRefCommand> commands) {
        Set<String> names = new LinkedHashSet<>();
        for (TeacherGitRefCommand command : commands) {
            if (!names.add(command.refName())) {
                throw new TeacherGitRefPolicyException("The push repeats a ref name");
            }
        }
        return List.copyOf(new ArrayList<>(commands));
    }

    /**
     * Tells whether the client requested side-band wrapping.
     * @param capabilities capabilities declared by the client
     * @return true when report-status must be wrapped in side-band channel one
     */
    public static boolean wantsSideband(Set<String> capabilities) {
        return capabilities.contains("side-band-64k") || capabilities.contains("side-band");
    }

    private static boolean isZero(int length, String value) {
        return zeroOf(length).equals(value);
    }

    private static String zeroOf(int length) {
        return "0".repeat(length);
    }

    /**
     * Gives the canonical zero sha for a sha width.
     * @param width 40 or 64
     * @return the all-zeroes sha
     */
    public static String zeroSha(int width) {
        return zeroOf(width);
    }

    /**
     * Gives the UTF-8 length of a refname.
     * @param refName a validated refname
     * @return byte length
     */
    public static int utf8Length(String refName) {
        return refName.getBytes(StandardCharsets.UTF_8).length;
    }
}
