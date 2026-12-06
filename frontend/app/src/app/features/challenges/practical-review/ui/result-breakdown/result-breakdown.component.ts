import { NgTemplateOutlet } from '@angular/common';
import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  afterRenderEffect,
  computed,
  effect,
  inject,
  input,
  linkedSignal,
  output,
  signal,
  untracked,
  viewChild,
  viewChildren,
} from '@angular/core';

import {
  GenericBadge,
  GenericButton,
  GenericButtonStyle,
  GenericCallout,
  GenericConfirmModal,
  GenericDataList,
  GenericDataValue,
  GenericDisclosure,
  GenericDropdown,
  GenericIcon,
  GenericIconButton,
  GenericInput,
  GenericTextarea,
  type GenericDataItem,
  type GenericMenuItem,
} from '@2026-p4-fe/ui';

import { RegionalFormatService } from '../../../../../core/format';
import { I18nParams, I18nPort, TPipe } from '../../../../../core/i18n';

import {
  BreakdownRow,
  BreakdownRowState,
  BreakdownSuite,
  ResultBreakdown,
} from '../../data-access/attempt-feedback.rules';
import { FeedbackSeverity } from '../../data-access/attempt-feedback.models';
import {
  FeedbackAckSnapshot,
  GradeCriterionScore,
  GradeDimensionScore,
  GradeRectificationChange,
  RectificationDraft,
  RectificationPublicationRequest,
  ScoreAckSnapshot,
} from '../../data-access/code-review.models';
import { breakdownRowName, rowNamers } from '../../data-access/breakdown-row-name';
import { feedbackLanguageNote, nonBlank } from '../../data-access/feedback-language';
import { findingLocation, findingText } from '../../data-access/finding-text';
import {
  RectificationPublishDecision,
  RectificationPublishModalComponent,
} from '../rectification-publish-modal/rectification-publish-modal.component';
import { parseQuality } from '../../data-access/grade-adjustment.rules';
import { RubricWeightSliderComponent } from '../../../practical-challenges/ui/rubric-weight-slider/rubric-weight-slider.component';
import { breakdownColor } from './breakdown-colors';

/** Lines of evidence a row shows before "show more"; the rest stays one click away. */
const VISIBLE_LINES = 4;

/** Approximate characters that fit on one line of the feedback textarea (its column width). */
const CHARS_PER_ROW = 90;
const FEEDBACK_MIN_ROWS = 2;
const FEEDBACK_MAX_ROWS = 16;

/** Keeps a preview number to two decimals, the precision a criterion score is stored with. */
const roundTwo = (value: number): number => Math.round(value * 100) / 100;

/** Strict decimal pattern: optional sign, digits, optional decimal part with dot or comma. */
const DECIMAL_INPUT_PATTERN = /^-?\d+(?:[.,]\d+)?$/;

type NumberValidationError = 'required' | 'invalid' | 'range' | 'precision';

type NumberValidationResult =
  | { readonly valid: true; readonly value: number }
  | { readonly valid: false; readonly error: NumberValidationError };

function validateBoundedDecimal(
  raw: string,
  min: number,
  max: number,
  maxDecimals: number | null = 2,
): NumberValidationResult {
  const trimmed = raw.trim();
  if (trimmed === '') return { valid: false, error: 'required' };
  if (!DECIMAL_INPUT_PATTERN.test(trimmed)) return { valid: false, error: 'invalid' };
  const normalized = trimmed.replace(',', '.');
  const parsed = Number(normalized);
  if (!Number.isFinite(parsed)) return { valid: false, error: 'invalid' };
  if (parsed < min || parsed > max) return { valid: false, error: 'range' };
  if (maxDecimals !== null) {
    const dotIndex = normalized.indexOf('.');
    if (dotIndex >= 0 && normalized.length - dotIndex - 1 > maxDecimals) {
      return { valid: false, error: 'precision' };
    }
  }
  return { valid: true, value: parsed };
}

/** Matches the 3 exact Spanish backend deterministic explanation variants with optional evidence suffix. */
const SPANISH_AUTO_FEEDBACK_RE =
  /^(?:El criterio no se cumple|El criterio se cumple plenamente|El criterio se cumple parcialmente) \(\d+(?:[.,]\d+)? de 100\)\.( Qué se encontró:[\s\S]*)?$/;

type AutoFeedbackVariant = 'none' | 'full' | 'partial';

function autoFeedbackVariantFor(score: number): AutoFeedbackVariant {
  if (score <= 0) return 'none';
  if (score >= 100) return 'full';
  return 'partial';
}

function escapeRegExp(value: string): string {
  return value.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');
}

function spanishAutoFeedbackSentence(variant: AutoFeedbackVariant, formattedScore: string): string {
  switch (variant) {
    case 'none':
      return `El criterio no se cumple (${formattedScore} de 100).`;
    case 'full':
      return `El criterio se cumple plenamente (${formattedScore} de 100).`;
    case 'partial':
      return `El criterio se cumple parcialmente (${formattedScore} de 100).`;
  }
}

interface EditingState {
  readonly id: string;
  /** Canonical score text (0..100, up to 2 decimals) edited by the teacher. */
  readonly scoreText: string;
  /** Contribution text shown in the contribution box. */
  readonly contributionText: string;
  /** Raw manual explanation draft, or initial text before any score/feedback edit. */
  readonly feedback: string;
  /** Whether the teacher explicitly touched the score/contribution controls. */
  readonly scoreDirty: boolean;
  /** Whether explanation derives automatically from `lastValidScore` or keeps manual text. */
  readonly feedbackMode: 'auto' | 'manual';
  /** Last valid canonical score (0..100) used to derive auto-feedback without reacting to invalid input. */
  readonly lastValidScore: number;
  /** Whether a valid score edit occurred in this session to trigger auto-feedback derivation. */
  readonly scoreEditedInSession: boolean;
  /** Literal ` Qué se encontró:...` suffix preserved from recognized auto-feedback. */
  readonly evidenceSuffix: string;
}

interface SavedRowEdit {
  readonly score: number;
  readonly scoreChanged: boolean;
  readonly feedback: string;
  readonly feedbackChanged: boolean;
}

/** Prefix of every text of the breakdown. */
const KEY = 'practicalReview.resultBreakdown';

/** Columns of the table, in order; the numeric ones are right-aligned. */
const COLUMNS = ['name', 'weight', 'score', 'contribution'] as const;
const NUMERIC_COLUMNS: ReadonlySet<string> = new Set(['weight', 'contribution']);
/** The name is not sortable: only the figures are. */
const SORTABLE_COLUMNS: ReadonlySet<string> = new Set(['weight', 'score', 'contribution']);

const SEVERITY_TONES: Readonly<Record<string, 'danger' | 'gold' | 'primary'>> = {
  ERROR: 'danger',
  WARNING: 'gold',
  INFO: 'primary',
};

/** Colour of a component that did not score, so its state reads without relying on text alone. */
const COMPONENT_TONES: Readonly<Record<string, 'danger' | 'gold' | 'neutral'>> = {
  doesNotScore: 'neutral',
  failedCompile: 'danger',
  timedOut: 'gold',
  outOfMemory: 'gold',
  unknown: 'neutral',
};

/** One line of "what we found": a measurement, a published explanation or a finding. */
import { CodeCommentCardComponent } from '../code-comment-card/code-comment-card.component';
import {
  CodeCommentSegment,
  formatCodeCommentLink,
  splitCodeCommentLinks,
} from './code-comment-link';

/** An inline comment of the attempt that the teacher can link from a feedback text. */
export interface CodeCommentRef {
  readonly path: string;
  readonly startLine: number;
  readonly endLine: number;
  readonly body: string;
  readonly draft: boolean;
}

interface LineView {
  readonly key: string;
  readonly text: string;
  readonly location: string | null;
  /** File and line of a finding, when it points at the code. */
  readonly file: string | null;
  readonly line: number | null;
  /** The feedback text split around its code-comment links; null when it has none. */
  readonly segments: readonly CodeCommentSegment[] | null;
  /** Severity of a finding; null for measurements. */
  readonly severity: FeedbackSeverity | null;
  readonly tone: 'danger' | 'gold' | 'primary' | null;
}

/** Whether a row met its minimum (`success`), stayed under it (`danger`), or has none. */
type RowTone = 'success' | 'danger' | null;

/** One component of a run graded in parts: its name, its state and the points it earned. */
interface ComponentView {
  readonly id: string;
  readonly state: string;
  /** What happened to it, or null when it was graded normally and its points say it. */
  readonly stateText: string | null;
  readonly tone: 'danger' | 'gold' | 'neutral' | null;
  readonly pointsText: string | null;
  readonly lines: readonly LineView[];
}

/** Column the table can be ordered by, and which way: biggest first, or smallest first. */
interface SortState {
  readonly key: string;
  readonly direction: 'asc' | 'desc';
}

/** One column header of the table. */
interface ColumnView {
  readonly key: string;
  readonly header: string;
  readonly numeric: boolean;
  readonly sortable: boolean;
}

interface RowView {
  readonly id: string;
  readonly name: string;
  readonly row: BreakdownRow;
  readonly tone: RowTone;
  /** Colour of the row: its dot here and its segment in the summary bar. */
  readonly color: string;
  readonly stateText: string | null;
  /** When the AI tries a pending criterion again; null when it is not pending or no try is set. */
  readonly nextAttemptText: string | null;
  readonly scoreText: string | null;
  readonly originalScoreText: string | null;
  readonly weightText: string | null;
  readonly contributionText: string | null;
  readonly originalContributionText: string | null;
  readonly description: string | null;
  readonly scoringGuidance: string | null;
  readonly strengths: readonly string[];
  readonly improvements: readonly string[];
  readonly feedbackLanguageNote: string | null;
  readonly lines: readonly LineView[];
  /** Components of the run, when the correction graded it in parts. */
  readonly components: readonly ComponentView[];
  readonly facts: GenericDataItem[];
  readonly graderText: string | null;
  readonly graderHelp: string | null;
  /** Why the row has no usable score, in the reader's language; null when the back gave no reason. */
  readonly reasonText: string | null;
  /** The row shows a saved teacher preview that was not published yet. */
  readonly unpublished?: boolean;
}

/**
 * How the result of the attempt was computed: one row per evaluation with its weight, what it
 * scored and the points it added, and under each row the evidence the correction reported and the
 * account that turns the score into points. Every number comes from the back as is.
 *
 * The table is drawn here, as in the mock, because `GenericTable` has no footer row, row dot nor
 * in-place detail yet (ui-kit#270).
 */
