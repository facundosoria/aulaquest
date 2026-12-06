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
 * One file or folder of the commit a GITHUB_REPO content pinned. The tree is
 * saved when the content is published, so browsing it never calls GitHub.
 */
@Entity
@Table(name = "course_content_repository_entry",
        uniqueConstraints = @UniqueConstraint(name = "uq_repository_entry_path",
                columnNames = {"course_content_id", "path"}))
@Getter
@NoArgsConstructor
public class CourseContentRepositoryEntry {

    /** Longest path kept, the width of its column. */
    public static final int MAX_PATH_LENGTH = 512;

    /** Width of the entry type column. */
    private static final int TYPE_LENGTH = 10;

    /** Primary key. */
    @Id
    @GeneratedValue
    private UUID id;

    /** Content whose tree this entry belongs to; deleted with it. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "course_content_id", nullable = false)
    @OnDelete(action = OnDeleteAction.CASCADE)
    private CourseContent courseContent;

    /** Path from the root of the repository, without a leading slash. */
    @Column(name = "path", nullable = false, length = MAX_PATH_LENGTH)
    private String path;

    /** Folder that holds the entry; empty for the root. */
    @Column(name = "parent_path", nullable = false, length = MAX_PATH_LENGTH)
    private String parentPath;

    /** File or folder. */
    @Enumerated(EnumType.STRING)
    @Column(name = "entry_type", nullable = false, length = TYPE_LENGTH)
    private RepositoryEntryType entryType;

    /** Size in bytes of a file; null for a folder. */
    @Column(name = "size_bytes")
    private Long sizeBytes;

    /**
     * @param content content whose tree it belongs to
     * @param entryPath path from the root of the repository
     * @param type file or folder
     * @param size size in bytes of a file, or {@code null}
     */
    public CourseContentRepositoryEntry(CourseContent content, String entryPath,
                                        RepositoryEntryType type, Long size) {
        this.courseContent = content;
        this.path = entryPath;
        int slash = entryPath.lastIndexOf('/');
        this.parentPath = slash < 0 ? "" : entryPath.substring(0, slash);
        this.entryType = type;
        this.sizeBytes = size;
    }
}
