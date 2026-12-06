package ar.edu.utn.frc.tup.p4.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

import java.util.UUID;

/**
 * One rule of the selection a teacher made of a GITHUB_REPO: a file, or a
 * folder with everything inside, that is published or left out. The rules are
 * kept so a refresh applies them again to the new commit.
 */
@Entity
@Table(name = "course_content_repository_rule",
        uniqueConstraints = @UniqueConstraint(name = "uq_repository_rule",
                columnNames = {"course_content_id", "rule_type", "path"}))
@Getter
@NoArgsConstructor
public class CourseContentRepositoryRule {

    /** Width of the rule type column. */
    private static final int TYPE_LENGTH = 10;

    /** Primary key. */
    @Id
    @GeneratedValue
    private UUID id;

    /** Content the rule belongs to; deleted with it. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "course_content_id", nullable = false)
    @OnDelete(action = OnDeleteAction.CASCADE)
    private CourseContent courseContent;

    /** Include or exclude. */
    @Enumerated(EnumType.STRING)
    @Column(name = "rule_type", nullable = false, length = TYPE_LENGTH)
    private RepositoryRuleType ruleType;

    /** File or folder it names, from the root of the repository. */
    @Column(name = "path", nullable = false, length = CourseContentRepositoryEntry.MAX_PATH_LENGTH)
    private String path;

    /**
     * @param content content it belongs to
     * @param type include or exclude
     * @param rulePath file or folder it names
     */
    public CourseContentRepositoryRule(CourseContent content, RepositoryRuleType type, String rulePath) {
        this.courseContent = content;
        this.ruleType = type;
        this.path = rulePath;
    }
}
