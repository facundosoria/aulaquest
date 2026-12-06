package ar.edu.utn.frc.tup.p4.services.content;

import ar.edu.utn.frc.tup.p4.clients.GitHubRepositoryClient;
import ar.edu.utn.frc.tup.p4.clients.GitHubRepositoryException;
import ar.edu.utn.frc.tup.p4.clients.GitHubRepositoryInfo;
import ar.edu.utn.frc.tup.p4.clients.GitHubToken;
import ar.edu.utn.frc.tup.p4.clients.GitHubTree;
import ar.edu.utn.frc.tup.p4.configs.GitHubRepositoryProperties;
import ar.edu.utn.frc.tup.p4.entities.CourseContent;
import ar.edu.utn.frc.tup.p4.entities.CourseContentRepositoryEntry;
import ar.edu.utn.frc.tup.p4.entities.RepositoryVersion;
import ar.edu.utn.frc.tup.p4.repositories.CourseContentRepository;
import ar.edu.utn.frc.tup.p4.services.storage.ObjectStorageService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/**
 * Pins a GitHub repository for a GITHUB_REPO content: resolves its ref to a
 * commit and keeps that commit's file tree, so students browse the saved copy
 * and never spend GitHub's quota. Only what the teacher selected is kept,
 * and the files of a private one are stored at once, since only the teacher's
 * token reads them. GitHub is called outside any transaction.
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class RepositorySnapshotService {

    /** Logger; never receives file contents. */
    private static final Logger LOG = LoggerFactory.getLogger(RepositorySnapshotService.class);

    /** Reads public repositories from GitHub. */
    private final GitHubRepositoryClient github;

    /** Content persistence. */
    private final CourseContentRepository contents;

    /** The saved trees and their selection rules. */
    private final RepositoryTrees trees;

    /** Object storage, where read files are cached. */
    private final ObjectStorageService storage;

    /** Most entries kept per repository. */
    private final int maxEntries;

    /** Spaces out the refreshes of each content. */
    private final RepositoryRefreshGate refreshGate;

    /** Stores the files of a private repository. */
    private final PrivateRepositoryCache privateFiles;

    /**
     * @param githubClient reads public repositories from GitHub
     * @param contentRepository content persistence
     * @param repositoryTrees the saved trees and their selection rules
     * @param objectStorage object storage, where read files are cached
     * @param properties GitHub repository settings
     * @param gate spaces out the refreshes of each content
     * @param privateCache stores the files of a private repository
     */
    public RepositorySnapshotService(GitHubRepositoryClient githubClient, CourseContentRepository contentRepository,
                                     RepositoryTrees repositoryTrees,
                                     ObjectStorageService objectStorage, GitHubRepositoryProperties properties,
                                     RepositoryRefreshGate gate, PrivateRepositoryCache privateCache) {
        this.github = githubClient;
        this.contents = contentRepository;
        this.trees = repositoryTrees;
        this.storage = objectStorage;
        this.maxEntries = properties.maxTreeEntries();
        this.refreshGate = gate;
        this.privateFiles = privateCache;
    }

    /**
     * Resolves the repository a teacher pointed to, with three calls to GitHub.
     *
     * @param rawUrl URL as the teacher sent it
     * @return the pinned version and the tree that will be kept
     */
    public RepositorySnapshot resolve(String rawUrl) {
        return resolve(rawUrl, null);
    }

    /**
     * Resolves the repository a teacher pointed to with their token. When it is
     * private its files are downloaded once and stored, and the token is dropped.
     *
     * @param rawUrl URL as the teacher sent it
     * @param token the teacher's token, or {@code null} for a public repository
     * @return the pinned version and the tree that will be kept
     */
    public RepositorySnapshot resolve(String rawUrl, GitHubToken token) {
        return resolve(rawUrl, token, RepositorySelection.all());
    }

    /**
     * Resolves the repository a teacher pointed to and keeps only what they
     * selected. Only those files of a private one are stored.
     *
     * @param rawUrl URL as the teacher sent it
     * @param token the teacher's token, or {@code null} for a public repository
     * @param selection what the teacher chose to publish
     * @return the pinned version and the selected tree
     */
    public RepositorySnapshot resolve(String rawUrl, GitHubToken token, RepositorySelection selection) {
        return resolveAndStore(GitHubRepositoryUrl.parse(rawUrl), token, selection);
    }

    /**
     * Resolves a repository to show its whole tree before publishing: nothing
     * is saved or stored, so the teacher can choose what students see.
     *
     * @param rawUrl URL as the teacher sent it
     * @param token the teacher's token, or {@code null} for a public repository
     * @return the version its ref points to and its whole tree
     */
    public RepositorySnapshot preview(String rawUrl, GitHubToken token) {
        return resolve(GitHubRepositoryUrl.parse(rawUrl), token, RepositorySelection.all());
    }

    /**
     * Resolves the ref of a published version again, to see where it points now.
     * A content inside its refresh cooldown is rejected before calling GitHub.
     *
     * @param contentId content being refreshed
     * @param version the version that was published
     * @return the version its ref points to today and its tree
     */
    public RepositorySnapshot resolveLatest(UUID contentId, RepositoryVersion version) {
        return resolveLatest(contentId, version, null);
    }

    /**
     * Resolves the ref of a published version again with the teacher's token.
     * When the repository is private its files are stored again, even at the
     * same commit, so the ones missing from the storage come back.
     *
     * @param contentId content being refreshed
     * @param version the version that was published
     * @param token the teacher's token, or {@code null} for a public repository
     * @return the version its ref points to today and its tree
     */
    public RepositorySnapshot resolveLatest(UUID contentId, RepositoryVersion version, GitHubToken token) {
        refreshGate.claim(contentId);
        return resolveAndStore(new GitHubRepositoryUrl(version.owner(), version.name(), version.ref()), token,
                trees.selectionOf(contentId));
    }

    /**
     * Reads the whole tree of the pinned commit again and keeps the new
     * selection of it, without moving the commit. Only those files of a private
     * repository are stored. It shares the cooldown of the refresh.
     *
     * @param contentId content whose selection changes
     * @param version the version that was published
     * @param token the teacher's token, or {@code null} for a public repository
     * @param selection the new selection
     * @return the same version and the newly selected tree
     */
    public RepositorySnapshot resolveSelection(UUID contentId, RepositoryVersion version, GitHubToken token,
                                               RepositorySelection selection) {
        refreshGate.claim(contentId);
        RepositorySnapshot snapshot;
        try {
            GitHubTree tree = github.tree(version.owner(), version.name(), version.commitSha(), token);
            Selected selected = select(tree, selection);
            snapshot = new RepositorySnapshot(new RepositoryVersion(version.owner(), version.name(), version.ref(),
                    version.commitSha(), version.description(), selected.truncated(), version.privateRepository()),
                    selected.entries());
        } catch (GitHubRepositoryException failure) {
            throw RepositoryErrors.fromGitHub(failure);
        }
        store(snapshot, token);
        return snapshot;
    }

    /**
     * @param contentId content identifier
     * @return its selection; the whole repository when it has none
     */
    public RepositorySelection selectionOf(UUID contentId) {
        return trees.selectionOf(contentId);
    }

    /**
     * Replaces the tree and the selection of a GITHUB_REPO at its commit.
     *
     * @param content content to change
     * @param snapshot its version and the newly selected tree
     * @param selection the new selection
     * @param actor user who changed it
     * @return the saved content
     */
    @Transactional
    public CourseContent reselect(CourseContent content, RepositorySnapshot snapshot, RepositorySelection selection,
                                  UUID actor) {
        trees.deleteTree(content.getId());
        trees.replaceSelection(content, selection);
        content.repin(snapshot.version(), actor);
        CourseContent saved = contents.save(content);
        trees.saveTree(saved, snapshot.entries());
        return saved;
    }

    /**
     * Saves a new GITHUB_REPO content together with its tree.
     *
     * @param content content built from the snapshot's version
     * @param tree files and folders to keep for it
     * @return the saved content
     */
    @Transactional
    public CourseContent save(CourseContent content, List<GitHubTree.Entry> tree) {
        return save(content, tree, RepositorySelection.all());
    }

    /**
     * Saves a new GITHUB_REPO content with its tree and the selection that
     * chose it, so a refresh applies it again.
     *
     * @param content content built from the snapshot's version
     * @param tree files and folders to keep for it
     * @param selection what the teacher chose to publish
     * @return the saved content
     */
    @Transactional
    public CourseContent save(CourseContent content, List<GitHubTree.Entry> tree, RepositorySelection selection) {
        CourseContent saved = contents.save(content);
        trees.saveTree(saved, tree);
        trees.saveSelection(saved, selection);
        return saved;
    }

    /**
     * Moves a GITHUB_REPO content to another commit, replacing its tree.
     *
     * @param content content to move
     * @param snapshot the new version and its tree
     * @param actor user who refreshed it
     * @return the saved content
     */
    @Transactional
    public CourseContent repin(CourseContent content, RepositorySnapshot snapshot, UUID actor) {
        trees.deleteTree(content.getId());
        content.repin(snapshot.version(), actor);
        CourseContent saved = contents.save(content);
        trees.saveTree(saved, snapshot.entries());
        return saved;
    }

    /**
     * Saves a copy of an existing GITHUB_REPO content: same version, same tree,
     * same selection, and no call to GitHub.
     *
     * @param content content built from the source's version
     * @param sourceContentId content whose tree is copied
     * @return the saved content
     */
    @Transactional
    public CourseContent copy(CourseContent content, UUID sourceContentId) {
        CourseContent saved = contents.save(content);
        trees.copy(sourceContentId, saved);
        return saved;
    }

    /**
     * Removes the cached files of a commit once no other content uses it. A
     * failure only leaves files behind, so it is logged and never thrown.
     *
     * @param version commit that one content stops using
     * @param contentId content that stops using it
     */
    public void releaseCache(RepositoryVersion version, UUID contentId) {
        if (contents.countOtherUsesOfCommit(contentId, version.owner(), version.name(), version.commitSha()) > 0) {
            return;
        }
        try {
            storage.deletePrefix(RepositoryFiles.cachePrefix(version));
        } catch (ResponseStatusException unavailable) {
            LOG.warn("Could not remove the cached files of a repository commit");
        }
    }

    private RepositorySnapshot resolveAndStore(GitHubRepositoryUrl url, GitHubToken token,
                                               RepositorySelection selection) {
        RepositorySnapshot snapshot = resolve(url, token, selection);
        store(snapshot, token);
        return snapshot;
    }

    private void store(RepositorySnapshot snapshot, GitHubToken token) {
        if (snapshot.version().isPrivate()) {
            try {
                privateFiles.fill(snapshot, token);
            } catch (GitHubRepositoryException failure) {
                throw RepositoryErrors.fromGitHub(failure);
            }
        }
    }

    // The selection is applied before the limits, so truncated only reports
    // what GitHub or the limits cut, never what the teacher left out.
    private RepositorySnapshot resolve(GitHubRepositoryUrl url, GitHubToken token, RepositorySelection selection) {
        try {
            GitHubRepositoryInfo info = github.repository(url.owner(), url.name(), token);
            String ref = url.ref() == null ? info.defaultBranch() : url.ref();
            String sha = github.commitSha(info.owner(), info.name(), ref, token);
            GitHubTree tree = github.tree(info.owner(), info.name(), sha, token);
            Selected selected = select(tree, selection);
            RepositoryVersion version = new RepositoryVersion(info.owner(), info.name(), ref, sha,
                    shortDescription(info.description()), selected.truncated(), info.privateRepository());
            return new RepositorySnapshot(version, selected.entries());
        } catch (GitHubRepositoryException failure) {
            throw RepositoryErrors.fromGitHub(failure);
        }
    }

    private Selected select(GitHubTree tree, RepositorySelection selection) {
        List<GitHubTree.Entry> selected = selection.apply(tree.entries());
        List<GitHubTree.Entry> kept = keptEntries(selected);
        if (!selection.isAll() && kept.stream().allMatch(GitHubTree.Entry::directory)) {
            throw RepositoryErrors.selectionEmpty();
        }
        return new Selected(kept, tree.truncated() || kept.size() < selected.size());
    }

    // Sorted by path a folder comes before what it holds, so cutting the list
    // never keeps a file without its folder. Paths that do not fit are dropped.
    private List<GitHubTree.Entry> keptEntries(List<GitHubTree.Entry> tree) {
        return tree.stream()
                .filter(entry -> entry.path().length() <= CourseContentRepositoryEntry.MAX_PATH_LENGTH)
                .sorted(Comparator.comparing(GitHubTree.Entry::path))
                .limit(maxEntries)
                .toList();
    }

    private static String shortDescription(String description) {
        return description == null || description.length() <= RepositoryVersion.MAX_DESCRIPTION_LENGTH
                ? description : description.substring(0, RepositoryVersion.MAX_DESCRIPTION_LENGTH);
    }

    /**
     * The part of a tree that is kept, and whether anything but the selection cut it.
     *
     * @param entries the kept files and folders
     * @param truncated whether GitHub or the limits left something out
     */
    private record Selected(List<GitHubTree.Entry> entries, boolean truncated) {
    }
}
