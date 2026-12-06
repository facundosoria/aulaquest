package ar.edu.utn.frc.tup.p4.vpcr.dtos.review;

/** Wire values for the virtual peer code review contract. */
public interface ReviewEnums {

    /** Available review decisions. */
    enum Decision {
        /** Approve the review. */
        APPROVE,
        /** Request changes. */
        REQUEST_CHANGES,
        /** Add comments without a decision. */
        COMMENT_ONLY
    }
    /** Supported severities. */
    enum Severity {
        /** Blocking issue. */
        BLOCKER,
        /** Major issue. */
        MAJOR,
        /** Minor issue. */
        MINOR,
        /** Optional suggestion. */
        SUGGESTION
    }
    /** Diff sides. */
    enum Side {
        /** Original side. */
        OLD,
        /** Modified side. */
        NEW
    }
    /** Comment target kinds. */
    enum TargetType {
        /** File target. */
        FILE,
        /** Pull-request message target. */
        PR_MESSAGE
    }
    /** Pull-request parts. */
    enum PrPart {
        /** Title. */
        TITLE,
        /** Description. */
        DESCRIPTION,
        /** Branch. */
        BRANCH,
        /** General comment. */
        GENERAL
    }
    /** Branch roles. */
    enum BranchRole {
        /** Source branch. */
        SOURCE,
        /** Target branch. */
        TARGET
    }
    /** Content lifecycle statuses. */
    enum ContentStatus {
        /** Draft content. */
        DRAFT,
        /** Published content. */
        READY
    }
}
