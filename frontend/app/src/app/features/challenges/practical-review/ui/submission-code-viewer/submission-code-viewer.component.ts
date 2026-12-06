import { NgTemplateOutlet } from '@angular/common';
import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  ElementRef,
  Injector,
  afterNextRender,
  computed,
  effect,
  inject,
  InjectionToken,
  input,
  model,
  output,
  resource,
  signal,
  untracked,
} from '@angular/core';

import {
  GenericAvatar,
  GenericBadge,
  GenericButton,
  GenericCallout,
  GenericCheckbox,
  GenericConfirmModal,
  GenericEmptyState,
  GenericIcon,
  GenericSearchField,
  GenericSegmented,
  GenericSkeleton,
  GenericTextarea,
} from '@2026-p4-fe/ui';

import { RegionalFormatService } from '../../../../../core/format';
import { I18nPort, TPipe } from '../../../../../core/i18n';

import {
  CodeCommentDraft,
  CodeReviewView,
  PublishedCodeComment,
  PublishedCommentRetract,
  PublishedCommentSave,
  ReviewError,
} from '../../data-access/code-review.models';
import {
  DiffFileStatus,
  SubmissionDiff,
  SubmissionFile,
} from '../../data-access/attempt-feedback.models';
import { ReadFailure } from '../../data-access/attempt-feedback.rules';
import {
  HunkRange,
  PatchRow,
  parseHunkHeader,
  parseUnifiedPatch,
} from '../../data-access/unified-patch';
import {
  CodeTokenizer,
  HighlightSource,
  SyntaxSpan,
  codeLanguageId,
  highlightRows,
  loadMonacoTokenizer,
  plainSpans,
} from './code-syntax';
import { HiddenGap, gapRevealed, gapTotal, hiddenGaps } from './hidden-gaps';
import { buildAuthoringTree } from '../../../practical-challenges/data-access/authoring-worktree';
import {
  AuthoringWorktreeComponent,
  AuthoringWorktreeStatus,
} from '../../../practical-challenges/ui/authoring-worktree/authoring-worktree.component';

/** `changes`: the diff against the starting template. `files`: the whole selected file. */
export type CodeView = 'changes' | 'files';

/** State of one on-demand read, independent from the grade and the feedback. */
export type CodeState = 'loading' | 'ready' | 'unavailable' | 'failed';

/** Why a read is not shown: `ReadFailure` comes from the HTTP status, the others from the data. */
export type CodeFailure = ReadFailure | 'noFiles' | 'notAvailable';

/** One box of the page: a changed file (changes view) or the selected file (files view). */
export interface CodeBox {
  readonly path: string;
  readonly previousPath: string | null;
  readonly status: DiffFileStatus | null;
  /** `null` in the files view, which shows no change counts. */
  readonly additions: number | null;
  readonly deletions: number | null;
  /** No patch and no change: a binary file, shown as `BIN`. */
  readonly binary: boolean;
  /** `null` when the patch is not shown (binary or too large). */
  readonly rows: readonly PatchRow[] | null;
}

/** A review comment as the viewer shows it: a draft (editable) or one already published. */
export interface ReviewCommentView {
  readonly commentId: string;
  readonly path: string;
  readonly startLine: number;
  readonly endLine: number;
  readonly body: string;
  readonly suggestion: string | null;
  readonly draft: boolean;
  readonly publishedAt: string | null;
  /** Edit counter of a published comment; 0 for a draft or one never edited. */
  readonly revision: number;
  readonly editedAt: string | null;
  /** Set once the author retracted it: shown muted, with no actions. */
  readonly retractedAt: string | null;
  /** Who wrote it; null when the answer does not say (the student's projection). */
  readonly reviewerId: string | null;
}

/** Name and photo of a reviewer, once the page has resolved the id. */
export interface ReviewerProfile {
  readonly name: string;
  readonly avatarUrl?: string;
}

/**
 * The comment being written: a new one on a line range (`commentId` null) or the edit of a draft.
 * It lives in the viewer until it is saved, so a failed save keeps the text.
 */
export interface ComposerState {
  readonly commentId: string | null;
  readonly path: string;
  readonly startLine: number;
  readonly endLine: number;
  readonly body: string;
  readonly suggesting: boolean;
  readonly suggestion: string;
  /** Revision of the published comment being edited; null for a new comment or a draft. */
  readonly expectedRevision: number | null;
}

/** What one box shows, in order: a hunk band, a code row, a "show more lines" control, a notice. */
type ViewItem =
  | { readonly kind: 'hunk'; readonly text: string }
  | { readonly kind: 'row'; readonly row: PatchRow; readonly spans: readonly SyntaxSpan[] }
  | { readonly kind: 'expander'; readonly gap: HiddenGap; readonly loading: boolean }
  | { readonly kind: 'notice' }
  | { readonly kind: 'comment'; readonly comment: ReviewCommentView }
  | { readonly kind: 'composer' };

/** Where a line of the file sits in the viewer, for "+" buttons and focus return. */
interface LineRef {
  readonly path: string;
  readonly line: number;
}

interface RenderedBox {
  readonly box: CodeBox;
  readonly items: readonly ViewItem[];
}

