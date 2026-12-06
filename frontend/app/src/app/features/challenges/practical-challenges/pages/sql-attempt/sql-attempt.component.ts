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
  input,
  linkedSignal,
  signal,
  untracked,
  viewChild,
} from '@angular/core';

import { RouterLink, UrlTree } from '@angular/router';
import { Subscription } from 'rxjs';

import {
  GenericBadge,
  GenericButton,
  GenericButtonStyle,
  GenericCallout,
  GenericCard,
  GenericConfirmModal,
  GenericCountdownTimer,
  GenericDisclosure,
  GenericEmptyState,
  GenericIcon,
  GenericPageLoading,
  GenericSpinner,
  GenericTitle,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../../core/i18n';
import { ToastService } from '../../../../../core/services/toast.service';

import { InlineResult, toInlineResult } from '../../data-access/inline-attempt.models';
import { InlineAttemptService } from '../../data-access/inline-attempt.service';
import {
  SqlAttemptView,
  SqlFailure,
  SqlRunResult,
  hasSqlStatement,
  problemSlugOf,
  toSqlFailure,
} from '../../data-access/sql-attempt.models';
import { SqlAttemptService } from '../../data-access/sql-attempt.service';
import { describeSqlError } from '../../data-access/sql-error-text';
import { scalesOfResult } from '../../data-access/sql-number-format';
import { MarkdownViewerComponent } from '../../ui/markdown-viewer/markdown-viewer.component';
import {
  EditorErrorMarker,
  EditorHistory,
  MonacoEditorComponent,
} from '../../ui/monaco/monaco-editor.component';
import { SqlReferenceComponent } from '../../ui/sql-reference/sql-reference.component';
import { SqlResultTableComponent } from '../../ui/sql-result-table/sql-result-table.component';
import { SqlVerdictPanelComponent } from '../../ui/sql-verdict-panel/sql-verdict-panel.component';

/** Delay between the last edit and its autosave, in milliseconds. */
export const SQL_AUTOSAVE_DELAY_MS = 1500;

/** Delay between reads of a result the server is still grading, in milliseconds. */
export const SQL_RESULT_POLL_INTERVAL_MS = 2000;

/** Reads of a result still being graded before the screen offers a manual retry. */
export const SQL_MAX_RESULT_POLLS = 15;

const SECONDS_PER_DAY = 86400;

/** Rows of a result shown at first, and how many each "show more" adds. */
const RESULT_PREVIEW_ROWS = 10;
const RESULT_STEP_ROWS = 20;

/** The editor starts at this height, grows with its script up to the maximum and then scrolls. */
const EDITOR_HEIGHT = { min: 150, max: 320 } as const;

/** Where the autosave of the script stands. */
type SaveState = 'idle' | 'pending' | 'saving' | 'saved' | 'error' | 'conflict' | 'closed';

/** The script of the last trial run and whether it gave a result. */
interface LastRun {
  readonly script: string;
  readonly ok: boolean;
}

let nextId = 0;

/**
 * Workspace of an SQL attempt (SQL Server dialect), solved in the browser: the
 * goal and the reference data (the rows to try on and a diagram of the tables)
 * on the left, and on the right the editor with undo and redo, "Probar consulta",
 * which runs the script on the visible dataset, and "Entregar", which freezes the
 * attempt and shows the grade with the verdict of each dataset. The result card
 * says when the script changed after the last run. The script autosaves through
 * the inline endpoints; the server runs and grades every script.
 */
@Component({
  selector: 'app-sql-attempt',
  imports: [
    GenericBadge,
    GenericButton,
    GenericButtonStyle,
    GenericCallout,
    GenericCard,
    GenericConfirmModal,
    GenericCountdownTimer,
    GenericDisclosure,
    GenericEmptyState,
    GenericIcon,
    GenericPageLoading,
    GenericSpinner,
    GenericTitle,
    MarkdownViewerComponent,
    MonacoEditorComponent,
    SqlReferenceComponent,
    SqlResultTableComponent,
    SqlVerdictPanelComponent,
    RouterLink,
    TPipe,
  ],
  host: {
    // Ctrl/Cmd+Enter runs the script wherever the focus is on this screen.
    '(document:keydown.control.enter)': 'run()',
    '(document:keydown.meta.enter)': 'run()',
  },
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './sql-attempt.component.html',
  styleUrl: './sql-attempt.component.css',
})
export class SqlAttemptComponent {
  /** Attempt id from the route. */
  readonly attemptId = input<string>();
  /** The summary of the graded attempt (the practical review); null hides the link. */
  readonly summaryLink = input<UrlTree | null>(null);

  private readonly sqlApi = inject(SqlAttemptService);
  private readonly inlineApi = inject(InlineAttemptService);
  private readonly i18n = inject(I18nPort);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly injector = inject(Injector);
  private readonly toast = inject(ToastService);
  /** The editor, by its template name so a test double fits too. */
  private readonly editor = viewChild<Pick<MonacoEditorComponent, 'undo' | 'redo'>>('editor');

  /** Id of the line under "Probar consulta" that names its shortcut. */
  protected readonly runHelpId = `sql-run-help-${nextId++}`;

  /** The attempt, in its wire form. */
  readonly viewResource = this.sqlApi.viewResource(() => this.attemptId());

  /** The attempt, once the read matches the id on the screen. */
  readonly view = computed<SqlAttemptView | undefined>(() => {
    const wire = this.viewResource.hasValue() ? this.viewResource.value() : undefined;
    return wire && wire.attempt_id === this.attemptId() ? this.sqlApi.toView(wire) : undefined;
  });

  /** Whether the server answered that SQL challenges are switched off. */
  readonly unsupported = computed(() => {
    const error = this.viewResource.error();
    return error !== undefined && problemSlugOf(error) === 'unsupported-language';
  });

  /** The script being edited: the saved one, or the starter text when none was saved. */
  readonly script = linkedSignal<string>(() => {
    const view = this.view();
    return view ? (view.sql ?? view.starter) : '';
  });

  /** Script the server holds, null when none was saved. */
  private readonly savedScript = linkedSignal<string | null>(() => this.view()?.sql ?? null);

  /** Revision of the stored script. */
  readonly revision = linkedSignal(() => this.view()?.revision ?? 0);

  /** Where the autosave stands. */
  readonly saveState = linkedSignal<SaveState>(() => (this.view()?.savedAt ? 'saved' : 'idle'));

  /** Whether a trial run is in flight. */
  readonly running = signal(false);

  /** Outcome of the last trial run. */
  readonly runResult = signal<SqlRunResult | undefined>(undefined);

  /** Why the last trial run produced no outcome, when the request itself failed. */
  readonly runFailure = signal<SqlFailure | undefined>(undefined);

  /** Seconds left before the next trial run is allowed after a rate limit. */
  readonly cooldown = signal(0);

  /** Sentence for screen readers about runs, saves and the grade; the only live region. */
  readonly announcement = signal('');

  /** Whether the submit confirmation is open. */
  readonly confirmOpen = signal(false);

  /** Whether the confirmation to go back to the starter text is open. */
  readonly resetOpen = signal(false);

  /** Whether the editor has edits to undo and to redo. */
  readonly history = signal<EditorHistory>({ canUndo: false, canRedo: false });

  /** The last trial run, to tell whether the script changed after it. */
  private readonly lastRun = signal<LastRun | null>(null);

  /** Whether the submit request is running. */
  readonly submitting = signal(false);

  /** Why the submit did not go through, when it did not. */
  readonly submitFailure = signal<SqlFailure | undefined>(undefined);

  /** Whether the deadline passed while the page was open. */
  readonly timeUp = signal(false);

  readonly editorHeight = EDITOR_HEIGHT;
  readonly resultPreviewRows = RESULT_PREVIEW_ROWS;
  readonly resultStep = RESULT_STEP_ROWS;

  /** Whether the technical detail of a run error is open. */
  readonly errorDetailOpen = signal(false);

  /** Seconds the deadline timer reports it has left; null until its first tick. */
  readonly remainingSeconds = signal<number | null>(null);

  /** Where the last run error points at in the script; cleared by the next edit. */
  readonly errorMarker = signal<EditorErrorMarker | null>(null);

  private readonly submittedResult = linkedSignal<InlineResult | undefined>(() => {
    this.attemptId();
    return undefined;
  });
  private readonly resultPolls = signal(0);

  /**
   * The result read follows the current attempt and is cancelled when its id changes. Quiet: its
   * failure is the "result failed" callout with Retry.
   */
  readonly resultResource = this.inlineApi.resultResource(() => {
    const id = this.attemptId();
    const view = this.view();
    if (!id || view?.attemptId !== id || this.submittedResult() || this.submitting()) {
      return undefined;
    }
    return view.status === 'SUBMITTED' || this.timeUp() || this.saveState() === 'closed'
      ? id
      : undefined;
  }, true);

  /** Grade of this attempt, from the submit or from the result read. */
  readonly result = computed(() => {
    const submitted = this.submittedResult();
    const wire = this.resultResource.hasValue() ? this.resultResource.value() : undefined;
    return (
      submitted ??
      (wire && wire.attempt_id === this.attemptId() && wire.status === 'GRADED'
        ? toInlineResult(wire)
        : undefined)
    );
  });

  /** Whether the result cannot be read, after a failure or too many reads. */
  readonly resultUnavailable = computed(
    () =>
      !this.result() &&
      (!!this.resultResource.error() ||
        (!this.resultResource.isLoading() && this.resultPolls() >= SQL_MAX_RESULT_POLLS)),
  );

  /** Whether the attempt is frozen: submitted, or graded. */
  readonly frozen = computed(
    () => this.view()?.status === 'SUBMITTED' || this.result() !== undefined,
  );

  /** Whether the script can no longer change. */
  readonly locked = computed(
    () =>
      this.frozen() ||
      this.timeUp() ||
      this.submitting() ||
      this.saveState() === 'closed' ||
      this.saveState() === 'conflict',
  );

  /** Whether the script is longer than the server accepts. */
  readonly overLimit = computed(() => this.script().length > this.maxChars());

  readonly maxChars = computed(() => this.view()?.limits.maxScriptChars ?? 0);

  /** Whether the script has something to run. */
  readonly hasScript = computed(() => hasSqlStatement(this.script()));

  /**
   * Whether "Probar consulta" can be pressed now. An empty or too long script still lets it be
   * pressed: the press says what is missing and takes the focus to the editor.
   */
  readonly canRun = computed(() => !this.running() && !this.locked() && this.cooldown() === 0);

  /** Whether "Entregar" can be pressed now; an empty or too long script is told on the press. */
  readonly canSubmit = computed(() => !this.running() && !this.locked());

  /** Why "Probar consulta" is off, in words, so a disabled button is never a mystery. */
  readonly runHint = computed<string | null>(() => {
    this.i18n.lang();
    if (this.frozen() || this.timeUp() || this.saveState() === 'closed') {
      return this.i18n.t('sqlAttempt.run.hint.closed');
    }
    if (this.cooldown() > 0) {
      return this.i18n.t('sqlAttempt.run.hint.cooldown', { seconds: this.cooldown() });
    }
    return null;
  });

  /** Whether the script in the editor is the one the last run gave a result for. */
  readonly tested = computed(() => {
    const last = this.lastRun();
    return !!last?.ok && last.script === this.script();
  });

  /** Short state of the result next to its title: rows of the run, an error or a stale run. */
  readonly resultStatus = computed<string | null>(() => {
    this.i18n.lang();
    const last = this.lastRun();
    const outcome = this.runResult();
    if (!last || !outcome) return null;
    if (last.script !== this.script()) return this.i18n.t('sqlAttempt.run.status.modified');
    return outcome.status === 'OK'
      ? this.i18n.t('sqlAttempt.run.status.ok', { count: outcome.rowCount, ms: outcome.durationMs })
      : this.i18n.t('sqlAttempt.run.status.error');
  });

  /** Whether "Volver al texto inicial" makes sense: there is one and the script moved away from it. */
  readonly canResetStarter = computed(() => {
    const starter = this.view()?.starter ?? '';
    return !this.locked() && !!starter.trim() && this.script() !== starter;
  });

  /** Title of the result: the rows of a query, or the state a data or definition script leaves. */
  readonly resultTitleKey = computed(() =>
    this.view()?.kind === 'QUERY' ? 'sqlAttempt.run.resultTitle' : 'sqlAttempt.run.stateTitle',
  );

  /** Digits after the point of each column of the last result, from the tables of the visible dataset. */
  readonly resultScales = computed(() => {
    const outcome = this.runResult();
    return outcome?.status === 'OK'
      ? scalesOfResult(outcome.columns, this.view()?.visibleTables ?? null)
      : [];
  });

  /** Teaching text of the error of the last run, when it failed. */
  readonly errorText = computed(() => {
    this.i18n.lang();
    const outcome = this.runResult();
    return outcome?.status === 'ERROR'
      ? describeSqlError(
          { kind: outcome.errorKind, code: outcome.errorCode, params: outcome.errorParams },
          (key, params) => this.i18n.t(key, params),
        )
      : null;
  });

  /** Days and hours while more than a day is left; the clock only below that. */
  readonly timerFormat = computed<'clock' | 'compact'>(() => {
    const deadline = this.view()?.deadline;
    const left =
      this.remainingSeconds() ?? (deadline ? (Date.parse(deadline) - Date.now()) / 1000 : 0);
    return left > SECONDS_PER_DAY ? 'compact' : 'clock';
  });

  readonly showCountdown = computed(() => !!this.view()?.deadline && !this.frozen());

  /** Sentence of the autosave state. */
  readonly saveStatus = computed(() => {
    this.i18n.lang();
    return this.i18n.t(`sqlAttempt.save.${this.saveState()}`);
  });

  private saveTimer: ReturnType<typeof setTimeout> | undefined;
  private saveInFlight = false;
  private dirtyDuringSave = false;
  private afterSave: (() => void) | undefined;
  /** Leaving the attempt, once the pending autosave lands; a failed save keeps the student here. */
  private leaveAfterSave: (() => void) | undefined;
  private cooldownTimer: ReturnType<typeof setInterval> | undefined;
  private requests = new Subscription();

  constructor() {
    inject(DestroyRef).onDestroy(() => {
      clearTimeout(this.saveTimer);
      this.stopCooldown();
      this.requests.unsubscribe();
    });
    effect(onCleanup => {
      this.attemptId();
      // Undefined resource params leave the previous HTTP read running in Angular 22.
      onCleanup(() => this.resultResource.set(undefined));
      untracked(() => {
        this.requests.unsubscribe();
        this.requests = new Subscription();
        clearTimeout(this.saveTimer);
        this.saveTimer = undefined;
        this.saveInFlight = false;
        this.dirtyDuringSave = false;
        this.afterSave = undefined;
        this.stopCooldown();
        this.running.set(false);
        this.runResult.set(undefined);
        this.runFailure.set(undefined);
        this.lastRun.set(null);
        this.resetOpen.set(false);
        this.errorMarker.set(null);
        this.remainingSeconds.set(null);
        this.confirmOpen.set(false);
        this.submitting.set(false);
        this.submitFailure.set(undefined);
        this.timeUp.set(false);
        this.resultPolls.set(0);
        this.announcement.set('');
      });
    });
    effect(onCleanup => {
      if (this.resultResource.isLoading() || this.resultUnavailable() || this.result()) return;
      const wire = this.resultResource.hasValue() ? this.resultResource.value() : undefined;
      const id = this.attemptId();
      if (wire?.attempt_id !== id || wire?.status !== 'IN_PROGRESS') return;
      const timer = setTimeout(() => {
        if (this.attemptId() !== id) return;
        this.resultPolls.update(count => count + 1);
        this.resultResource.reload();
      }, SQL_RESULT_POLL_INTERVAL_MS);
      onCleanup(() => clearTimeout(timer));
    });
  }

  /**
   * Takes an edit of the editor and schedules its autosave.
   * @param text the script in the editor
   */
  onScriptChange(text: string): void {
    if (this.locked() || text === this.script()) {
      return;
    }
    this.errorMarker.set(null);
    this.script.set(text);
    this.saveState.set('pending');
    clearTimeout(this.saveTimer);
    const id = this.attemptId();
    this.saveTimer = setTimeout(() => {
      if (id === this.attemptId()) this.flushSave();
    }, SQL_AUTOSAVE_DELAY_MS);
  }

  /** Runs the script on the visible dataset; nothing is stored. */
  run(): void {
    const id = this.attemptId();
    if (!id || !this.canRun()) {
      return;
    }
    if (!this.scriptReady('sqlAttempt.toast.emptyRun')) return;
    const sent = this.script();
    this.running.set(true);
    this.runFailure.set(undefined);
    this.announce('sqlAttempt.announce.running');
    this.requests.add(
      this.sqlApi.run(id, sent).subscribe({
        next: outcome => {
          if (id !== this.attemptId()) return;
          this.running.set(false);
          this.runResult.set(outcome);
          this.lastRun.set({ script: sent, ok: outcome.status === 'OK' });
          this.errorDetailOpen.set(false);
          this.errorMarker.set(this.markerOf(outcome));
          this.announceOutcome(outcome);
          this.focusResult();
        },
        error: (error: unknown) => {
          if (id !== this.attemptId()) return;
          this.running.set(false);
          this.onRunFailure(toSqlFailure(error));
          this.focusResult();
        },
      }),
    );
  }

  /** Leaves the editor with the keyboard: Monaco keeps Tab for itself, so Esc is the way out. */
  leaveEditor(): void {
    this.host.nativeElement
      .querySelector<HTMLElement>('[data-sql-toolbar] button:not([disabled])')
      ?.focus();
  }

  askSubmit(): void {
    if (!this.canSubmit()) return;
    if (!this.scriptReady('sqlAttempt.toast.emptySubmit')) return;
    this.submitFailure.set(undefined);
    this.confirmOpen.set(true);
  }

  /** Undoes the last edit of the script. */
  undo(): void {
    if (!this.locked()) this.editor()?.undo();
  }

  /** Redoes the last undone edit of the script. */
  redo(): void {
    if (!this.locked()) this.editor()?.redo();
  }

  /** Replaces the script with the starter text of the exercise, once the student confirmed it. */
  resetToStarter(): void {
    this.onScriptChange(this.view()?.starter ?? '');
    this.focusEditor();
  }

  /**
   * Tells whether the script can be run or submitted: it has a statement and fits the limit.
   * Otherwise it says why in a toast and takes the focus to the editor.
   * @param emptyKey translation key of the message for an empty script
   * @returns whether the script is ready
   */
  private scriptReady(emptyKey: string): boolean {
    if (!this.hasScript()) {
      this.toast.warning(this.i18n.t(emptyKey));
      this.focusEditor();
      return false;
    }
    if (this.overLimit()) {
      this.toast.warning(this.i18n.t('sqlAttempt.run.hint.tooLong', { max: this.maxChars() }));
      this.focusEditor();
      return false;
    }
    return true;
  }

  /** Takes the focus to the text of the editor. */
  private focusEditor(): void {
    this.host.nativeElement.querySelector<HTMLElement>('.editor textarea')?.focus();
  }

  /** Submits the attempt, flushing a pending autosave first so the server grades this script. */
  submit(): void {
    const id = this.attemptId();
    if (!id || this.submitting() || this.frozen() || this.saveState() === 'conflict') {
      return;
    }
    this.submitting.set(true);
    this.submitFailure.set(undefined);
    const send = (): void => {
      this.requests.add(
        this.inlineApi.submit(id, true).subscribe({
          next: graded => {
            if (id !== this.attemptId()) return;
            this.submitting.set(false);
            this.submittedResult.set(graded);
            this.toast.success(this.i18n.t('sqlAttempt.toast.submitted'));
            this.announce('sqlAttempt.announce.submitted', { quality: graded.quality ?? 0 });
            this.focusVerdicts();
          },
          error: (error: unknown) => {
            if (id !== this.attemptId()) return;
            this.submitting.set(false);
            const failure = toSqlFailure(error);
            this.submitFailure.set(failure);
            this.announce(`sqlAttempt.announce.submit.${failure.kind}`);
            if (failure.kind === 'closed' || problemSlugOf(error) === 'attempt-conflict') {
              this.viewResource.reload();
            }
          },
        }),
      );
    };
    if (this.needsSave()) {
      this.afterSave = send;
      this.flushSave();
    } else {
      send();
    }
  }

  /**
   * Runs `leave` once the script is saved: leaving drops the debounced autosave, so the page asks
   * this first. A failed save keeps the student here, where the save status says so.
   * @param leave what leaving the attempt does
   */
  saveThen(leave: () => void): void {
    if (this.leaveAfterSave) return;
    if (!this.needsSave()) {
      leave();
      return;
    }
    this.leaveAfterSave = leave;
    this.flushSave();
  }

  onTimeUp(): void {
    // Let the server deadline decide whether the last debounced edit is accepted.
    if (this.saveTimer !== undefined) this.flushSave();
    this.timeUp.set(true);
  }

  retryResult(): void {
    this.resultPolls.set(0);
    this.resultResource.reload();
  }

  /** Retries the attempt read after a failure. */
  reload(): void {
    this.viewResource.reload();
  }

  /**
   * Takes the focus to the heading of the result once a run ends, and brings it into view when
   * it is off the screen, without animation for whoever asks for reduced motion.
   */
  private focusResult(): void {
    afterNextRender(
      () => {
        const title = this.host.nativeElement.querySelector<HTMLElement>('#sql-run-title');
        if (!title) return;
        title.focus({ preventScroll: true });
        const box = title.getBoundingClientRect();
        if (box.top < 0 || box.bottom > window.innerHeight) {
          const reduced = window.matchMedia?.('(prefers-reduced-motion: reduce)').matches ?? false;
          title.scrollIntoView({ behavior: reduced ? 'auto' : 'smooth', block: 'nearest' });
        }
      },
      { injector: this.injector },
    );
  }

  /** Moves the focus to the grade once it is on the screen, so the result is not missed. */
  private focusVerdicts(): void {
    afterNextRender(
      () => this.host.nativeElement.querySelector<HTMLElement>('#sql-verdicts-title')?.focus(),
      { injector: this.injector },
    );
  }

  private needsSave(): boolean {
    return (
      this.saveTimer !== undefined ||
      this.saveInFlight ||
      this.saveState() === 'error' ||
      this.script() !== (this.savedScript() ?? '')
    );
  }

  private flushSave(): void {
    clearTimeout(this.saveTimer);
    this.saveTimer = undefined;
    const id = this.attemptId();
    if (!id) {
      return;
    }
    if (this.saveInFlight) {
      this.dirtyDuringSave = true;
      return;
    }
    this.saveInFlight = true;
    this.saveState.set('saving');
    const sent = this.script();
    this.requests.add(
      this.inlineApi
        .saveAnswer(id, this.revision(), { bugRanges: [], blanks: {}, sql: sent }, true)
        .subscribe({
          next: saved => {
            if (id !== this.attemptId()) return;
            this.saveInFlight = false;
            this.revision.set(saved.revision);
            this.savedScript.set(sent);
            this.saveState.set('saved');
            if (this.dirtyDuringSave) {
              this.dirtyDuringSave = false;
              this.flushSave();
              return;
            }
            const next = this.afterSave;
            this.afterSave = undefined;
            next?.();
            const leave = this.leaveAfterSave;
            this.leaveAfterSave = undefined;
            leave?.();
          },
          error: (error: unknown) => this.onSaveFailure(id, toSqlFailure(error)),
        }),
    );
  }

  private onSaveFailure(id: string, failure: SqlFailure): void {
    if (id !== this.attemptId()) return;
    this.saveInFlight = false;
    this.dirtyDuringSave = false;
    this.saveState.set(
      failure.kind === 'stale' ? 'conflict' : failure.kind === 'closed' ? 'closed' : 'error',
    );
    const leave = this.leaveAfterSave;
    this.leaveAfterSave = undefined;
    // A closed attempt has nothing left to save; any other failure keeps the student here.
    if (leave && this.saveState() === 'closed') leave();
    const next = this.afterSave;
    this.afterSave = undefined;
    if (next && this.saveState() === 'closed') {
      next();
      return;
    }
    this.submitting.set(false);
    if (next) {
      this.submitFailure.set(failure.kind === 'stale' ? failure : { kind: 'other' });
    }
  }

  private onRunFailure(failure: SqlFailure): void {
    this.runFailure.set(failure);
    if (failure.kind === 'rate-limited') {
      this.startCooldown(failure.retryAfterSeconds);
      this.announce('sqlAttempt.announce.run.rate-limited', { seconds: failure.retryAfterSeconds });
      return;
    }
    if (failure.kind === 'closed') {
      this.saveState.set('closed');
    }
    this.announce(`sqlAttempt.announce.run.${failure.kind}`);
  }

  private startCooldown(seconds: number): void {
    this.stopCooldown();
    this.cooldown.set(seconds);
    this.cooldownTimer = setInterval(() => {
      const left = this.cooldown() - 1;
      this.cooldown.set(Math.max(left, 0));
      if (left <= 0) {
        this.stopCooldown();
        this.runFailure.set(undefined);
        this.announce('sqlAttempt.announce.cooldownOver');
      }
    }, 1000);
  }

  private stopCooldown(): void {
    clearInterval(this.cooldownTimer);
    this.cooldownTimer = undefined;
    this.cooldown.set(0);
  }

  /** The place a failed run points at, with the title of its error as the message. */
  private markerOf(outcome: SqlRunResult): EditorErrorMarker | null {
    if (outcome.status !== 'ERROR' || !outcome.errorPosition) {
      return null;
    }
    const text = describeSqlError(
      { kind: outcome.errorKind, code: outcome.errorCode, params: outcome.errorParams },
      (key, params) => this.i18n.t(key, params),
    );
    return { ...outcome.errorPosition, message: text.title };
  }

  private announceOutcome(outcome: SqlRunResult): void {
    if (outcome.status === 'OK') {
      this.announce('sqlAttempt.announce.runOk', {
        count: outcome.rowCount,
        ms: outcome.durationMs,
      });
    } else {
      this.announce(`sqlAttempt.announce.runError.${outcome.errorKind}`);
    }
  }

  private announce(key: string, params?: Record<string, string | number>): void {
    this.announcement.set(this.i18n.t(key, params));
  }
}
