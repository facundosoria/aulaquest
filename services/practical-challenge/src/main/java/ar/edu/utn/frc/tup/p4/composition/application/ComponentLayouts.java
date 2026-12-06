package ar.edu.utn.frc.tup.p4.composition.application;

import ar.edu.utn.frc.tup.p4.enums.ExecutionFunction;

import java.util.List;

/** Port to the files the toolchain layout of a technology requires in a component, relative to its root. */
@FunctionalInterface
@SuppressWarnings("PMD.CommentSize")
public interface ComponentLayouts {

    /**
     * Lists the required public files.
     * @param technologyId catalog technology
     * @param function the function of the component
     * @return the required files; empty only when the layout needs none
     */
    List<String> requiredFiles(String technologyId, ExecutionFunction function);

    /**
     * Lists the files a stack template of a technology must carry in a component. A stack template is a framework
     * project that runs as its stack does: it is judged by the file that identifies it to its build tool and never
     * by the exercise slots of the technology, which are the starting point of a student and not of a service. A
     * layout that declares no stack shape keeps judging a stack template by the files it already declares.
     * @param technologyId catalog technology
     * @param function the function of the component
     * @return the required files, relative to the component; empty when the pair declares no layout
     */
    default List<String> stackRequiredFiles(String technologyId, ExecutionFunction function) {
        return requiredFiles(technologyId, function);
    }
}