interface HighlightEntry {
  readonly rows: readonly PatchRow[];
  readonly spans: readonly SyntaxSpan[][];
}

/** Lines revealed by one "show more lines" click. */
const EXPAND_STEP = 20;

/** Resolves the code tokenizer; tests provide a stub so Monaco is never loaded in unit tests. */
export const CODE_TOKENIZER = new InjectionToken<() => Promise<CodeTokenizer>>('CODE_TOKENIZER', {
  providedIn: 'root',
  factory: (): (() => Promise<CodeTokenizer>) => loadMonacoTokenizer,
});

type BadgeTone = 'success' | 'danger' | 'neutral' | 'primary';

const TOTAL_SQUARES = 5;
let nextViewerId = 0;

/** Index of the last row, in view order, whose new line is not after `line`; -1 when none is. */
function anchorIndex(items: readonly ViewItem[], line: number): number {
  let found = -1;
  items.forEach((item, index) => {
    if (item.kind === 'row' && item.row.newLine !== null && item.row.newLine <= line) {
      found = index;
    }
  });
  return found;
}

/** Lines of a file as context rows, numbered from 1. A final line break adds no row. */
function linesOf(content: string): PatchRow[] {
  const lines = content.split('\n');
  if (lines[lines.length - 1] === '') lines.pop();
  return lines.map((text, index) => ({ kind: 'context', oldLine: null, newLine: index + 1, text }));
}

/**
 * Read-only viewer of the submission, in the shape of the "Files changed" page of GitHub: a
 * toolbar with the view toggle and the totals, a file filter and tree, and one box per file.
 * The `changes` view shows the diff against the starting template, with the lines between the
 * hunks behind "show more lines" controls; the `files` view shows the whole selected file. It
 * never edits, runs or opens the attempt; text goes to the DOM as text.
 *
 * Each code row carries `data-file`, `data-old-line` and `data-new-line`, so comments can be
 * anchored to a row later without changing the markup.
 */
