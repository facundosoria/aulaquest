package ar.edu.utn.frc.tup.p4.services.content;

import ar.edu.utn.frc.tup.p4.clients.GitHubTree;
import ar.edu.utn.frc.tup.p4.entities.CourseContent;
import ar.edu.utn.frc.tup.p4.entities.CourseContentRepositoryEntry;
import ar.edu.utn.frc.tup.p4.entities.CourseContentRepositoryRule;
import ar.edu.utn.frc.tup.p4.entities.RepositoryEntryType;
import ar.edu.utn.frc.tup.p4.repositories.CourseContentRepositoryEntryRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseContentRepositoryRuleRepository;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * What is saved of a GITHUB_REPO besides the content: the tree of its pinned
 * commit and the selection rules that chose it. The caller owns the transaction.
 */
@Component
public class RepositoryTrees {

    /** Persistence of the saved trees. */
    private final CourseContentRepositoryEntryRepository entries;

    /** Persistence of the selection rules. */
    private final CourseContentRepositoryRuleRepository rules;

    /**
     * @param entryRepository persistence of the saved trees
     * @param ruleRepository persistence of the selection rules
     */
    public RepositoryTrees(CourseContentRepositoryEntryRepository entryRepository,
                           CourseContentRepositoryRuleRepository ruleRepository) {
        this.entries = entryRepository;
        this.rules = ruleRepository;
    }

    /**
     * @param content content the tree belongs to
     * @param tree files and folders to keep for it
     */
    public void saveTree(CourseContent content, List<GitHubTree.Entry> tree) {
        List<CourseContentRepositoryEntry> rows = new ArrayList<>(tree.size());
        for (GitHubTree.Entry entry : tree) {
            rows.add(new CourseContentRepositoryEntry(content, entry.path(),
                    entry.directory() ? RepositoryEntryType.DIRECTORY : RepositoryEntryType.FILE, entry.size()));
        }
        entries.saveAll(rows);
    }

    /**
     * @param contentId content whose saved tree is dropped
     */
    public void deleteTree(UUID contentId) {
        entries.deleteTree(contentId);
    }

    /**
     * @param content content the selection belongs to
     * @param selection what the teacher chose; the whole repository saves nothing
     */
    public void saveSelection(CourseContent content, RepositorySelection selection) {
        if (!selection.isAll()) {
            rules.saveAll(selection.toRules(content));
        }
    }

    /**
     * @param content content whose selection is replaced
     * @param selection the new selection; the whole repository saves nothing
     */
    public void replaceSelection(CourseContent content, RepositorySelection selection) {
        rules.deleteRules(content.getId());
        saveSelection(content, selection);
    }

    /**
     * @param contentId content identifier
     * @return the selection saved for it; the whole repository when there is none
     */
    public RepositorySelection selectionOf(UUID contentId) {
        return RepositorySelection.fromRules(rules.findByCourseContentId(contentId));
    }

    /**
     * Copies the tree and the selection of a content to another one.
     *
     * @param sourceContentId content they are copied from
     * @param target content they are copied to
     */
    public void copy(UUID sourceContentId, CourseContent target) {
        List<CourseContentRepositoryEntry> rows = new ArrayList<>();
        for (CourseContentRepositoryEntry entry : entries.findByCourseContentIdOrderByPathAsc(sourceContentId)) {
            rows.add(new CourseContentRepositoryEntry(target, entry.getPath(), entry.getEntryType(),
                    entry.getSizeBytes()));
        }
        entries.saveAll(rows);
        List<CourseContentRepositoryRule> copied = new ArrayList<>();
        for (CourseContentRepositoryRule rule : rules.findByCourseContentId(sourceContentId)) {
            copied.add(new CourseContentRepositoryRule(target, rule.getRuleType(), rule.getPath()));
        }
        if (!copied.isEmpty()) {
            rules.saveAll(copied);
        }
    }
}