@Component({
  selector: 'app-result-breakdown',
  imports: [
    GenericBadge,
    GenericButton,
    GenericButtonStyle,
    GenericCallout,
    GenericConfirmModal,
    GenericDataList,
    GenericDataValue,
    GenericDisclosure,
    GenericDropdown,
    GenericIcon,
    GenericIconButton,
    GenericInput,
    NgTemplateOutlet,
    GenericTextarea,
    CodeCommentCardComponent,
    RectificationPublishModalComponent,
    RubricWeightSliderComponent,
    TPipe,
  ],
  templateUrl: './result-breakdown.component.html',
  styleUrl: './result-breakdown.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ResultBreakdownComponent {
  private static nextInstanceId = 0;

  private readonly i18n = inject(I18nPort);
  private readonly namers = rowNamers(this.i18n);
  private readonly regional = inject(RegionalFormatService);
  private readonly hostElement = inject(ElementRef) as ElementRef<HTMLElement>;

  /** Stable DOM id for the table body referenced by the session-wide expand/collapse toggle. */
  readonly tableBodyId = `result-breakdown-rows-${++ResultBreakdownComponent.nextInstanceId}`;
  /** Stable DOM id for the screen-reader description of the final-grade input. */
  readonly finalGradeHelpId = `${this.tableBodyId}-final-grade-help`;

  readonly breakdown = input.required<ResultBreakdown>();
  readonly teacherPreview = input(false);
  /** The page can open the code to comment it (a teacher with a reviewable repository). */
  readonly codeCommentable = input(false);
  /** The code tab can be opened from a link in a feedback text (teacher or student). */
  readonly codeViewable = input(false);
  /** Every inline comment of the attempt, to link from a feedback text. */
  readonly codeComments = input<readonly CodeCommentRef[]>([]);
  readonly expectedRevision = input<number | null>(null);
  readonly rectificationBusy = input(false);
  readonly feedbackBusy = input(false);
  readonly criteriaEditingDisabled = input(false);
  readonly editableFeedbackIds = input<readonly string[]>([]);
  readonly rectificationReset = input(0);
  readonly startEditingRequest = input(0);
  readonly acknowledgedScores = input<ScoreAckSnapshot | null>(null);
  readonly acknowledgedFeedback = input<FeedbackAckSnapshot | null>(null);
  readonly draftChange = output<RectificationDraft | null>();
  /** The teacher published the saved rubric edits, with the reason when scores changed. */
  readonly publicationRequested = output<RectificationPublicationRequest>();
  /** A link in a feedback text asks to show its comment in the code. */
  readonly codeCommentOpen = output<{ readonly path: string; readonly line: number }>();
  /** The teacher asks to comment the code at a finding's file and line. */
  readonly codeCommentRequest = output<{
    readonly path: string;
    readonly line: number | null;
  }>();
  /** Whether the attempt met the required minimums of its plan; only `false` lets the teacher waive them. */
  readonly requiredMinimumsMet = input<boolean | null>(null);
  /** The grade in force waived the minimums, so a new rectification starts with the waiver checked. */
  readonly minimumsWaived = input(false);
  readonly publishOpen = signal(false);
  /** The grade in force when it comes from a global adjustment: the final grade starts there. */
  readonly globalGrade = input<number | null>(null);
  /** The grade the automatic correction gave, for the dialog that publishes the rectification. */
  readonly aiGrade = input<number | null>(null);
  readonly editingSessionChange = output<boolean>();

  readonly anyEditorBusy = computed(() => this.rectificationBusy() || this.feedbackBusy());

  /** Working copies for the global editing session, keyed by row id. */
  readonly editingRows = linkedSignal<number, ReadonlyMap<string, EditingState>>({
    source: () => this.rectificationReset(),
    computation: () => new Map<string, EditingState>(),
  });
  /** Row IDs expanded during the active editing session, independent of working copies. */
  private readonly sessionOpenIds = linkedSignal<number, ReadonlySet<string>>({
    source: () => this.rectificationReset(),
    computation: () => new Set<string>(),
  });
  readonly isEditingSession = computed(() => this.editingRows().size > 0);
  readonly allRowsExpanded = computed(() => {
    if (!this.isEditingSession()) return false;
    const rows = this.sortedViews();
    return rows.length > 0 && rows.every(item => this.sessionOpenIds().has(item.id));
  });

  private lastStartEditingRequest = 0;

  constructor() {
    effect(() => {
      const open = this.isEditingSession();
      this.editingSessionChange.emit(open);
    });
    effect(() => {
      this.draftChange.emit(this.rectificationDraft());
    });
    effect(() => {
      const request = this.startEditingRequest();
      if (request > 0 && request !== this.lastStartEditingRequest) {
        this.lastStartEditingRequest = request;
        untracked(() => this.startEditingAll());
      }
    });
  }
  /** Saved row edits awaiting publication; selective acknowledgement preserves newer local edits. */
  readonly savedPreviews = linkedSignal<
    {
      readonly full: number;
      readonly scoreAck: ScoreAckSnapshot | null;
      readonly feedbackAck: FeedbackAckSnapshot | null;
    },
    Map<string, SavedRowEdit>
  >({
    source: () => ({
      full: this.rectificationReset(),
      scoreAck: this.acknowledgedScores(),
      feedbackAck: this.acknowledgedFeedback(),
    }),
    computation: (source, previous) => {
      if (source.full !== previous?.source.full) {
        return new Map<string, SavedRowEdit>();
      }
      const next = new Map(previous.value);
      const rows = this.breakdown().rows;

      if (source.scoreAck && source.scoreAck.seq !== previous?.source.scoreAck?.seq) {
        for (const [id, entry] of next.entries()) {
          if (!entry.scoreChanged) continue;
          if (source.scoreAck.scores[id] !== entry.score) continue;
          const row = rows.find(item => item.id === id);
          const originalScore = row ? this.originalRow(row).score : null;
          if (!entry.feedbackChanged) {
            next.delete(id);
          } else {
            next.set(id, {
              ...entry,
              score: originalScore ?? 0,
              scoreChanged: false,
            });
          }
        }
      }

      if (source.feedbackAck && source.feedbackAck.seq !== previous?.source.feedbackAck?.seq) {
        for (const [id, entry] of next.entries()) {
          if (!entry.feedbackChanged) continue;
          if (source.feedbackAck.feedback[id] !== entry.feedback) continue;
          const row = rows.find(item => item.id === id);
          const originalFeedback = row ? (this.originalRow(row).feedback ?? '') : '';
          if (!entry.scoreChanged) {
            next.delete(id);
          } else {
            next.set(id, {
              ...entry,
              feedback: originalFeedback,
              feedbackChanged: false,
            });
          }
        }
      }

      return next;
    },
  });

  /**
   * Whether the row's numeric score has an editable control in the table (applicable
   * criteria/dimensions with positive weight and an available score, unless capability is disabled).
   * Remains true in direct mode so the table input stays visible and disabled.
   */
  hasScoreControl(row: BreakdownRow): boolean {
    return (
      this.teacherPreview() &&
      !this.criteriaEditingDisabled() &&
      this.variant() === 'result' &&
      row.state !== 'notApplicable' &&
      row.weight !== null &&
      row.weight > 0 &&
      row.score !== null
    );
  }

  private readonly codeCommentsOrdered = computed(() =>
    [...this.codeComments()].sort((a, b) => Number(a.draft) - Number(b.draft)),
  );
  /** Entries of the "+ Comentario inline" menu: published comments first, then the draft ones. */
  readonly codeCommentItems = computed<GenericMenuItem[]>(() => {
    this.i18n.lang();
    return this.codeCommentsOrdered().map((comment, index) => {
      const file = comment.path.split('/').pop() ?? comment.path;
      const lines =
        comment.endLine > comment.startLine
          ? `L${comment.startLine}–${comment.endLine}`
          : `L${comment.startLine}`;
      const body = comment.body.replace(/\s+/g, ' ').trim();
      const excerpt = body.length > 50 ? `${body.slice(0, 50)}…` : body;
      const draft = comment.draft ? this.t('codeLinks.draft') : '';
      return { id: String(index), label: `${file} · ${lines} — "${excerpt}"${draft}` };
    });
  });

  /** Appends the link of the picked comment to the feedback text of a row, on its own line. */
  addCodeCommentLink(rowId: string, menuItem: GenericMenuItem): void {
    const comment = this.codeCommentsOrdered()[Number(menuItem.id)];
    if (!comment) return;
    const file = comment.path.split('/').pop() ?? comment.path;
    const token = formatCodeCommentLink(
      `${this.t('codeLinks.linkLabel')} · ${file} L${comment.startLine}`,
      comment.path,
      comment.startLine,
      comment.endLine,
    );
    const current = this.effectiveFeedback(rowId);
    const separator = current === '' || current.endsWith('\n') ? '' : '\n';
    this.changePreview(rowId, { feedback: `${current}${separator}${token}` });
  }

  /** Whether the row's numeric score can currently be edited (disabled in direct mode). */
  canEditScore(row: BreakdownRow): boolean {
    return !this.directMode() && this.hasScoreControl(row);
  }

  /**
   * Whether the row's textual explanation can be edited and published via `grading-feedback`.
   * Dimensions and criteria without a published `gradingFeedback` entry cannot be edited here.
   */
  canEditFeedback(row: BreakdownRow): boolean {
    if (!this.teacherPreview() || this.variant() !== 'result') return false;
    if (this.breakdown().kind !== 'criteria') return false;
    return this.editableFeedbackIds().includes(row.id);
  }

  /** Whether the row can open the inline editor for score, explanation, or both. */
  canEditRow(row: BreakdownRow): boolean {
    return this.hasScoreControl(row) || this.canEditFeedback(row);
  }

  /**
   * Effective correctness score in a `dimensions` breakdown, considering saved edits (or the live
   * edited `CORRECTNESS` row when computing `studentPreview`).
   */
  private effectiveCorrectnessState(includeLiveEditing = false): {
    threshold: number | null;
    score: number | null;
    below: boolean;
  } {
    if (this.breakdown().kind !== 'dimensions') {
      return { threshold: null, score: null, below: false };
    }
    const correctness = this.breakdown().rows.find(r => r.id === 'CORRECTNESS');
    if (correctness?.minimum === undefined || correctness.minimum === null) {
      return { threshold: null, score: null, below: false };
    }
    const savedCorrectness = this.savedPreviews().get('CORRECTNESS');
    let score = savedCorrectness?.scoreChanged ? savedCorrectness.score : correctness.score;
    if (includeLiveEditing) {
      const editing = this.editingRows().get('CORRECTNESS');
      if (editing) {
        const parsed = validateBoundedDecimal(editing.scoreText, 0, 100, 2);
        if (parsed.valid) score = parsed.value;
      }
    }
    return {
      threshold: correctness.minimum,
      score,
      below: score !== null && score < correctness.minimum,
    };
  }

  /** Whether a non-CORRECTNESS dimension is currently capped because CORRECTNESS < threshold. */
  isRowCapped(row: BreakdownRow, includeLiveEditing = false): boolean {
    if (this.breakdown().kind !== 'dimensions' || row.id === 'CORRECTNESS') return false;
    return this.effectiveCorrectnessState(includeLiveEditing).below;
  }

  editingRow(id: string): EditingState | undefined {
    return this.editingRows().get(id);
  }

  /**
   * Effective explanation per editing row, derived from `lastValidScore` when in auto mode and
   * editable, or from the teacher's manual draft otherwise. Shared by the textarea,
   * `studentPreviewFor`, `saveAllPreviews`, and `publicationRequested`.
   */
  readonly effectiveFeedbackMap = computed<ReadonlyMap<string, string>>(() => {
    this.i18n.lang();
    this.regional.numberLocale();
    const rows = this.breakdown().rows;
    const result = new Map<string, string>();
    for (const [id, entry] of this.editingRows().entries()) {
      const row = rows.find(item => item.id === id);
      if (
        entry.feedbackMode === 'auto' &&
        entry.scoreEditedInSession &&
        row &&
        this.canEditFeedback(row)
      ) {
        result.set(id, this.formatAutoFeedback(entry.lastValidScore, entry.evidenceSuffix));
      } else {
        result.set(id, entry.feedback);
      }
    }
    return result;
  });

  effectiveFeedback(id: string): string {
    return this.effectiveFeedbackMap().get(id) ?? '';
  }

  /**
   * Rows the feedback textarea needs to show its whole text, clamped so a long text scrolls
   * instead of growing the editor without limit. The kit textarea has no auto-size option.
   */
  feedbackRows(text: string): number {
    const needed = text
      .split('\n')
      .reduce((total, line) => total + Math.max(1, Math.ceil(line.length / CHARS_PER_ROW)), 0);
    return Math.min(FEEDBACK_MAX_ROWS, Math.max(FEEDBACK_MIN_ROWS, needed));
  }

  private parseAutoFeedback(text: string): { readonly evidenceSuffix: string } | null {
    const spanishMatch = SPANISH_AUTO_FEEDBACK_RE.exec(text);
    if (spanishMatch) {
      return { evidenceSuffix: spanishMatch[1] ?? '' };
    }
    const variants: readonly AutoFeedbackVariant[] = ['none', 'full', 'partial'];
    for (const variant of variants) {
      const template = this.t(`editor.autoFeedback.${variant}`, { score: '__SCORE__' });
      // i18n-exempt: literal evidence marker emitted by the backend, matched not displayed
      const pattern = `^${escapeRegExp(template).replace('__SCORE__', '\\d+(?:[.,]\\d+)?')}( Qué se encontró:[\\s\\S]*)?$`;
      const match = new RegExp(pattern).exec(text);
      if (match) {
        return { evidenceSuffix: match[1] ?? '' };
      }
    }
    return null;
  }

  private formatAutoFeedback(score: number, evidenceSuffix: string): string {
    const rounded = roundTwo(score);
    const variant = autoFeedbackVariantFor(rounded);
    const formattedScore = this.regional.number(rounded, '1.0-2');
    return `${this.t(`editor.autoFeedback.${variant}`, { score: formattedScore })}${evidenceSuffix}`;
  }

  private matchesCurrentAutoFeedback(text: string, score: number, evidenceSuffix: string): boolean {
    if (!text.endsWith(evidenceSuffix)) return false;
    const rounded = roundTwo(score);
    if (text === this.formatAutoFeedback(rounded, evidenceSuffix)) return true;
    const variant = autoFeedbackVariantFor(rounded);
    const rawNumber = String(rounded);
    const dotSpanish = `${spanishAutoFeedbackSentence(variant, rawNumber)}${evidenceSuffix}`;
    const commaSpanish = `${spanishAutoFeedbackSentence(variant, rawNumber.replace('.', ','))}${evidenceSuffix}`;
    return text === dotSpanish || text === commaSpanish;
  }

  /** Rows whose student preview is expanded while they are being edited. */
  readonly studentPreviewOpen = signal<ReadonlySet<string>>(new Set());

  toggleStudentPreview(id: string): void {
    this.studentPreviewOpen.update(open => {
      const next = new Set(open);
      if (!next.delete(id)) next.add(id);
      return next;
    });
  }

  isStudentPreviewOpen(id: string): boolean {
    return this.studentPreviewOpen().has(id);
  }

  isEditingRow(id: string): boolean {
    return this.editingRows().has(id);
  }

  /** Opens a single global editing session across all editable rows without HTTP calls. */
  startEditingAll(): void {
    if (this.anyEditorBusy() || this.isEditingSession()) return;
    const map = new Map<string, EditingState>();
    const savedMap = this.savedPreviews();
    for (const row of this.visibleRows()) {
      if (!this.canEditRow(row)) continue;
      const saved = savedMap.get(row.id);
      const original = this.originalRow(row);
      const score = saved?.scoreChanged ? saved.score : (original.score ?? 0);
      const weight = original.weight ?? 0;
      const capped = this.isRowCapped(original);
      const contribution = capped ? 0 : roundTwo((score * weight) / 100);
      const initialFeedback = saved?.feedbackChanged ? saved.feedback : (original.feedback ?? '');
      const parsedAuto = this.canEditFeedback(row) ? this.parseAutoFeedback(initialFeedback) : null;
      map.set(row.id, {
        id: row.id,
        scoreText: String(score),
        contributionText: String(contribution),
        feedback: initialFeedback,
        scoreDirty: saved?.scoreChanged ?? false,
        feedbackMode: parsedAuto ? 'auto' : 'manual',
        lastValidScore: score,
        scoreEditedInSession: false,
        evidenceSuffix: parsedAuto?.evidenceSuffix ?? '',
      });
    }
    if (map.size === 0) return;
    const initialOpen = new Set<string>();
    for (const row of this.visibleRows()) {
      if (this.isOpen(row.id)) initialOpen.add(row.id);
    }
    // The first editable criterion opens ready to edit, in the order the table shows.
    const firstEditable = this.sortedViews().find(item => map.has(item.id));
    if (firstEditable) initialOpen.add(firstEditable.id);
    this.sessionOpenIds.set(initialOpen);
    this.editingRows.set(map);
    this.editingSessionStart.set(map);
    const inForce = this.globalGrade();
    if (inForce !== null && !this.directMode()) {
      this.directFinalText.set(this.regional.number(inForce, '1.0-2'));
    }
  }

  /** The values each row opened with in the current session, to detect unsaved session changes. */
  private readonly editingSessionStart = linkedSignal<number, ReadonlyMap<string, EditingState>>({
    source: () => this.rectificationReset(),
    computation: () => new Map<string, EditingState>(),
  });
  /** Confirmation modal that unsaved changes of the global editing session will be lost. */
  readonly cancelOpen = linkedSignal(() => {
    this.rectificationReset();
    return false;
  });

  /** The final grade typed by hand; null while the grade follows the criteria. */
  readonly directFinalText = linkedSignal<number, string | null>({
    source: () => this.rectificationReset(),
    computation: () => null,
  });
  /** The final grade was typed by hand: the criteria become read-only and the global grade is sent. */
  readonly directMode = computed(() => this.directFinalText() !== null);
  readonly directFinal = computed<number | null>(() => {
    const text = this.directFinalText();
    return text === null ? null : parseQuality(text);
  });
  /** The typed final grade when it differs from the global grade already in force. */
  readonly directGradeToPublish = computed<number | null>(() => {
    const direct = this.directFinal();
    return direct !== null && direct !== this.globalGrade() ? direct : null;
  });
  readonly finalInputError = computed(() => {
    const text = this.directFinalText();
    if (text === null || this.directFinal() !== null) return '';
    return this.i18n.t('practicalReview.code.review.grade.errors.quality.invalid');
  });
  /** What the final grade input shows: the typed text, or the estimate from the criteria. */
  readonly finalInputText = computed(() => {
    const typed = this.directFinalText();
    if (typed !== null) return typed;
    const estimate = this.estimatedTotalNumber();
    return estimate === null ? '' : this.regional.number(estimate, '1.0-2');
  });

  /** Editing a criterion score drops the hand-typed final grade: the grade follows the criteria again. */
  private leaveDirectMode(): void {
    if (this.directMode()) this.directFinalText.set(null);
  }

  /**
   * Typing a different final grade switches to direct mode; clearing the field or typing the
   * criteria-estimated total implicitly returns to calculation by criteria.
   */
  onFinalInput(text: string): void {
    if (this.anyEditorBusy()) return;
    if (text.trim() === '') {
      this.directFinalText.set(null);
      return;
    }
    const criteriaTotal = this.criteriaTotalNumber();
    const typed = parseQuality(text);
    if (typed !== null && criteriaTotal !== null && typed === criteriaTotal) {
      this.directFinalText.set(null);
      return;
    }
    if (!this.directMode()) {
      this.editingRows.set(new Map(this.editingSessionStart()));
    }
    this.directFinalText.set(text);
  }

  /** Whether the session holds anything to publish or to lose: a typed grade or a changed row. */
  readonly sessionChanged = computed(() => {
    if (!this.isEditingSession()) return false;
    if (
      this.directMode() &&
      (this.directFinal() === null || this.directGradeToPublish() !== null)
    ) {
      return true;
    }
    const current = this.editingRows();
    const start = this.editingSessionStart();
    const effective = this.effectiveFeedbackMap();
    for (const [id, entry] of current.entries()) {
      const initial = start.get(id);
      const currentFeedback = effective.get(id) ?? entry.feedback;
      if (
        entry.scoreText !== initial?.scoreText ||
        entry.contributionText !== initial.contributionText ||
        currentFeedback !== initial.feedback
      ) {
        return true;
      }
    }
    return false;
  });

  /** Cancels the global editing session: immediately if unchanged, after confirmation otherwise. */
  cancelEditingSession(): void {
    if (this.anyEditorBusy() || !this.isEditingSession()) return;
    if (this.sessionChanged()) {
      this.cancelOpen.set(true);
      return;
    }
    this.closeEditingSession();
  }

  /** The teacher confirmed: session working copies are dropped and saved previews remain intact. */
  confirmCancelSession(): void {
    this.cancelOpen.set(false);
    this.directFinalText.set(null);
    this.closeEditingSession();
  }

  private closeEditingSession(): void {
    this.studentPreviewOpen.set(new Set());
    this.editingRows.set(new Map());
    this.editingSessionStart.set(new Map());
    this.sessionOpenIds.set(new Set());
    this.pendingInvalidFocus.set(null);
  }

  /** Expands or collapses every visible row during the active editing session without touching edits. */
  toggleAllRows(): void {
    if (!this.isEditingSession()) return;
    if (this.allRowsExpanded()) {
      this.sessionOpenIds.set(new Set());
      return;
    }
    this.sessionOpenIds.set(new Set(this.sortedViews().map(item => item.id)));
  }

  private invalidFocusSeq = 0;
  private readonly pendingInvalidFocus = signal<{
    readonly kind: 'score' | 'contribution';
    readonly id: string;
    readonly seq: number;
  } | null>(null);
  private readonly focusInvalidAfterRender = afterRenderEffect(() => {
    const target = this.pendingInvalidFocus();
    if (!target) return;
    const focused = untracked(() => this.focusInvalidControl(target.kind, target.id));
    if (focused) {
      untracked(() => this.pendingInvalidFocus.set(null));
    }
  });

  private focusInvalidControl(kind: 'score' | 'contribution', id: string): boolean {
    const attrSelector =
      kind === 'score'
        ? `[data-invalid-score-id="${id}"]`
        : `[data-invalid-contribution-id="${id}"]`;
    const host = this.hostElement.nativeElement.querySelector<HTMLElement>(attrSelector);
    if (!host) return false;
    const focusTarget = host.querySelector<HTMLElement>('input') ?? host;
    focusTarget.focus?.();
    return true;
  }

  /**
   * Validates all open rows atomically before saving any change.
   * On validation failure, keeps the session open and focuses the first invalid control.
   */
  saveAllPreviews(): void {
    if (this.anyEditorBusy() || !this.isEditingSession()) return;
    const current = this.editingRows();
    const orderedItems = this.sortedViews().filter(item => current.has(item.id));
    let firstInvalid: { kind: 'score' | 'contribution'; id: string } | null = null;

    for (const item of orderedItems) {
      if (!this.canEditScore(item.row)) continue;
      if (!this.validatedScore(item).valid) {
        firstInvalid = { kind: 'score', id: item.id };
        break;
      }
      if (this.contributionError(item) !== '') {
        firstInvalid = { kind: 'contribution', id: item.id };
        break;
      }
    }

    if (firstInvalid) {
      if (!this.isOpen(firstInvalid.id)) {
        this.sessionOpenIds.update(ids => new Set([...ids, firstInvalid.id]));
        this.pendingInvalidFocus.set({
          ...firstInvalid,
          seq: ++this.invalidFocusSeq,
        });
        return;
      }
      this.focusInvalidControl(firstInvalid.kind, firstInvalid.id);
      return;
    }

    const effective = this.effectiveFeedbackMap();
    this.savedPreviews.update(previous => {
      const next = new Map(previous);
      for (const item of orderedItems) {
        const edit = current.get(item.id);
        if (!edit) continue;
        const original = this.originalRow(item.row);
        const prevSaved = previous.get(item.id);
        const scoreEditable = this.canEditScore(item.row);
        let nextScore = prevSaved?.scoreChanged ? prevSaved.score : (original.score ?? 0);
        let scoreChanged = prevSaved?.scoreChanged ?? false;
        if (scoreEditable) {
          const validated = this.validatedScore(item);
          if (validated.valid) {
            nextScore = validated.value;
            scoreChanged = validated.value !== original.score;
          }
        }
        const feedbackEditable = this.canEditFeedback(item.row);
        const originalFeedback = original.feedback ?? '';
        const effectiveFeedback = effective.get(item.id) ?? edit.feedback;
        const nextFeedback = feedbackEditable
          ? effectiveFeedback
          : prevSaved?.feedbackChanged
            ? prevSaved.feedback
            : originalFeedback;
        const feedbackChanged = feedbackEditable
          ? nextFeedback !== originalFeedback
          : (prevSaved?.feedbackChanged ?? false);

        if (!scoreChanged && !feedbackChanged) {
          next.delete(item.id);
        } else {
          next.set(item.id, {
            score: nextScore,
            scoreChanged,
            feedback: nextFeedback,
            feedbackChanged,
          });
        }
      }
      return next;
    });
    this.closeEditingSession();
  }

  changePreview(rowId: string, change: Partial<Pick<EditingState, 'feedback'>>): void {
    if (this.anyEditorBusy()) return;
    const nextFeedback = change.feedback;
    if (nextFeedback === undefined) return;
    const row = this.breakdown().rows.find(item => item.id === rowId);
    const feedbackEditable = row ? this.canEditFeedback(row) : false;
    this.editingRows.update(previous => {
      const current = previous.get(rowId);
      if (!current) return previous;
      const resumedAuto =
        feedbackEditable &&
        this.matchesCurrentAutoFeedback(
          nextFeedback,
          current.lastValidScore,
          current.evidenceSuffix,
        );
      const next = new Map(previous);
      next.set(rowId, {
        ...current,
        feedback: nextFeedback,
        feedbackMode: resumedAuto ? 'auto' : 'manual',
      });
      return next;
    });
  }

  /** Canonical score shown on the bar (0..100). Keeps 0 when the current input is invalid. */
  previewScore(item: RowView): number {
    const editing = this.editingRows().get(item.id);
    if (!editing) return 0;
    const parsed = validateBoundedDecimal(editing.scoreText, 0, 100, 2);
    return parsed.valid ? parsed.value : 0;
  }

  formattedPreviewScore(item: RowView): string {
    return this.regional.number(this.previewScore(item), '1.0-2');
  }

  readonly draggingMiniBarId = signal<string | null>(null);

  /** Supports Arrow keys (+-1), PageUp/PageDown (+-10), and Home/End on the in-cell mini bar. */
  onMiniBarKeydown(event: KeyboardEvent, item: RowView): void {
    if (this.anyEditorBusy()) return;
    const current = this.previewScore(item);
    let next: number | null = null;
    if (event.key === 'ArrowRight' || event.key === 'ArrowUp') {
      next = Math.min(100, current + 1);
    } else if (event.key === 'ArrowLeft' || event.key === 'ArrowDown') {
      next = Math.max(0, current - 1);
    } else if (event.key === 'PageUp') {
      next = Math.min(100, current + 10);
    } else if (event.key === 'PageDown') {
      next = Math.max(0, current - 10);
    } else if (event.key === 'Home') {
      next = 0;
    } else if (event.key === 'End') {
      next = 100;
    }
    if (next === null) return;
    event.preventDefault();
    this.changeScore(item, next);
  }

  onMiniBarPointerDown(event: PointerEvent, item: RowView): void {
    if (this.anyEditorBusy() || event.button !== 0) return;
    const target = event.currentTarget as HTMLElement;
    target.setPointerCapture?.(event.pointerId);
    this.draggingMiniBarId.set(item.id);
    this.updateScoreFromMiniBarPointer(target, event.clientX, item);
  }

  onMiniBarPointerMove(event: PointerEvent, item: RowView): void {
    if (this.draggingMiniBarId() !== item.id) return;
    if (this.anyEditorBusy()) return;
    this.updateScoreFromMiniBarPointer(event.currentTarget as HTMLElement, event.clientX, item);
  }

  onMiniBarPointerEnd(event: PointerEvent): void {
    const target = event.currentTarget as HTMLElement;
    if (target.hasPointerCapture?.(event.pointerId)) {
      target.releasePointerCapture(event.pointerId);
    }
    this.draggingMiniBarId.set(null);
  }

  private updateScoreFromMiniBarPointer(target: HTMLElement, clientX: number, item: RowView): void {
    const rect = target.getBoundingClientRect();
    if (rect.width <= 0) return;
    const fraction = Math.min(Math.max((clientX - rect.left) / rect.width, 0), 1);
    this.changeScore(item, Math.round(fraction * 100));
  }

  private syncCappedDimensionContributions(
    next: Map<string, EditingState>,
    correctnessScore: number,
  ): void {
    if (this.breakdown().kind !== 'dimensions') return;
    const correctness = this.breakdown().rows.find(r => r.id === 'CORRECTNESS');
    const threshold = correctness?.minimum;
    if (threshold === undefined || threshold === null) return;
    const capped = correctnessScore < threshold;
    for (const row of this.breakdown().rows) {
      if (row.id === 'CORRECTNESS' || row.weight === null || row.weight <= 0) continue;
      const entry = next.get(row.id);
      if (!entry) continue;
      const parsed = validateBoundedDecimal(entry.scoreText, 0, 100, 2);
      if (!parsed.valid) continue;
      const contribution = capped ? 0 : roundTwo((parsed.value * row.weight) / 100);
      next.set(row.id, { ...entry, contributionText: String(contribution) });
    }
  }

  /** Moves the achievement with the bar: canonical score updates and contribution follows. */
  changeScore(item: RowView, score: number): void {
    if (this.anyEditorBusy()) return;
    const weight = item.row.weight;
    if (weight === null || weight <= 0) return;
    this.leaveDirectMode();
    const bounded = roundTwo(Math.min(100, Math.max(0, score)));
    const capped = this.isRowCapped(item.row, true);
    const contribution = capped ? 0 : roundTwo((bounded * weight) / 100);
    this.editingRows.update(previous => {
      const current = previous.get(item.id);
      if (!current) return previous;
      const next = new Map(previous);
      next.set(item.id, {
        ...current,
        scoreText: String(bounded),
        contributionText: String(contribution),
        scoreDirty: true,
        lastValidScore: bounded,
        scoreEditedInSession: true,
      });
      if (item.id === 'CORRECTNESS') {
        this.syncCappedDimensionContributions(next, bounded);
      }
      return next;
    });
  }

  /**
   * Exact score typed in the box: stored verbatim without silent clamping or rounding so invalid
   * values (e.g. `100.001`, `-0.01`, `25.123`, empty) surface an error and block saving.
   */
  changeScoreText(item: RowView, text: string): void {
    if (this.anyEditorBusy()) return;
    const weight = item.row.weight;
    if (weight === null || weight <= 0) return;
    this.leaveDirectMode();
    const validated = validateBoundedDecimal(text, 0, 100, 2);
    const capped = this.isRowCapped(item.row, true);
    this.editingRows.update(previous => {
      const current = previous.get(item.id);
      if (!current) return previous;
      const contributionText = validated.valid
        ? String(capped ? 0 : roundTwo((validated.value * weight) / 100))
        : current.contributionText;
      const next = new Map(previous);
      next.set(item.id, {
        ...current,
        scoreText: text,
        contributionText,
        scoreDirty: true,
        lastValidScore: validated.valid ? validated.value : current.lastValidScore,
        scoreEditedInSession: current.scoreEditedInSession || validated.valid,
      });
      if (item.id === 'CORRECTNESS' && validated.valid) {
        this.syncCappedDimensionContributions(next, validated.value);
      }
      return next;
    });
  }

  /**
   * Contribution typed in the box: stored verbatim; when valid, normalizes the canonical score to
   * two decimals (`roundTwo((contribution / weight) * 100)`) so the backend never receives >2 decimals.
   */
  changeContributionText(item: RowView, text: string): void {
    if (this.anyEditorBusy()) return;
    const weight = item.row.weight;
    if (weight === null || weight <= 0) return;
    this.leaveDirectMode();
    const validated = validateBoundedDecimal(text, 0, weight, null);
    this.editingRows.update(previous => {
      const current = previous.get(item.id);
      if (!current) return previous;
      const nextScore = validated.valid ? roundTwo((validated.value / weight) * 100) : null;
      const scoreText = nextScore !== null ? String(nextScore) : current.scoreText;
      const next = new Map(previous);
      next.set(item.id, {
        ...current,
        contributionText: text,
        scoreText,
        scoreDirty: true,
        lastValidScore: nextScore ?? current.lastValidScore,
        scoreEditedInSession: current.scoreEditedInSession || nextScore !== null,
      });
      return next;
    });
  }

  private validatedScore(item: RowView): NumberValidationResult {
    const editing = this.editingRows().get(item.id);
    if (!editing) return { valid: false, error: 'required' };
    return validateBoundedDecimal(editing.scoreText, 0, 100, 2);
  }

  scoreError(item: RowView): string {
    const editing = this.editingRows().get(item.id);
    if (!editing) return '';
    const result = this.validatedScore(item);
    if (result.valid) return '';
    switch (result.error) {
      case 'required':
        return this.t('editor.scoreRequired');
      case 'range':
        return this.t('editor.scoreRange');
      case 'precision':
        return this.t('editor.scorePrecision');
      default:
        return this.t('editor.scoreInvalid');
    }
  }

  contributionError(item: RowView): string {
    const editing = this.editingRows().get(item.id);
    if (!editing || this.isRowCapped(item.row, true)) return '';
    const weight = item.row.weight;
    if (weight === null || weight <= 0) return '';
    const result = validateBoundedDecimal(editing.contributionText, 0, weight, null);
    if (result.valid) return '';
    switch (result.error) {
      case 'required':
        return this.t('editor.contributionRequired');
      case 'range':
        return this.t('editor.range', { max: item.weightText ?? String(weight) });
      default:
        return this.t('editor.contributionInvalid');
    }
  }

  /**
   * The achievement this criterion needs for the attempt to pass, marked on the bar. A minimum of the
   * criterion itself wins. Without one, it is the achievement that, with the other criteria as they are,
   * brings the total to the passing grade: `(threshold - others) * 100 / weight`. Nothing is marked when
   * the attempt passes even with 0 here, when not even 100 here would pass it, or when the total or the
   * threshold is unknown.
   */
  passingMark(item: RowView): { value: number; label: string; hint: string } | null {
    const row = this.originalRow(item.row);
    const at = (value: number): string => this.regional.number(value, '1.0-2');
    if (row.minimum !== null && row.minimum > 0) {
      return {
        value: row.minimum,
        label: this.t('editor.minimumMark', { minimum: at(row.minimum) }),
        hint: this.t(
          row.dimension === 'CORRECTNESS' ? 'editor.correctnessMinimumHint' : 'editor.minimumHint',
          { minimum: at(row.minimum) },
        ),
      };
    }
    const { total, passingThreshold, thresholdInclusive } = this.breakdown();
    if (
      total === null ||
      passingThreshold === null ||
      row.weight === null ||
      row.weight <= 0 ||
      row.contribution === null
    ) {
      return null;
    }
    const others = total - row.contribution;
    const needed = roundTwo(((passingThreshold - others) * 100) / row.weight);
    if (needed <= 0 || needed > 100) return null;
    return {
      value: needed,
      label: this.t('editor.passMark', { value: at(needed) }),
      hint: this.t(thresholdInclusive ? 'editor.passHint' : 'editor.passHintAbove', {
        value: at(needed),
      }),
    };
  }

  /** Whether the edited achievement stays under the mark of the bar, so the attempt would not pass. */
  previewBelowMinimum(item: RowView): boolean {
    const mark = this.passingMark(item);
    return mark !== null && this.previewScore(item) < mark.value;
  }

  /** How to use the bar, plus what the mark means when there is one (also read by screen readers). */
  scoreDescription(item: RowView): string {
    const hint = this.t('editor.scoreHint');
    const mark = this.passingMark(item);
    return mark ? `${hint} ${mark.hint}` : hint;
  }

  /** One closed-state line for the context disclosure: the names of the sections it holds. */
  contextSummary(item: RowView): string {
    const parts: string[] = [];
    if (item.description) parts.push(this.t('whatIsEvaluated'));
    if (item.strengths.length > 0) parts.push(this.i18n.t('practicalReview.criterion.strengths'));
    if (item.improvements.length > 0) {
      parts.push(this.i18n.t('practicalReview.criterion.improvements'));
    }
    return parts.join(' · ');
  }

  previewNumbers(item: RowView): { score: string } | null {
    const validated = this.validatedScore(item);
    if (!validated.valid || this.contributionError(item) !== '') return null;
    const weight = item.row.weight;
    if (weight === null || weight <= 0) return null;
    return { score: this.regional.number(validated.value, '1.0-2') };
  }

  readonly selectedRowId = input<string | null>(null);
  readonly activeRowId = input<string | null>(null);
  readonly hoveredBarRowId = input<string | null>(null);
  readonly selectionControlled = input(false);
  readonly focusRowRequest = input<{ id: string; seq: number } | null>(null);
  readonly rowToggled = output<string | null>();
  readonly rowHovered = output<string | null>();
  /** Whether the grade was rectified after this correction, so the rows no longer add up to it. */
  readonly rectified = input(false);
  readonly originalTotal = input<number | null>(null);
  /**
   * What the rows are: the correction of the code (`result`, the default) or the evaluation of the
   * student's use of the AI tutor (`aiUse`), which has its own texts and weighted point account.
   */
  readonly variant = input<'result' | 'aiUse'>('result');
  /** Only while the editing session is open. */
  readonly canCommentCode = computed(
    () =>
      this.codeCommentable() &&
      this.teacherPreview() &&
      this.variant() === 'result' &&
      this.isEditingSession(),
  );

  /** Prefix of the texts that change with the variant. */
  readonly textKey = computed(() => (this.variant() === 'aiUse' ? `${KEY}.aiUse` : `${KEY}`));

  /** A column nobody has a value for would only repeat "not available" on every row. */
  private readonly visibleRows = computed(() =>
    this.breakdown().rows.filter(row => row.state !== 'notApplicable' && row.weight !== 0),
  );

  readonly showWeight = computed(() => this.visibleRows().some(row => row.weight !== null));
  readonly showContribution = computed(() =>
    this.visibleRows().some(row => row.contribution !== null || row.cappedByCorrectness),
  );
  readonly columns = computed<ColumnView[]>(() => {
    this.i18n.lang();
    return COLUMNS.filter(
      key =>
        (key !== 'weight' || this.showWeight()) &&
        (key !== 'contribution' || this.showContribution()),
    ).map(key => ({
      key,
      header: this.t(`columns.${key}`),
      numeric: NUMERIC_COLUMNS.has(key),
      sortable: SORTABLE_COLUMNS.has(key),
    }));
  });

  readonly views = computed<RowView[]>(() => {
    this.i18n.lang();
    const rows = this.breakdown().rows;
    const saved = this.savedPreviews();
    const correctness = this.effectiveCorrectnessState(true);
    const liveCorrectnessEditing = this.editingRows().has('CORRECTNESS');
    return rows.flatMap((row, index) => {
      if (row.state === 'notApplicable' || row.weight === 0) return [];
      // A saved preview shows its edited figures in the row, flagged as not published yet.
      const edit = saved.get(row.id);
      if (edit) {
        const capped =
          this.breakdown().kind === 'dimensions' && row.id !== 'CORRECTNESS' && correctness.below;
        const effectiveScore = edit.scoreChanged ? edit.score : row.score;
        const effectiveFeedback = edit.feedbackChanged ? edit.feedback : (row.feedback ?? '');
        return [
          {
            ...this.editedView(row, index, effectiveScore, effectiveFeedback, true, capped),
            unpublished: true,
          },
        ];
      }
      if (
        this.breakdown().kind === 'dimensions' &&
        row.id !== 'CORRECTNESS' &&
        (saved.has('CORRECTNESS') || liveCorrectnessEditing) &&
        row.score !== null &&
        row.weight !== null &&
        row.weight > 0
      ) {
        const capped = correctness.below;
        const contribution = capped ? 0 : roundTwo((row.score * row.weight) / 100);
        return [
          this.viewOf(
            {
              ...row,
              contribution,
              cappedByCorrectness: capped && row.score > 0,
            },
            index,
          ),
        ];
      }
      return [this.viewOf(row, index)];
    });
  });

  /**
   * The edited row as the student will read it: the same view as the table, built from the edited
   * explanation and canonical score, with contribution and minimum recalculated. While the score or
   * contribution input is invalid, the row keeps its current figures and shows only the edited explanation.
   */
  studentPreviewFor(id: string): RowView | null {
    this.i18n.lang();
    const editing = this.editingRows().get(id);
    if (!editing) return null;
    const rows = this.breakdown().rows;
    const index = rows.findIndex(row => row.id === id);
    if (index < 0) return null;
    const base = rows[index];
    const saved = this.savedPreviews().get(base.id);
    const weight = base.weight;
    const scoreValid = validateBoundedDecimal(editing.scoreText, 0, 100, 2);
    const capped = this.isRowCapped(base, true);
    const contribValid =
      capped ||
      (weight !== null &&
        weight > 0 &&
        validateBoundedDecimal(editing.contributionText, 0, weight, null).valid);
    const valid = scoreValid.valid && contribValid;
    const score = valid ? scoreValid.value : saved?.scoreChanged ? saved.score : base.score;
    const feedback = this.effectiveFeedbackMap().get(id) ?? editing.feedback;
    return this.editedView(base, index, score, feedback, valid, capped);
  }

  private editedView(
    base: BreakdownRow,
    index: number,
    score: number | null,
    feedback: string,
    valid: boolean,
    capped: boolean,
  ): RowView {
    const weight = base.weight;
    const contribution =
      valid && score !== null && weight !== null && weight > 0
        ? capped
          ? 0
          : roundTwo((score * weight) / 100)
        : base.contribution;
    const row: BreakdownRow = {
      ...base,
      feedback: nonBlank(feedback),
      score,
      contribution,
      belowMinimum: base.minimum !== null && score !== null && score < base.minimum,
      cappedByCorrectness:
        this.breakdown().kind === 'dimensions' && base.id !== 'CORRECTNESS'
          ? capped && (score ?? 0) > 0
          : base.cappedByCorrectness,
    };
    const view = this.viewOf(row, index);
    return view;
  }

  /** The row as the back sent it, before any saved preview replaced its figures. */
  private originalRow(row: BreakdownRow): BreakdownRow {
    return this.breakdown().rows.find(item => item.id === row.id) ?? row;
  }

  /** Biggest weight first until the reader picks another column. */
  readonly sort = signal<SortState>({ key: 'weight', direction: 'desc' });

  /**
   * The rows in the order the reader asked for. A row with no value in the column goes last either
   * way, and rows that tie keep the order the back sent them in.
   */
  readonly sortedViews = computed<RowView[]>(() => {
    const { key, direction } = this.sort();
    const views = this.views();
    if (!this.columns().some(column => column.key === key && column.sortable)) return views;
    const sign = direction === 'asc' ? 1 : -1;
    return [...views].sort((left, right) => {
      const a = this.sortValue(left, key);
      const b = this.sortValue(right, key);
      if (a === null || b === null) return a === b ? 0 : a === null ? 1 : -1;
      return sign * (a - b);
    });
  });

  readonly defaultOpenId = linkedSignal(() =>
    this.variant() === 'aiUse' ? (this.views()[0]?.id ?? null) : null,
  );

  private readonly criterionRows = viewChildren<ElementRef<HTMLTableRowElement>>('criterionRow');
  private readonly breakdownTable = viewChild<ElementRef<HTMLTableElement>>('breakdownTable');
  private lastOpenedFocusSeq = 0;

  /** Opens the requested criterion, keeping it open when it already is. Handles each request once. */
  private readonly openRequestedRow = effect(() => {
    const request = this.focusRowRequest();
    if (!request || request.seq === this.lastOpenedFocusSeq) return;
    this.lastOpenedFocusSeq = request.seq;
    untracked(() => {
      if (!this.views().some(view => view.id === request.id)) return;
      if (this.isEditingSession()) {
        this.sessionOpenIds.update(ids => new Set([...ids, request.id]));
      } else if (this.selectionControlled()) {
        if (this.selectedRowId() !== request.id) this.rowToggled.emit(request.id);
      } else {
        this.defaultOpenId.set(request.id);
      }
    });
  });

  private readonly scrollToSelectedRow = afterRenderEffect(() => {
    const request = this.focusRowRequest();
    if (!request) return;
    const row = this.criterionRows().find(
      item => item.nativeElement.dataset['rowId'] === request.id,
    )?.nativeElement;
    if (!row) return;
    const reduced =
      typeof window !== 'undefined' &&
      window.matchMedia?.('(prefers-reduced-motion: reduce)').matches;
    // Scroll the whole table so its header stays visible instead of pushing the row to the top.
    this.breakdownTable()?.nativeElement.scrollIntoView?.({
      behavior: reduced ? 'auto' : 'smooth',
      block: 'start',
    });
  });
  private readonly focusSelectedRow = afterRenderEffect(() => {
    const req = this.focusRowRequest();
    if (!req) return;
    const row = this.criterionRows().find(
      item => item.nativeElement.dataset['rowId'] === req.id,
    )?.nativeElement;
    if (!row) return;
    const toggle = row.querySelector<HTMLElement>('.row-toggle');
    (toggle ?? this.breakdownTable()?.nativeElement)?.focus({ preventScroll: true });
  });

  /** Rows whose whole evidence list is open. */
  readonly showingAll = signal<ReadonlySet<string>>(new Set());

  private isSavedScoreValidForRow(row: BreakdownRow | undefined, score: number): boolean {
    if (!row || row.state === 'notApplicable') return false;
    if (row.weight === null || row.weight <= 0 || row.score === null) return false;
    return (
      Number.isFinite(score) &&
      score >= 0 &&
      score <= 100 &&
      validateBoundedDecimal(String(score), 0, 100, 2).valid
    );
  }

  /** Saved score edits that are no longer valid against the current breakdown snapshot. */
  readonly invalidSavedEdits = computed<readonly { id: string; name: string }[]>(() => {
    this.i18n.lang();
    const rows = this.breakdown().rows;
    const invalid: { id: string; name: string }[] = [];
    for (const [id, edit] of this.savedPreviews().entries()) {
      if (!edit.scoreChanged) continue;
      const row = rows.find(item => item.id === id);
      if (!this.isSavedScoreValidForRow(row, edit.score)) {
        invalid.push({ id, name: row ? breakdownRowName(row, this.namers) : id });
      }
    }
    return invalid;
  });

  readonly invalidSavedEditsNames = computed(() =>
    this.invalidSavedEdits()
      .map(item => item.name)
      .join(', '),
  );

  readonly savedScoreEdits = computed<readonly { id: string; score: number }[]>(() => {
    const rows = this.breakdown().rows;
    const edits: { id: string; score: number }[] = [];
    for (const [id, edit] of this.savedPreviews().entries()) {
      if (!edit.scoreChanged) continue;
      const row = rows.find(item => item.id === id);
      if (this.isSavedScoreValidForRow(row, edit.score)) {
        edits.push({ id, score: edit.score });
      }
    }
    return edits;
  });

  readonly hasSavedScoreEdits = computed(() => this.savedScoreEdits().length > 0);
  readonly publishableScoreEdits = computed(() =>
    this.criteriaEditingDisabled() ? [] : this.savedScoreEdits(),
  );
  readonly hasPublishableScoreEdits = computed(() => this.publishableScoreEdits().length > 0);
  readonly hasAnySavedScoreEdits = computed(() => {
    for (const edit of this.savedPreviews().values()) {
      if (edit.scoreChanged) return true;
    }
    return false;
  });

  readonly validRevision = computed(() => {
    const revision = this.expectedRevision();
    return revision !== null && Number.isInteger(revision) && revision >= 1;
  });

  /**
   * Evaluates the full final snapshot (saved scores + current scores of unedited rows).
   * Only applies to `criteria`: dimensions have no criterion-minimum veto, zero-weight rows do not
   * participate in minimums, and global passing threshold is not a criterion minimum.
   */
  readonly anyCriterionBelowMinimum = computed(() => {
    if (this.breakdown().kind !== 'criteria') return false;
    const saved = this.savedPreviews();
    for (const row of this.breakdown().rows) {
      if (row.state === 'notApplicable' || row.weight === 0 || row.minimum === null) continue;
      const savedEntry = saved.get(row.id);
      const effectiveScore = savedEntry?.scoreChanged ? savedEntry.score : row.score;
      if (effectiveScore !== null && effectiveScore < row.minimum) return true;
    }
    return false;
  });

  readonly savedFeedbackEdits = computed<Readonly<Record<string, string>>>(() => {
    if (this.breakdown().kind !== 'criteria') return {};
    const rows = this.breakdown().rows;
    const edits: Record<string, string> = {};
    for (const [id, edit] of this.savedPreviews().entries()) {
      if (!edit.feedbackChanged) continue;
      const row = rows.find(item => item.id === id);
      if (row && this.canEditFeedback(row)) {
        edits[id] = edit.feedback;
      }
    }
    return edits;
  });

  readonly hasSavedFeedbackEdits = computed(
    () => Object.keys(this.savedFeedbackEdits()).length > 0,
  );
  readonly hasAnyPublishableEdits = computed(
    () => this.hasPublishableScoreEdits() || this.hasSavedFeedbackEdits(),
  );

  private liveRowContribution(row: BreakdownRow): number | null {
    const editing = this.editingRows().get(row.id);
    if (!editing || !this.canEditScore(row)) return null;
    const parsed = validateBoundedDecimal(editing.scoreText, 0, 100, 2);
    if (!parsed.valid) return null;
    if (row.weight === null || row.weight <= 0) return null;
    if (this.isRowCapped(row, true)) return 0;
    return roundTwo((parsed.value * row.weight) / 100);
  }

  /** Total grade calculated from the criteria/dimensions, independent of any direct override. */
  readonly criteriaTotalNumber = computed<number | null>(() => {
    const editingSession = this.isEditingSession();
    if (this.hasSavedScoreEdits() || editingSession) {
      let sum = 0;
      let hasAny = false;
      for (const view of this.views()) {
        const live =
          editingSession && !this.directMode() ? this.liveRowContribution(view.row) : null;
        const contribution = live ?? view.row.contribution;
        if (contribution !== null) {
          sum += contribution;
          hasAny = true;
        }
      }
      return hasAny ? roundTwo(sum) : null;
    }
    return this.originalTotal() ?? this.breakdown().total;
  });

  /** Numeric total grade (or estimated total during/after edits); null when not computable. */
  readonly estimatedTotalNumber = computed<number | null>(() => {
    const direct = this.directFinal();
    if (direct !== null) return direct;
    return this.criteriaTotalNumber();
  });

  rowContributionText(item: RowView): string | null {
    if (this.isEditingSession() && !this.directMode() && this.hasScoreControl(item.row)) {
      const live = this.liveRowContribution(item.row);
      if (live !== null) return this.regional.number(live, '1.0-2');
    }
    return item.contributionText;
  }

  isRowCappedDisplay(item: RowView): boolean {
    if (this.isEditingSession() && !this.directMode()) {
      return this.isRowCapped(item.row, true) && this.previewScore(item) > 0;
    }
    return item.row.cappedByCorrectness;
  }

  readonly totalText = computed(() => {
    const total = this.estimatedTotalNumber();
    if (total === null) return null;
    const digits = this.hasSavedScoreEdits() || this.isEditingSession() ? '1.0-2' : '1.0-1';
    return this.regional.number(total, digits);
  });

  readonly rectificationDraft = computed<RectificationDraft | null>(() => {
    if (!this.teacherPreview() || this.variant() !== 'result') return null;
    const editingOpen = this.isEditingSession();
    const hasPublishable = this.hasAnyPublishableEdits();
    const hasAnySavedScore = !this.criteriaEditingDisabled() && this.hasAnySavedScoreEdits();
    if (!editingOpen && !hasPublishable && !hasAnySavedScore) {
      return null;
    }

    const edits = this.publishableScoreEdits();
    let scores: RectificationDraft['scores'] = null;
    if (edits.length > 0) {
      if (this.breakdown().kind === 'dimensions') {
        const dimensions: GradeDimensionScore[] = edits.map(entry => ({
          dimension: entry.id,
          score: entry.score,
        }));
        scores = { kind: 'dimensions', dimensions };
      } else {
        const criteria: GradeCriterionScore[] = edits.map(entry => ({
          criterionId: entry.id,
          score: entry.score,
        }));
        scores = { kind: 'criteria', criteria };
      }
    }

    const hasInvalidSaved = !this.criteriaEditingDisabled() && this.invalidSavedEdits().length > 0;
    const missingRevision = edits.length > 0 && !this.validRevision();

    return {
      scores,
      expectedRevision: this.expectedRevision(),
      criterionFeedback: this.savedFeedbackEdits(),
      estimatedScore: this.estimatedTotalNumber(),
      belowMinimum: this.anyCriterionBelowMinimum(),
      editingOpen,
      invalid: hasInvalidSaved || missingRevision,
    };
  });

  /** What the session held before it was committed to publish, to give it back if the teacher cancels. */
  private publishSnapshot: {
    readonly saved: ReturnType<ResultBreakdownComponent['savedPreviews']>;
    readonly rows: ReadonlyMap<string, EditingState>;
    readonly start: ReadonlyMap<string, EditingState>;
    readonly open: ReadonlySet<string>;
  } | null = null;

  /** Whether the publication carries a grade that needs a reason: changed scores or a typed final grade. */
  readonly publishHasScores = computed(
    () =>
      this.directGradeToPublish() !== null || (this.rectificationDraft()?.scores ?? null) !== null,
  );
  /** The grade that would be published leaves the attempt below what it needs. */
  readonly publishBelowMinimum = computed(() => {
    const direct = this.directGradeToPublish();
    if (direct !== null) {
      const threshold = this.breakdown().passingThreshold;
      return threshold !== null && direct < threshold;
    }
    return this.rectificationDraft()?.belowMinimum ?? false;
  });
  /** Lines that sum up what the teacher is about to publish. */
  /** Whether a published explanation links an inline comment that exists only as a draft. */
  readonly publishLinksDraftComments = computed(() => {
    const comments = this.codeComments();
    if (!comments.some(comment => comment.draft)) return false;
    const sameFile = (a: string, b: string): boolean =>
      a === b || a.endsWith('/' + b) || b.endsWith('/' + a);
    return Object.values(this.savedFeedbackEdits()).some(text =>
      splitCodeCommentLinks(text).some(segment => {
        if (segment.kind !== 'code') return false;
        const matches = comments.filter(
          comment =>
            sameFile(comment.path, segment.path) &&
            segment.startLine >= comment.startLine &&
            segment.startLine <= comment.endLine,
        );
        return matches.length > 0 && matches.every(comment => comment.draft);
      }),
    );
  });

  readonly publishSummary = computed<readonly string[]>(() => {
    this.i18n.lang();
    const lines: string[] = [];
    const direct = this.directGradeToPublish();
    const draft = this.rectificationDraft();
    if (direct !== null) {
      lines.push(
        this.i18n.t('practicalReview.code.review.rectification.summaryDirect', {
          score: this.regional.number(direct, '1.0-2'),
        }),
      );
    } else if (draft?.scores) {
      const count =
        draft.scores.kind === 'criteria'
          ? draft.scores.criteria.length
          : draft.scores.dimensions.length;
      lines.push(
        this.i18n.t('practicalReview.code.review.rectification.summaryScores', {
          count,
          score: this.regional.number(draft.estimatedScore ?? 0, '1.0-2'),
        }),
      );
    }
    const feedback = Object.keys(draft?.criterionFeedback ?? {}).length;
    if (feedback > 0) {
      lines.push(
        this.i18n.t('practicalReview.code.review.rectification.summaryFeedback', {
          count: feedback,
        }),
      );
    }
    return lines;
  });

  /**
   * "Publish rectification" of the editing session: takes everything edited in it, validates it and
   * opens the confirmation. Cancelling the confirmation gives the session back as it was.
   */
  requestPublish(): void {
    if (this.anyEditorBusy() || !this.isEditingSession() || !this.sessionChanged()) return;
    if (this.directMode() && this.directFinal() === null) {
      this.hostElement.nativeElement.querySelector<HTMLElement>('.final-grade input')?.focus();
      return;
    }
    const snapshot = {
      saved: this.savedPreviews(),
      rows: this.editingRows(),
      start: this.editingSessionStart(),
      open: this.sessionOpenIds(),
    };
    this.saveAllPreviews();
    if (this.isEditingSession()) return;
    this.publishSnapshot = snapshot;
    this.publishOpen.set(true);
  }

  /** The confirmation was cancelled: the session comes back with its edits, nothing is published. */
  cancelPublish(): void {
    this.publishOpen.set(false);
    const snapshot = this.publishSnapshot;
    this.publishSnapshot = null;
    if (!snapshot) return;
    this.savedPreviews.set(snapshot.saved);
    this.editingRows.set(new Map(snapshot.rows));
    this.editingSessionStart.set(new Map(snapshot.start));
    this.sessionOpenIds.set(new Set(snapshot.open));
  }

  /**
   * Builds what the page sends: the grade first (a global grade when it was typed by hand, a
   * rectification by criterion otherwise) and the explanations after.
   */
  publishRectification(decision: RectificationPublishDecision): void {
    const draft = this.rectificationDraft();
    const direct = this.directGradeToPublish();
    const wasDirect = this.directMode();
    const snapshot = this.publishSnapshot;
    this.publishOpen.set(false);
    this.publishSnapshot = null;
    if (direct !== null) {
      // Keep the editing session open alongside directFinalText so a failed publish preserves
      // both the typed grade and the controls to edit or retry; APPLIED resets via rectificationReset.
      if (snapshot) {
        this.savedPreviews.set(snapshot.saved);
        this.editingRows.set(new Map(snapshot.rows));
        this.editingSessionStart.set(new Map(snapshot.start));
        this.sessionOpenIds.set(new Set(snapshot.open));
      }
      this.publicationRequested.emit({
        adjustment: null,
        globalGrade: {
          quality: direct,
          reason: decision.reason,
          ...(decision.minimumsWaived ? { minimumsWaived: true as const } : {}),
        },
        criterionFeedback: draft?.criterionFeedback ?? {},
      });
      return;
    }
    if (wasDirect) {
      if (draft && Object.keys(draft.criterionFeedback).length > 0) {
        this.publicationRequested.emit({
          adjustment: null,
          criterionFeedback: draft.criterionFeedback,
        });
      }
      return;
    }
    if (!draft) return;
    let adjustment: GradeRectificationChange | null = null;
    if (draft.scores !== null && draft.expectedRevision !== null) {
      const base = {
        reason: decision.reason,
        expectedRevision: draft.expectedRevision,
        ...(decision.minimumsWaived ? { minimumsWaived: true as const } : {}),
      };
      adjustment =
        draft.scores.kind === 'criteria'
          ? { ...base, criteria: draft.scores.criteria }
          : { ...base, dimensions: draft.scores.dimensions };
    }
    this.publicationRequested.emit({ adjustment, criterionFeedback: draft.criterionFeedback });
  }

  readonly isEstimatedTotal = computed(
    () => this.variant() !== 'aiUse' && (this.hasSavedScoreEdits() || this.isEditingSession()),
  );

  readonly totalLabelKey = computed(() => {
    if (this.variant() === 'aiUse') return `${KEY}.aiUse.total`;
    if (this.hasSavedScoreEdits() || this.isEditingSession()) {
      return `${KEY}.editor.totalEstimateLabel`;
    }
    if (this.originalTotal() !== null) return `${KEY}.total.original`;
    return this.breakdown().kind === 'dimensions'
      ? `${KEY}.total.quality`
      : `${KEY}.total.criteria`;
  });

  /** Same as every table of the kit: a new column starts smallest first, the same one flips. */
  sortBy(key: string): void {
    this.sort.update(current =>
      current.key === key
        ? { key, direction: current.direction === 'asc' ? 'desc' : 'asc' }
        : { key, direction: 'asc' },
    );
  }

  /** ↕ on a column that can be sorted, ↑ / ↓ on the sorted one, as the kit tables draw it. */
  sortIcon(key: string): 'sort' | 'arrow-up' | 'arrow-down' {
    const { key: current, direction } = this.sort();
    if (current !== key) return 'sort';
    return direction === 'asc' ? 'arrow-up' : 'arrow-down';
  }

  ariaSort(key: string): 'ascending' | 'descending' | null {
    const { key: current, direction } = this.sort();
    if (current !== key) return null;
    return direction === 'asc' ? 'ascending' : 'descending';
  }

  sortLabel(header: string): string {
    return this.t('sortBy', { column: header });
  }

  private sortValue(view: RowView, key: string): number | null {
    switch (key) {
      case 'weight':
        return view.row.weight;
      case 'score':
        return view.row.score;
      case 'contribution':
        return view.row.contribution;
      default:
        return null;
    }
  }

  isOpen(id: string): boolean {
    if (this.isEditingSession()) {
      return this.sessionOpenIds().has(id);
    }
    return this.selectionControlled()
      ? this.selectedRowId() === id || this.hoveredBarRowId() === id
      : this.defaultOpenId() === id || this.hoveredBarRowId() === id;
  }

  /** Opens a row and closes the one that was open; a second click closes it. */
  toggle(id: string): void {
    if (this.isEditingSession()) {
      this.sessionOpenIds.update(ids => {
        const next = new Set(ids);
        if (next.has(id)) {
          next.delete(id);
        } else {
          next.add(id);
        }
        return next;
      });
      return;
    }
    const currentSelection = this.selectionControlled()
      ? this.selectedRowId()
      : this.defaultOpenId();
    const selected = currentSelection === id ? null : id;
    if (!this.selectionControlled()) this.defaultOpenId.set(selected);
    this.rowToggled.emit(selected);
  }

  /** The whole row can be clicked; its name button and inline score bar handle their own events. */
  onRowClick(event: MouseEvent, id: string): void {
    if (
      (event.target as HTMLElement | null)?.closest(
        'button, a, input, label, generic-input, .mini.is-editable, [role="slider"]',
      )
    ) {
      return;
    }
    this.toggle(id);
  }

  visibleLines(view: RowView): readonly LineView[] {
    return this.showingAll().has(view.id) ? view.lines : view.lines.slice(0, VISIBLE_LINES);
  }

  hiddenCount(view: RowView): number {
    return this.showingAll().has(view.id) ? 0 : Math.max(0, view.lines.length - VISIBLE_LINES);
  }

  showAll(id: string): void {
    this.showingAll.update(ids => new Set([...ids, id]));
  }

  private viewOf(row: BreakdownRow, index: number): RowView {
    const name = breakdownRowName(row, this.namers);
    const graded = row.state === 'graded' && row.score !== null;
    const number = (value: number | null): string | null =>
      value === null ? null : this.regional.number(value, '1.0-1');
    const graderText = row.grader ? this.t(`grader.${row.grader}`) : null;
    const description =
      row.description ??
      (row.dimension ? this.i18n.t(`${KEY}.description.${row.dimension}`) : null);
    return {
      id: row.id,
      name,
      row,
      tone: row.minimum === null ? null : row.belowMinimum ? 'danger' : graded ? 'success' : null,
      color: breakdownColor(index),
      stateText: graded ? null : this.stateText(row.state),
      nextAttemptText: this.nextAttemptText(row),
      scoreText: graded
        ? this.t('scoreOf', { score: number(row.score) ?? '' })
        : this.stateText(row.state),
      originalScoreText:
        row.originalScore !== undefined && row.originalScore !== null
          ? number(row.originalScore)
          : null,
      weightText:
        row.weight === null ? null : this.t('percent', { value: number(row.weight) ?? '' }),
      contributionText: number(row.contribution),
      originalContributionText:
        row.originalContribution !== undefined && row.originalContribution !== null
          ? number(row.originalContribution)
          : null,
      description: nonBlank(description),
      scoringGuidance: nonBlank(row.scoringGuidance),
      strengths: row.strengths ?? [],
      improvements: row.improvements ?? [],
      feedbackLanguageNote: row.feedback
        ? feedbackLanguageNote(this.i18n, row.feedbackLanguage)
        : null,
      lines: this.linesOf(row),
      components: this.componentsOf(row),
      facts: this.factsOf(row, name),
      graderText,
      graderHelp: row.grader ? this.t(`grader.${row.grader}Help`) : null,
      reasonText: row.reason ? this.t(`reason.${row.reason}`) : null,
    };
  }

  private nextAttemptText(row: BreakdownRow): string | null {
    if (row.state !== 'aiPending' || !row.nextAttemptAt) return null;
    const at = new Date(row.nextAttemptAt);
    if (Number.isNaN(at.getTime())) return null;
    return this.i18n.t('practicalReview.criterion.aiNextAttempt', {
      time: this.regional.dateTime(at),
    });
  }

  private stateText(state: BreakdownRowState): string {
    if (state === 'aiPending') return this.i18n.t('practicalReview.criterion.aiPending');
    return this.t(`state.${state}`);
  }

  private linesOf(row: BreakdownRow): LineView[] {
    const lines: LineView[] = [];
    const add = (key: string, text: string): void => {
      lines.push({
        key,
        text,
        location: null,
        file: null,
        line: null,
        segments: null,
        severity: null,
        tone: null,
      });
    };
    const whole = (value: number): string => this.regional.number(value, '1.0-0');
    if (row.feedback) {
      add('feedback', row.feedback);
      const segments = splitCodeCommentLinks(row.feedback);
      if (segments.some(segment => segment.kind === 'code')) {
        lines[lines.length - 1] = { ...lines[lines.length - 1], segments };
      }
    }
    if (row.testsPassed !== null && row.testsTotal !== null) {
      add(
        'tests',
        this.t('lines.tests', { passed: whole(row.testsPassed), total: whole(row.testsTotal) }),
      );
    }
    if (row.failedCases.length > 0) {
      add('failed', this.t('lines.failedCases', { cases: row.failedCases.join(', ') }));
    }
    row.suites.forEach((suite, index) => {
      const line = this.suiteLine(suite, `suite-${index}`);
      if (line) lines.push(line);
    });
    if (row.avgExecutionTimeMs !== null) {
      add(
        'time',
        this.t('lines.avgTime', { value: this.regional.number(row.avgExecutionTimeMs, '1.0-2') }),
      );
    }
    if (row.avgRamKb !== null) {
      const memory =
        row.avgRamKb >= 1024
          ? this.i18n.t('practicalReview.telemetry.megabytes', {
              value: this.regional.number(row.avgRamKb / 1024, '1.0-2'),
            })
          : this.i18n.t('practicalReview.telemetry.kilobytes', {
              value: this.regional.number(row.avgRamKb, '1.0-2'),
            });
      add('ram', this.t('lines.avgRam', { value: memory }));
    }
    if (row.timedOutCount !== null && row.timedOutCount > 0) {
      add('timeouts', this.t('lines.timeouts', { count: whole(row.timedOutCount) }));
    }
    const cyclomatic = row.cyclomaticComplexity ?? null;
    const nesting = row.maxNestingDepth ?? null;
    if (cyclomatic !== null && nesting !== null) {
      add(
        'complexity',
        this.t('lines.complexityMetrics', {
          cyclomatic: whole(cyclomatic),
          nesting: whole(nesting),
        }),
      );
    }
    // Zero is a measurement: clean code is told apart from a dimension that was not measured.
    if (row.issueCount === 0 && row.dimension === 'COMPLEXITY')
      add('clean', this.t('lines.complexityClean'));
    if (row.issueCount === 0 && row.dimension === 'STYLE') add('clean', this.t('lines.styleClean'));
    row.summaries.forEach((summary, index) => add(`summary-${index}`, summary));
    row.findings.forEach((item, index) => {
      const severity = (item.severity ?? 'INFO').toUpperCase() as FeedbackSeverity;
      lines.push({
        key: `finding-${index}`,
        text: findingText(this.i18n, item),
        location: findingLocation(this.i18n, item),
        file: item.file ?? null,
        line: item.line ?? null,
        segments: null,
        severity: SEVERITY_TONES[severity] ? severity : 'INFO',
        tone: SEVERITY_TONES[severity] ?? 'primary',
      });
    });
    return lines;
  }

  /** One line for a suite, with its points and whether it passed; null when it shows neither. */
  private suiteLine(suite: BreakdownSuite, key: string): LineView | null {
    const parts: string[] = [];
    if (suite.earned !== null && suite.max !== null) {
      parts.push(
        this.t('lines.suitePoints', {
          earned: this.regional.number(suite.earned, '1.0-1'),
          max: this.regional.number(suite.max, '1.0-1'),
        }),
      );
    }
    if (suite.approved !== null) {
      parts.push(this.t(suite.approved ? 'lines.suiteApproved' : 'lines.suiteNotApproved'));
    }
    if (parts.length === 0) return null;
    return {
      key,
      text: this.t('lines.suite', { id: suite.id, detail: parts.join(' · ') }),
      location: null,
      file: null,
      line: null,
      segments: null,
      severity: null,
      tone: null,
    };
  }

  /**
   * One block per component: its name, what happened to it when it did not simply score, the
   * points it earned and the suites it ran. A compile failure stays on its own component.
   */
  private componentsOf(row: BreakdownRow): ComponentView[] {
    return row.components.map((component, index) => ({
      id: component.id,
      state: component.state,
      stateText:
        component.state === 'scored' ? null : this.t(`components.state.${component.state}`),
      tone: COMPONENT_TONES[component.state] ?? null,
      pointsText:
        component.max > 0
          ? this.t('components.points', {
              earned: this.regional.number(component.earned, '1.0-1'),
              max: this.regional.number(component.max, '1.0-1'),
            })
          : null,
      lines: component.suites.flatMap((suite, suiteIndex) => {
        const line = this.suiteLine(suite, `component-${index}-suite-${suiteIndex}`);
        return line ? [line] : [];
      }),
    }));
  }

  private factsOf(row: BreakdownRow, name: string): GenericDataItem[] {
    const facts: GenericDataItem[] = [];
    if (row.grader) facts.push({ key: 'grader', label: this.t('facts.grader'), value: name });
    if (row.measuredBy) {
      const key = `${KEY}.measuredBy.${row.measuredBy}`;
      if (this.i18n.has(key)) {
        facts.push({ label: this.t('facts.measuredBy'), value: this.i18n.t(key) });
      }
    }
    if (row.minimum !== null) {
      facts.push({
        label: this.t('facts.minimum'),
        value: this.t(
          row.dimension === 'CORRECTNESS' ? 'facts.minimumCorrectness' : 'facts.minimumValue',
          {
            value: this.regional.number(row.minimum, '1.0-1'),
          },
        ),
      });
    }
    if (row.configuredWeight !== null) {
      facts.push({
        label: this.t('facts.configuredWeight'),
        value: this.t('percent', { value: this.regional.number(row.configuredWeight, '1.0-1') }),
      });
    }
    // The short facts go side by side in one row; the long texts take a full row below them.
    if (this.variant() === 'result' || row.contribution !== null) {
      facts.push({ label: this.t('facts.contribution'), value: this.accountOf(row) });
    }
    if (row.styleChecks !== null) {
      facts.push({
        label: this.t('facts.styleChecks'),
        value:
          row.styleChecks.length === 0
            ? this.i18n.t('practicalReview.rubric.styleChecksNone')
            : row.styleChecks.map(check => this.styleCheckLabel(check)).join(', '),
        wide: true,
      });
    }
    return facts;
  }

  /** "80 × 30 % = 24 points", or why the row does not add anything yet. */
  private accountOf(row: BreakdownRow): string {
    const weight = row.weight === null ? null : this.regional.number(row.weight, '1.0-1');
    if (row.cappedByCorrectness) return this.t('account.capped');
    if (row.state !== 'graded' || row.score === null || row.contribution === null) {
      return weight === null
        ? this.stateText(row.state)
        : this.t('account.notGraded', { state: this.stateText(row.state), weight });
    }
    const base = this.t('account.graded', {
      score: this.regional.number(row.score, '1.0-1'),
      weight: weight ?? '',
      contribution: this.regional.number(row.contribution, '1.0-1'),
    });
    return base;
  }

  private styleCheckLabel(check: string): string {
    const key = `rubricAuthoring.style.criteria.${check}.title`;
    return this.i18n.has(key) ? this.i18n.t(key) : check;
  }

  private t(key: string, params?: I18nParams): string {
    return this.i18n.t(`${KEY}.${key}`, params);
  }
}
