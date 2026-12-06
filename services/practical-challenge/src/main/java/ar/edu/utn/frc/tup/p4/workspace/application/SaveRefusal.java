package ar.edu.utn.frc.tup.p4.workspace.application;

import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;

/**
 * One thing the template save would refuse on a draft, reported without
 * saving it. The code is the one the save answers for the same refusal
 * (see {@code WorkspaceExceptionMappings}).
 * @param code the practical error code of the refusal
 * @param message the message the save would answer, naming the path
 */
public record SaveRefusal(PracticalErrorCode code, String message) {

    /**
     * Returns the value the save problem body carries in its code field.
     * @return the code, for example PRACTICAL_TEST_SOURCE_MISPLACED
     */
    public String wireCode() {
        return code.code();
    }
}