@Component({
  selector: 'app-submission-code-viewer',
  imports: [
    GenericAvatar,
    GenericBadge,
    GenericButton,
    GenericCallout,
    GenericCheckbox,
    GenericConfirmModal,
    GenericEmptyState,
    GenericIcon,
    AuthoringWorktreeComponent,
    GenericSearchField,
    GenericSegmented,
    GenericSkeleton,
    GenericTextarea,
    NgTemplateOutlet,
    TPipe,
  ],
  templateUrl: './submission-code-viewer.component.html',
  styleUrl: './submission-code-viewer.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class SubmissionCodeViewerComponent {
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly i18n = inject(I18nPort);
  private readonly regional = inject(RegionalFormatService);
  private readonly viewerId = `submission-code-${nextViewerId++}`;
  private readonly loadTokenizer = inject(CODE_TOKENIZER);

  /** Selected view (two-way). The page opens on the changes. */
  readonly view = model<CodeView>('changes');
  readonly diff = input<SubmissionDiff | undefined>(undefined);
  readonly changesState = input.required<CodeState>();
  readonly changesFailure = input<CodeFailure | null>(null);
  readonly files = input<readonly SubmissionFile[]>([]);
  readonly filesState = input.required<CodeState>();
  readonly filesFailure = input<CodeFailure | null>(null);
  /** File shown in the files view; the first one when absent. */
  readonly selectedPath = input<string | null>(null);
  readonly languageCode = input<string>();

  /** Teacher mode: "+" on the lines and comment cards. Off for students. */
  readonly reviewable = input(false);
  /** The review of the attempt: the published rounds and, for a teacher, their own draft. */
  readonly review = input<CodeReviewView | null>(null);
  /** Resolved names and photos of the reviewers, by id. */
  readonly reviewers = input<ReadonlyMap<string, ReviewerProfile>>(new Map());
  /** A review request is in flight; the composer waits for it. */
  readonly reviewBusy = input(false);
  /** Failure of the last review request, if any; the page clears it when a request starts. */
  readonly reviewError = input<ReviewError | null>(null);
  /** Id of the signed-in user: only the author of a published comment may edit or retract it. */
  readonly currentUserId = input<string | null>(null);

  /**
   * A request from outside to comment a line: opens the composer there once its file is the one
   * shown in the files view. Each `seq` is handled once.
   */
  readonly commentRequest = input<{
    readonly path: string;
    readonly line: number;
    readonly seq: number;
    /** `compose` opens a composer on the line; `reveal` shows the comment that is already there. */
    readonly mode: 'compose' | 'reveal';
  } | null>(null);
  /** The comment just revealed from a link; it is outlined for a moment. */
  readonly revealedId = signal<string | null>(null);
  private revealTimer: ReturnType<typeof setTimeout> | undefined;
  private readonly clearRevealTimerOnDestroy = inject(DestroyRef).onDestroy(() =>
    clearTimeout(this.revealTimer),
  );

  readonly selected = output<string>();
  readonly retryChanges = output<void>();
  readonly retryFiles = output<void>();
  /** Emitted when "show more lines" needs the whole file and it has not been requested yet. */
  readonly filesNeeded = output<void>();
  /** Save of the composer: a new comment, or the edit of a draft (`commentId` set). */
  readonly commentSave = output<CodeCommentDraft>();
  readonly commentDelete = output<string>();
  /** Save of the composer on a published comment, with the revision the author saw. */
  readonly publishedCommentSave = output<PublishedCommentSave>();
  /** Confirmed retraction of a published comment of the caller. */
  readonly publishedCommentRetract = output<PublishedCommentRetract>();

  private readonly injector = inject(Injector);
  /** The comment being written, or `null` when no composer is open. */
  readonly composer = signal<ComposerState | null>(null);
  /** First line picked with "+", so shift+click can extend the range from it. */
  private readonly rangeAnchor = signal<LineRef | null>(null);
  /** Draft comment waiting for the confirmation before it is deleted. */
  readonly pendingDelete = signal<ReviewCommentView | null>(null);
  /** Published comment waiting for the confirmation before it is retracted. */
  readonly pendingRetract = signal<ReviewCommentView | null>(null);
  /** Published comment whose retraction was confirmed last: the failure notice goes in its thread. */
  private readonly retractingId = signal<string | null>(null);
  /** Action whose request is in flight, so the outcome closes the composer. */
  private pending: 'save' | null = null;

  /**
   * The summaries of the published rounds, newest first. They are shown on their own, above the
   * code, because a round may be published with a summary and no comment on any line.
   */
  readonly roundSummaries = computed(() =>
    (this.review()?.published ?? []).flatMap(round => {
      const summary = round.summary?.trim() ?? '';
      return summary === ''
        ? []
        : [{ summary, publishedAt: round.publishedAt, reviewerId: round.reviewerId ?? null }];
    }),
  );
  readonly saveError = computed(() => {
    const error = this.reviewError();
    return error?.action === 'save' || error?.action === 'editPublished' ? error : null;
  });
  /** Notice of a failed retraction: the confirmation is already closed, so the viewer says it. */
  readonly retractNotice = computed<string | null>(() => {
    const error = this.reviewError();
    return error?.action === 'retractPublished' ? this.errorKey(error) : null;
  });
  /** Id of the comment whose retraction failed, so its thread shows the notice. */
  readonly retractFailedId = computed<string | null>(() =>
    this.retractNotice() === null ? null : this.retractingId(),
  );
  /** Callout of the composer: any failure that is not a bad body or suggestion. */
  readonly saveNotice = computed<string | null>(() => {
    const error = this.saveError();
    if (!error) return null;
    const onFields =
      error.kind === 'validation' && error.fields.every(field => this.isBodyField(field));
    return onFields ? null : this.errorKey(error);
  });

  /** Comments of the attempt: the draft first, then the published rounds, newest first. */
  private readonly reviewComments = computed<readonly ReviewCommentView[]>(() => {
    const list = this.review();
    if (!list) return [];
    const draftReviewer = list.draft?.reviewerId ?? null;
    const draft = (list.draft?.comments ?? []).map(comment =>
      this.viewOf(comment, true, null, draftReviewer),
    );
    const published = list.published.flatMap(round =>
      round.comments.map(comment =>
        this.viewOf(comment, false, round.publishedAt, round.reviewerId ?? null),
      ),
    );
    return [...draft, ...published];
  });

  private handledCommentSeq = 0;
  private readonly openRequestedComment = effect(() => {
    const request = this.commentRequest();
    if (!request || this.view() !== 'files') return;
    const reveal = request.mode === 'reveal';
    if (!reveal && !this.reviewable()) return;
    if (reveal && this.review() === null) return;
    const rows = this.fileRows().get(request.path);
    if (!rows || rows.length === 0 || this.boxes()[0]?.path !== request.path) return;
    if (request.seq <= this.handledCommentSeq) return;
    untracked(() => {
      this.handledCommentSeq = request.seq;
      const line = Math.min(Math.max(request.line, 1), rows.length);
      if (reveal) {
        this.reveal(request.path, line);
        return;
      }
      this.rangeAnchor.set({ path: request.path, line });
      this.openNew(request.path, line, line);
      afterNextRender(
        () =>
          Array.from(this.host.nativeElement.querySelectorAll<HTMLElement>('[data-new-line]'))
            .find(
              element =>
                element.dataset['file'] === request.path &&
                element.dataset['newLine'] === String(line),
            )
            ?.scrollIntoView?.({ block: 'center' }),
        { injector: this.injector },
      );
    });
  });

  /**
   * Shows the comment of a link: scrolls to the one whose range holds the line (the exact start
   * line first), focuses it and outlines it for a moment. With no comment there, it scrolls to the
   * line. It never opens the composer.
   */
  private reveal(path: string, line: number): void {
    const inFile = this.reviewComments().filter(
      comment => comment.path === path && comment.startLine <= line && line <= comment.endLine,
    );
    const found = inFile.find(comment => comment.startLine === line) ?? inFile[0];
    const reduced =
      typeof window !== 'undefined' &&
      window.matchMedia?.('(prefers-reduced-motion: reduce)').matches;
    afterNextRender(
      () => {
        const root = this.host.nativeElement;
        const target = found
          ? Array.from(root.querySelectorAll<HTMLElement>('[data-comment-id]')).find(
              element => element.dataset['commentId'] === found.commentId,
            )
          : Array.from(root.querySelectorAll<HTMLElement>('[data-new-line]')).find(
              element =>
                element.dataset['file'] === path && element.dataset['newLine'] === String(line),
            );
        target?.scrollIntoView?.({ block: 'center', behavior: reduced ? 'auto' : 'smooth' });
        if (!found || !target) return;
        target.focus?.({ preventScroll: true });
        clearTimeout(this.revealTimer);
        this.revealedId.set(found.commentId);
        this.revealTimer = setTimeout(() => this.revealedId.set(null), 2000);
      },
      { injector: this.injector },
    );
  }

  /** Settles the save when its request ends: closes the composer, or keeps it on error. */
  private readonly settle = effect(() => {
    const busy = this.reviewBusy();
    const error = this.reviewError();
    untracked(() => {
      const action = this.pending;
      if (busy || action === null) return;
      this.pending = null;
      if (error === null) {
        this.closeComposer();
      }
    });
  });

  readonly filter = signal('');
  /** Boxes the reviewer folded (the "Visto" check or the chevron), keyed by `view:path`. */
  readonly folded = signal<ReadonlySet<string>>(new Set());
  /** Lines revealed per gap, by gap key. */
  readonly revealed = signal<Readonly<Record<string, number>>>({});
  /** Tree file last chosen in the changes view; the files view uses its selected file. */
  readonly activePath = signal<string | null>(null);

  readonly state = computed<CodeState>(() =>
    this.view() === 'changes' ? this.changesState() : this.filesState(),
  );
  readonly messageKey = computed(() => {
    const failure = this.view() === 'changes' ? this.changesFailure() : this.filesFailure();
    switch (failure) {
      case 'conflict':
        return 'practicalReview.code.noSubmission';
      case 'tooLarge':
        return 'practicalReview.code.tooLarge';
      case 'serviceDown':
        return 'practicalReview.code.serviceDown';
      case 'noFiles':
      case 'notAvailable':
        return 'practicalReview.code.notAvailable';
      default:
        return 'practicalReview.code.failed';
    }
  });
  readonly loadingKey = computed(() =>
    this.view() === 'changes'
      ? 'practicalReview.code.loadingChanges'
      : 'practicalReview.code.loading',
  );

  /** Lines of every loaded file, by path. The same arrays feed the highlighter and the rows. */
  private readonly fileRows = computed(
    () => new Map(this.files().map(file => [file.path, linesOf(file.content)] as const)),
  );

  private readonly changeBoxes = computed<CodeBox[]>(() =>
    (this.diff()?.files ?? []).map(file => ({
      path: file.path,
      previousPath: file.previousPath,
      status: file.status,
      additions: file.additions,
      deletions: file.deletions,
      binary: file.patch === null && file.additions === 0 && file.deletions === 0,
      rows: file.patch === null ? null : parseUnifiedPatch(file.patch),
    })),
  );
  private readonly fileBoxes = computed<CodeBox[]>(() =>
    this.files().map(file => ({
      path: file.path,
      previousPath: null,
      status: null,
      additions: null,
      deletions: null,
      binary: false,
      rows: this.fileRows().get(file.path) ?? [],
    })),
  );

  readonly totals = computed(() => {
    const files = this.diff()?.files ?? [];
    return {
      count: files.length,
      additions: files.reduce((sum, file) => sum + file.additions, 0),
      deletions: files.reduce((sum, file) => sum + file.deletions, 0),
    };
  });

  /** GitHub's five squares: green for additions, red for deletions, grey for the rest. */
  readonly squares = computed<string[]>(() => {
    const { additions, deletions } = this.totals();
    const total = additions + deletions;
    if (total === 0) return Array.from({ length: TOTAL_SQUARES }, () => 'neutral');
    const added = Math.round((TOTAL_SQUARES * additions) / total);
    const removed = Math.min(
      TOTAL_SQUARES - added,
      Math.round((TOTAL_SQUARES * deletions) / total),
    );
    return [
      ...Array.from({ length: added }, () => 'add'),
      ...Array.from({ length: removed }, () => 'del'),
      ...Array.from({ length: TOTAL_SQUARES - added - removed }, () => 'neutral'),
    ];
  });

  private readonly query = computed(() => this.filter().trim().toLowerCase());

  private matches(path: string): boolean {
    const query = this.query();
    return query === '' || path.toLowerCase().includes(query);
  }

  /** Boxes on the page: every matching change, or only the selected file. */
  readonly boxes = computed<CodeBox[]>(() => {
    if (this.view() === 'changes') return this.changeBoxes().filter(box => this.matches(box.path));
    const boxes = this.fileBoxes();
    const current = boxes.find(box => box.path === this.selectedPath()) ?? boxes[0];
    return current ? [current] : [];
  });

  /** The file the tree marks as current: the one shown in the files view, or the last clicked. */
  readonly activeFile = computed(() =>
    this.view() === 'files' ? (this.boxes()[0]?.path ?? null) : this.activePath(),
  );

  /** The tree lists the files of the view that match the filter, whichever one is selected. */
  /** Files of the view that match the filter, with their change status. */
  readonly treePaths = computed(() =>
    (this.view() === 'changes' ? this.changeBoxes() : this.fileBoxes())
      .filter(box => this.matches(box.path))
      .map(box => ({ path: box.path, status: box.status })),
  );

  /** Same nested worktree the challenge editor shows. */
  readonly worktree = computed(() =>
    buildAuthoringTree(this.treePaths().map(file => ({ path: file.path, content: '' }))),
  );

  /**
   * Statuses of the tree rows. The worktree only knows new, modified and deleted, so a RENAMED
   * file reads as "modified" in the tree; the header of its code box still says it was renamed.
   */
  readonly worktreeStatuses = computed<AuthoringWorktreeStatus[]>(() =>
    this.treePaths().flatMap(file => {
      if (!file.status) return [];
      const kind =
        file.status === 'ADDED' ? 'new' : file.status === 'REMOVED' ? 'deleted' : 'modified';
      return [{ path: file.path, kind }];
    }),
  );

  readonly treeTheme: 'vs-dark' | 'vs-light' =
    document.documentElement.dataset['theme'] === 'dark' ? 'vs-dark' : 'vs-light';

  readonly hasFiles = computed(() =>
    this.view() === 'changes' ? this.changeBoxes().length > 0 : this.fileBoxes().length > 0,
  );

  readonly viewOptions = computed(() => {
    this.i18n.lang();
    return [
      { value: 'files', label: this.i18n.t('practicalReview.code.view.files') },
      { value: 'changes', label: this.i18n.t('practicalReview.code.view.changes') },
    ];
  });

  /**
   * Text to highlight: the rows of every changed file (keyed `rows:`), and every loaded file
   * whole (keyed `file:`), so the lines the diff hides can be coloured too.
   */
  private readonly highlightSources = computed<HighlightSource[]>(() => {
    const diffSources = this.changeBoxes().flatMap(box =>
      box.rows
        ? [
            {
              path: `rows:${box.path}`,
              languageId: codeLanguageId(box.path, this.languageCode()),
              rows: box.rows,
            },
          ]
        : [],
    );
    const fileSources = [...this.fileRows()].map(([path, rows]) => ({
      path: `file:${path}`,
      languageId: codeLanguageId(path, this.languageCode()),
      rows,
    }));
    return [...diffSources, ...fileSources];
  });

  private readonly highlights = resource({
    params: () => this.highlightSources(),
    loader: async ({ params }): Promise<Map<string, HighlightEntry>> => {
      const entries = new Map<string, HighlightEntry>();
      for (const source of params) {
        entries.set(source.path, {
          rows: source.rows,
          spans: await highlightRows(source, this.loadTokenizer),
        });
      }
      return entries;
    },
  });

  /**
   * Spans computed for these exact rows, or `null` while they are not ready. Checking the rows
   * by identity keeps a result of another list (after a change of view) off the wrong text.
   */
  private highlightOf(
    key: string,
    rows: readonly PatchRow[] | undefined,
  ): readonly (readonly SyntaxSpan[])[] | null {
    if (!rows) return null;
    const entry = this.highlights.value()?.get(key);
    return entry?.rows === rows ? entry.spans : null;
  }

  /** The items of one box: the rows it shows, with the hidden lines around its hunks. */
  readonly rendered = computed<RenderedBox[]>(() =>
    this.boxes().map(box => ({ box, items: this.itemsOf(box) })),
  );

  private itemsOf(box: CodeBox): readonly ViewItem[] {
    return this.placeComments(box.path, this.codeItemsOf(box));
  }

  private codeItemsOf(box: CodeBox): readonly ViewItem[] {
    const rows = box.rows;
    if (rows === null) return [{ kind: 'notice' }];

    if (this.view() === 'files') {
      const spans = this.highlightOf(`file:${box.path}`, rows);
      return rows.map((row, index) => ({
        kind: 'row',
        row,
        spans: spans?.[index] ?? plainSpans(row.text),
      }));
    }

    const ranges = rows.filter(row => row.kind === 'hunk').map(row => parseHunkHeader(row.text));
    const hunks: HunkRange[] | null = ranges.every(range => range !== null)
      ? ranges.filter((range): range is HunkRange => range !== null)
      : null;
    const gaps = hunks ? hiddenGaps(hunks, box.path) : [];
    const fileLines = this.fileRows().get(box.path);
    const rowSpans = this.highlightOf(`rows:${box.path}`, rows);

    const items: ViewItem[] = [];
    let hunkIndex = 0;
    rows.forEach((row, index) => {
      if (row.kind === 'hunk') {
        const gap = gaps[hunkIndex];
        if (gap) items.push(...this.gapItems(gap, fileLines));
        hunkIndex += 1;
        items.push({ kind: 'hunk', text: row.text });
        return;
      }
      items.push({ kind: 'row', row, spans: rowSpans?.[index] ?? plainSpans(row.text) });
    });
    const trailing = gaps[gaps.length - 1];
    if (trailing) items.push(...this.gapItems(trailing, fileLines));
    return items;
  }

  /** Revealed lines of a gap, with its "show more" control on the side that is still hidden. */
  private gapItems(gap: HiddenGap, lines: readonly PatchRow[] | undefined): ViewItem[] {
    const fileLength = lines?.length ?? null;
    const total = gapTotal(gap, fileLength);
    if (total === 0) return [];
    const shown = this.revealed()[gap.key] ?? 0;

    const revealedLines: ViewItem[] = [];
    const range = gapRevealed(gap, shown, fileLength);
    if (range && lines) {
      const spans = this.highlightOf(`file:${gap.path}`, lines);
      for (let lineNo = range.from; lineNo <= range.to; lineNo += 1) {
        const line = lines[lineNo - 1];
        if (!line) continue;
        revealedLines.push({
          kind: 'row',
          row: { kind: 'context', oldLine: lineNo + gap.offset, newLine: lineNo, text: line.text },
          spans: spans?.[lineNo - 1] ?? plainSpans(line.text),
        });
      }
    }

    const hiddenLeft = total === null || total - shown > 0;
    const loading = !this.fileRows().has(gap.path) && this.filesState() === 'loading';
    const expander: ViewItem[] = hiddenLeft ? [{ kind: 'expander', gap, loading }] : [];
    return gap.revealFromEnd ? [...expander, ...revealedLines] : [...revealedLines, ...expander];
  }

  /** Reveals the next lines of a gap; loads the file first when it is not there yet. */
  expand(gap: HiddenGap): void {
    this.revealed.update(current => ({
      ...current,
      [gap.key]: (current[gap.key] ?? 0) + EXPAND_STEP,
    }));
    if (!this.fileRows().has(gap.path)) this.filesNeeded.emit();
  }

  /**
   * Puts the comments of this file, and the composer for a new one, after the row of their last
   * line. A line inside a hidden gap of the changes view takes the nearest visible row above it.
   */
  private placeComments(path: string, items: readonly ViewItem[]): readonly ViewItem[] {
    const entries: { readonly line: number; readonly item: ViewItem }[] = this.reviewComments()
      .filter(comment => comment.path === path)
      .sort((a, b) => a.startLine - b.startLine || a.endLine - b.endLine)
      .map(comment => ({ line: comment.endLine, item: { kind: 'comment', comment } }));
    const composer = this.composer();
    if (composer?.path === path && composer.commentId === null) {
      entries.push({ line: composer.endLine, item: { kind: 'composer' } });
    }
    if (entries.length === 0) return items;

    const slots = new Map<number, ViewItem[]>();
    for (const entry of entries) {
      const index = anchorIndex(items, entry.line);
      slots.set(index, [...(slots.get(index) ?? []), entry.item]);
    }
    const placed: ViewItem[] = [...(slots.get(-1) ?? [])];
    items.forEach((item, index) => placed.push(item, ...(slots.get(index) ?? [])));
    return placed;
  }

  private viewOf(
    comment: PublishedCodeComment,
    draft: boolean,
    publishedAt: string | null,
    reviewerId: string | null,
  ): ReviewCommentView {
    return {
      commentId: comment.commentId,
      path: comment.path,
      startLine: comment.startLine,
      endLine: comment.endLine,
      body: comment.body,
      suggestion: comment.suggestion,
      draft,
      publishedAt,
      revision: comment.revision ?? 0,
      editedAt: comment.editedAt ?? null,
      retractedAt: comment.retractedAt ?? null,
      reviewerId,
    };
  }

  /** Lines `start` to `end` of the submitted file, joined by line breaks. */
  private codeOf(path: string, start: number, end: number): string {
    const lines = this.fileRows().get(path);
    const texts: string[] = [];
    for (let line = start; line <= end; line += 1) {
      texts.push(lines?.[line - 1]?.text ?? this.diffRowText(path, line));
    }
    return texts.join('\n');
  }

  /** Text of a line the whole file does not give (a diff without the file loaded). */
  private diffRowText(path: string, line: number): string {
    const rows = this.changeBoxes().find(box => box.path === path)?.rows ?? [];
    return rows.find(row => row.newLine === line)?.text ?? '';
  }

  /** Original lines (-) and suggested lines (+) of a comment that has a suggestion. */
  suggestionDiff(comment: ReviewCommentView): { removed: string[]; added: string[] } {
    if (comment.suggestion === null) return { removed: [], added: [] };
    return {
      removed: this.codeOf(comment.path, comment.startLine, comment.endLine).split('\n'),
      added: comment.suggestion === '' ? [] : comment.suggestion.split('\n'),
    };
  }

  /** Whether a row of the file is inside the range the composer is writing. */
  inRange(path: string, line: number): boolean {
    const composer = this.composer();
    return (
      composer !== null &&
      composer.commentId === null &&
      composer.path === path &&
      line >= composer.startLine &&
      line <= composer.endLine
    );
  }

  /** "+" of a row: starts a comment on its line, or extends the range with shift. */
  onCommentTrigger(path: string, line: number, extend: boolean): void {
    const anchor = this.rangeAnchor();
    if (extend && anchor?.path === path) {
      this.openNew(path, Math.min(anchor.line, line), Math.max(anchor.line, line));
      return;
    }
    this.rangeAnchor.set({ path, line });
    this.openNew(path, line, line);
  }

  /** Opens the composer on a range, or moves it when it already writes a new comment there. */
  private openNew(path: string, startLine: number, endLine: number): void {
    const current = this.composer();
    if (current?.commentId === null && current.path === path) {
      this.composer.set({ ...current, startLine, endLine });
    } else if (this.canReplaceComposer()) {
      this.composer.set({
        commentId: null,
        path,
        startLine,
        endLine,
        body: '',
        suggesting: false,
        suggestion: '',
        expectedRevision: null,
      });
    }
    this.focusComposer();
  }

  /** Text typed in the composer is never dropped to open another one. */
  private canReplaceComposer(): boolean {
    const current = this.composer();
    return current === null || (current.commentId === null && !this.hasText(current));
  }

  startEdit(comment: ReviewCommentView): void {
    if (this.composer()?.commentId !== comment.commentId) {
      if (!this.canReplaceComposer()) {
        this.focusComposer();
        return;
      }
      this.composer.set({
        commentId: comment.commentId,
        path: comment.path,
        startLine: comment.startLine,
        endLine: comment.endLine,
        body: comment.body,
        suggesting: comment.suggestion !== null,
        suggestion: comment.suggestion ?? '',
        expectedRevision: comment.draft ? null : comment.revision,
      });
    }
    this.focusComposer();
  }

  /** Cancel or Esc: closes the composer and gives the focus back to the line it was for. */
  closeComposer(): void {
    const current = this.composer();
    this.composer.set(null);
    // A shift+click after a closed composer starts a new comment instead of reaching back to it.
    this.rangeAnchor.set(null);
    if (current) this.focusTrigger(current.path, current.endLine);
  }

  /** Asks first: a draft comment is removed only after the confirmation. */
  removeComment(comment: ReviewCommentView): void {
    this.pendingDelete.set(comment);
  }

  confirmDelete(): void {
    const comment = this.pendingDelete();
    this.pendingDelete.set(null);
    if (!comment) return;
    if (this.composer()?.commentId === comment.commentId) this.composer.set(null);
    this.commentDelete.emit(comment.commentId);
    this.focusTrigger(comment.path, comment.endLine);
  }

  cancelDelete(): void {
    this.pendingDelete.set(null);
  }

  /** A published comment is edited or retracted only by its author, and only while it stands. */
  canManage(comment: ReviewCommentView): boolean {
    const me = this.currentUserId();
    return (
      this.reviewable() &&
      !comment.draft &&
      comment.retractedAt === null &&
      me !== null &&
      comment.reviewerId === me
    );
  }

  /** Asks first: a published comment is retracted only after the confirmation. */
  askRetract(comment: ReviewCommentView): void {
    this.retractingId.set(null);
    this.pendingRetract.set(comment);
  }

  confirmRetract(): void {
    const comment = this.pendingRetract();
    this.pendingRetract.set(null);
    if (!comment) return;
    this.retractingId.set(comment.commentId);
    this.publishedCommentRetract.emit({
      commentId: comment.commentId,
      expectedRevision: comment.revision,
    });
  }

  cancelRetract(): void {
    this.pendingRetract.set(null);
  }

  isEditing(commentId: string): boolean {
    return this.composer()?.commentId === commentId;
  }

  setBody(body: string): void {
    this.composer.update(current => (current ? { ...current, body } : current));
  }

  setSuggestion(suggestion: string): void {
    this.composer.update(current => (current ? { ...current, suggestion } : current));
  }

  /** "Sugerir cambio" pre-fills the suggestion with the code of the lines; "Quitar" drops it. */
  toggleSuggestion(): void {
    this.composer.update(current => {
      if (!current) return current;
      if (current.suggesting) return { ...current, suggesting: false };
      const suggestion = this.codeOf(current.path, current.startLine, current.endLine);
      return { ...current, suggesting: true, suggestion };
    });
  }

  submitComposer(): void {
    const current = this.composer();
    if (!current || !this.hasText(current) || this.reviewBusy()) return;
    this.pending = 'save';
    if (current.expectedRevision !== null && current.commentId !== null) {
      this.publishedCommentSave.emit({
        commentId: current.commentId,
        expectedRevision: current.expectedRevision,
        values: {
          startLine: current.startLine,
          endLine: current.endLine,
          body: current.body.trim(),
          suggestion: current.suggesting ? current.suggestion : null,
        },
      });
      return;
    }
    this.commentSave.emit({
      commentId: current.commentId,
      path: current.path,
      startLine: current.startLine,
      endLine: current.endLine,
      body: current.body.trim(),
      suggestion: current.suggesting ? current.suggestion : null,
    });
  }

  composerTitle(composer: ComposerState): string {
    if (composer.commentId !== null) return this.i18n.t('practicalReview.code.review.editing');
    return composer.startLine === composer.endLine
      ? this.i18n.t('practicalReview.code.review.lineTitle', { line: composer.startLine })
      : this.i18n.t('practicalReview.code.review.rangeTitle', {
          start: composer.startLine,
          end: composer.endLine,
        });
  }

  /** Message under a composer field the backend rejected; empty when that field is fine. */
  fieldError(field: 'body' | 'suggestion'): string {
    const error = this.saveError();
    return error?.fields.includes(field)
      ? this.i18n.t(`practicalReview.code.review.fields.${field}`)
      : '';
  }

  canSubmit(composer: ComposerState): boolean {
    return this.hasText(composer) && !this.reviewBusy();
  }

  /** The reviewer's name once resolved; "Teacher" while unknown or for the student's projection. */
  reviewerName(reviewerId: string | null): string {
    return (
      (reviewerId ? this.reviewers().get(reviewerId)?.name : undefined) ??
      this.i18n.t('practicalReview.code.review.reviewer')
    );
  }

  reviewerAvatar(reviewerId: string | null): string | undefined {
    return reviewerId ? this.reviewers().get(reviewerId)?.avatarUrl : undefined;
  }

  publishedLabel(publishedAt: string | null): string {
    if (!publishedAt || Number.isNaN(new Date(publishedAt).getTime())) return '';
    const date = this.regional.date(publishedAt);
    return this.i18n.t('practicalReview.code.review.publishedOn', { date });
  }

  /** The line range a comment covers, for its card header. */
  lineLabel(comment: ReviewCommentView): string {
    return comment.startLine === comment.endLine
      ? this.i18n.t('practicalReview.code.review.lineTitle', { line: comment.endLine })
      : this.i18n.t('practicalReview.code.review.rangeTitle', {
          start: comment.startLine,
          end: comment.endLine,
        });
  }

  commentLineLabel(line: number): string {
    return this.i18n.t('practicalReview.code.review.commentLine', { line });
  }

  private hasText(composer: { readonly body: string }): boolean {
    return composer.body.trim() !== '';
  }

  private isBodyField(field: string): boolean {
    return field === 'body' || field === 'suggestion';
  }

  /** Translation of a failed save request, by its kind. */
  private errorKey(error: ReviewError): string {
    if (error.kind === 'conflict' && error.action !== 'save') {
      return 'practicalReview.code.review.errors.conflictPublished';
    }
    if (error.kind === 'conflict') {
      return 'practicalReview.code.review.errors.conflictSave';
    }
    return `practicalReview.code.review.errors.${error.kind}`;
  }

  private focusComposer(): void {
    afterNextRender(
      () =>
        this.host.nativeElement
          .querySelector<HTMLTextAreaElement>('[data-composer] textarea')
          ?.focus(),
      { injector: this.injector },
    );
  }

  /** Focuses the "+" of a line once the view has rendered again. */
  private focusTrigger(path: string, line: number): void {
    afterNextRender(
      () => {
        const trigger = Array.from(
          this.host.nativeElement.querySelectorAll<HTMLElement>('[data-comment-trigger]'),
        ).find(
          element =>
            element.dataset['commentFile'] === path &&
            element.dataset['commentLine'] === String(line),
        );
        // The  is a kit component; its native button takes the focus.
        (trigger?.querySelector<HTMLElement>('button') ?? trigger)?.focus();
      },
      { injector: this.injector },
    );
  }

  bodyId(index: number): string {
    return `${this.viewerId}-body-${index}`;
  }

  isFolded(path: string): boolean {
    return this.folded().has(this.foldKey(path));
  }

  setFolded(path: string, folded: boolean): void {
    const key = this.foldKey(path);
    this.folded.update(current => {
      const next = new Set(current);
      if (folded) next.add(key);
      else next.delete(key);
      return next;
    });
  }

  toggleFolded(path: string): void {
    this.setFolded(path, !this.isFolded(path));
  }

  /**
   * Tree click: selects the file in the files view, scrolls to its box in the changes view. The
   * tree also reports folders (a click that folds or unfolds one, a segment of a compressed chain
   * such as `src/main`): those are not files of the view and change nothing.
   */
  jump(path: string): void {
    if (!this.treePaths().some(file => file.path === path)) return;
    this.activePath.set(path);
    if (this.view() === 'files') {
      this.selected.emit(path);
      return;
    }
    const box = Array.from(
      this.host.nativeElement.querySelectorAll<HTMLElement>('[data-file]'),
    ).find(element => element.dataset['file'] === path);
    box?.scrollIntoView?.({ block: 'start' });
  }

  setView(value: string): void {
    if (value === 'changes' || value === 'files') this.view.set(value);
  }

  retry(): void {
    if (this.view() === 'changes') this.retryChanges.emit();
    else this.retryFiles.emit();
  }

  statusKeyOf(status: DiffFileStatus): string {
    return `practicalReview.code.status.${status}`;
  }

  toneOf(status: DiffFileStatus): BadgeTone {
    switch (status) {
      case 'ADDED':
        return 'success';
      case 'REMOVED':
        return 'danger';
      case 'RENAMED':
        return 'primary';
      default:
        return 'neutral';
    }
  }

  signOf(kind: PatchRow['kind']): string {
    if (kind === 'add') return '+';
    if (kind === 'del') return '-';
    return ' ';
  }

  private foldKey(path: string): string {
    return `${this.view()}:${path}`;
  }
}
