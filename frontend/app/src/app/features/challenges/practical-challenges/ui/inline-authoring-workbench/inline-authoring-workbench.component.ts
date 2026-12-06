import {
  ChangeDetectionStrategy,
  Component,
  Injector,
  afterNextRender,
  computed,
  effect,
  inject,
  input,
  output,
  signal,
  untracked,
  viewChild,
} from '@angular/core';

import {
  GenericBadge,
  GenericButton,
  GenericIcon,
  GenericPageLoading,
  GenericPopover,
  GenericRadioGroup,
  GenericRadioOption,
  GenericSpinner,
  GenericStep,
  GenericStepper,
  GenericTabItem,
  GenericTabs,
  GenericTitle,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../../core/i18n';
import { statusView } from '../../../../../core/ui/status/status-tone';

import {
  AnswerKeyDraft,
  BLANK_MARKER_PATTERN,
  CodeSpan,
  isMarkableSpan,
} from '../../data-access/inline-answer-key';
import { LineRange, linesOf } from '../../data-access/inline-attempt.models';
import {
  AuthoringIssue,
  BlankSettings,
  authoringIssues,
  blankAlternatives,
  blankLine,
  blankNumbers,
  configureBlank,
  markBlank,
  normalizeBlocks,
  removeBlank,
  unmarkLineSpan,
  withAnswerMode,
  withBugBlocks,
  withScoringMode,
} from '../../data-access/inline-workbench';
import { ChallengeType } from '../../data-access/practical-challenges.models';
import { BlankAuthoringViewComponent } from '../blank-authoring-view/blank-authoring-view.component';
import { BugLineMarkerComponent } from '../bug-line-marker/bug-line-marker.component';
import { CodeWorkbenchComponent } from '../code-workbench/code-workbench.component';
import { InlineBlankModalComponent } from '../inline-blank-modal/inline-blank-modal.component';
import { InlineStatementModalComponent } from '../inline-statement-modal/inline-statement-modal.component';
import { InlineStatementPanelComponent } from '../inline-statement-panel/inline-statement-panel.component';
import {
  EditorSelection,
  LineMark,
  LineSpan,
  MonacoEditorComponent,
} from '../monaco/monaco-editor.component';

/** Step of the professor's setup. */
export type AuthoringPhase = 'code' | 'answer';

const PHASES: readonly AuthoringPhase[] = ['code', 'answer'];

/** Panel of the side column. */
type SideTab = 'statement' | 'answer';

let nextAuthoringId = 0;

/**
 * The professor's workbench of an inline challenge, in two steps: write the code and define the
 * answer on it; «Guardar desafío» saves from either one. Bug hunting marks the reference lines;
 * code completion turns fragments of the code into blanks and configures each one in a dialog.
 * The statement and the answer share a side column with tabs; what keeps the challenge from being
 * saved is listed in a panel that takes the professor to each problem. The page keeps the files
 * and saves them; this component only emits the changes.
 */
@Component({
  selector: 'app-inline-authoring-workbench',
  imports: [
    GenericBadge,
    GenericButton,
    GenericIcon,
    GenericPageLoading,
    GenericPopover,
    GenericRadioGroup,
    GenericSpinner,
    GenericStepper,
    GenericTabs,
    GenericTitle,
    BlankAuthoringViewComponent,
    BugLineMarkerComponent,
    CodeWorkbenchComponent,
    InlineBlankModalComponent,
    InlineStatementModalComponent,
    InlineStatementPanelComponent,
    MonacoEditorComponent,
    TPipe,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <section class="authoring" [attr.aria-labelledby]="titleId">
      <header class="head-grid" [class.head-wide]="reading() || focusMode()">
        <div class="head-main">
          <div class="titles">
            <p class="eyebrow">
              {{ 'inlineWorkbench.authoring.eyebrow' | t: { kind: kindLabel() } }}
            </p>
            <generic-title [level]="1" [attr.id]="titleId">{{ challengeTitle() }}</generic-title>
          </div>
          <!-- Beside the title, so it stays on screen while the editor is expanded. ui-review: the frame of the kit GenericStepper below, not hand-built steps. -->
          <nav class="steps" [attr.aria-label]="'inlineWorkbench.authoring.stepsLabel' | t">
            <generic-stepper
              [steps]="steps()"
              [currentIndex]="phaseIndex()"
              (stepClick)="goTo(phases[$event.index])"
            />
          </nav>
        </div>
        <div class="head-side">
          <generic-badge [tone]="readiness().tone" [appearance]="readiness().appearance" size="md">
            @if (readiness().icon; as icon) {
              <generic-icon [name]="icon" [size]="14" />
            }
            {{ readinessLabel() }}
          </generic-badge>
        </div>
      </header>

      <div class="layout" [class.layout-reading]="reading()" [class.layout-focus]="focusMode()">
        <div class="editor">
          <app-code-workbench
            [fileName]="fileName()"
            [instruction]="instruction()"
            [status]="editorStatus()"
            [meta]="editorMeta()"
          >
            <div workbenchTools class="tools">
              <!--
                The only way between the two steps besides the stepper: it toggles the editor from
                the code to the answer and back, and stands out from the other tools.
              -->
              @if (phase() === 'code') {
                <generic-button variant="secondary" size="sm" (click)="goTo('answer')">
                  <generic-icon [name]="isBugHunting() ? 'search' : 'cloze'" [size]="16" />
                  {{
                    (isBugHunting()
                      ? 'inlineWorkbench.tools.markBugs'
                      : 'inlineWorkbench.tools.markBlanks'
                    ) | t
                  }}
                </generic-button>
              } @else {
                <generic-button variant="secondary" size="sm" (click)="goTo('code')">
                  <generic-icon name="edit" [size]="16" />
                  {{ 'inlineWorkbench.tools.editCode' | t }}
                </generic-button>
              }
              @if (isBugHunting() && phase() === 'answer' && markBlocks().length > 0) {
                <generic-button variant="ghost" size="sm" (click)="clearMarks()">
                  {{ 'inlineWorkbench.tools.clearMarks' | t }}
                </generic-button>
              }
              <generic-button variant="ghost" size="sm" (click)="focusMode.set(!focusMode())">
                {{
                  (focusMode() ? 'inlineWorkbench.tools.exitFocus' : 'inlineWorkbench.tools.focus')
                    | t
                }}
              </generic-button>
            </div>
            @if (phase() === 'code' && editorWait(); as wait) {
              <!-- The repository is not ready: the editor waits, the rest stays usable. -->
              <div
                class="monaco loading"
                data-testid="editor-repository-wait"
                [attr.aria-busy]="wait === 'loading' ? 'true' : null"
              >
                @if (wait === 'loading') {
                  <!-- Level 2: it comes right after the workbench h1, before the side panel h2. -->
                  <generic-page-loading
                    [title]="'practicalAuthoringV2.editorWait.loadingTitle' | t"
                    [description]="'practicalAuthoringV2.editorWait.loadingBody' | t"
                    [level]="2"
                  />
                } @else {
                  <p role="status">{{ 'practicalAuthoringV2.editorWait.unavailable' | t }}</p>
                }
              </div>
            } @else if (phase() === 'code') {
              <div class="monaco">
                @defer {
                  <app-monaco-editor
                    [value]="source()"
                    [language]="monacoLanguage()"
                    [theme]="monacoTheme()"
                    [ariaLabel]="'inlineWorkbench.authoring.codeEditorLabel' | t"
                    [tabFocusHint]="'practicalAuthoringV2.tabFocusHint' | t"
                    [selectionActionLabel]="
                      isBugHunting() ? null : ('inlineWorkbench.authoring.markFragment' | t)
                    "
                    [showSelectionMenu]="!isBugHunting()"
                    [canActOnSelection]="canMarkSelection"
                    [highlightPattern]="isBugHunting() ? null : markerPattern"
                    [lineMarks]="monacoMarks()"
                    (valueChange)="onCodeEdited($event)"
                    (lineMarksChange)="followMarks($event)"
                    (selectionAction)="markFromEditor($event)"
                  />
                } @placeholder {
                  <div class="loading">
                    <generic-spinner size="sm" [label]="'contentPage.loadingEditor' | t" />
                  </div>
                }
              </div>
            } @else if (isBugHunting()) {
              <app-bug-line-marker
                class="code-view"
                [lines]="lines()"
                [language]="monacoLanguage()"
                [ranges]="markBlocks()"
                [label]="'inlineWorkbench.authoring.codeLabel' | t"
                [tag]="'inlineWorkbench.marker.teacherTag' | t"
                (rangesChange)="setBugs($event)"
              />
            } @else {
              <app-blank-authoring-view
                class="code-view"
                [source]="source()"
                [language]="monacoLanguage()"
                [blanks]="keyDraft().blanks"
                [label]="'inlineWorkbench.authoring.codeLabel' | t"
                (configure)="openBlank($event)"
                (markFragment)="markFragment($event)"
              />
            }
          </app-code-workbench>
          @if (undoMarks()) {
            <div class="undo" role="status">
              <span>{{ 'inlineWorkbench.marksCleared' | t }}</span>
              <generic-button variant="ghost" size="sm" (click)="undoClear()">
                {{ 'inlineWorkbench.undo' | t }}
              </generic-button>
            </div>
          }
        </div>

        @if (!focusMode()) {
          <aside class="side" [attr.aria-label]="'inlineWorkbench.authoring.sideLabel' | t">
            <generic-tabs
              #tabsRef
              [tabs]="tabs()"
              [activeId]="tab()"
              (tabChange)="selectTab($event.id)"
            />
            <div
              class="panel"
              role="tabpanel"
              [id]="tabsRef.panelId(tab())"
              [attr.aria-labelledby]="tabsRef.tabId(tab())"
            >
              @if (tab() === 'statement') {
                <app-inline-statement-panel
                  [statement]="statement()"
                  [editable]="true"
                  [reading]="reading()"
                  (edit)="openStatement()"
                  (readingChange)="reading.set($event)"
                />
              } @else if (isBugHunting()) {
                <div class="list-head">
                  <generic-title [level]="2">
                    {{ 'inlineWorkbench.authoring.bugsTitle' | t }}
                  </generic-title>
                  <generic-badge tone="gold" appearance="soft" size="sm">
                    {{ 'inlineWorkbench.markedCount' | t: { count: markedLineCount() } }}
                  </generic-badge>
                </div>
                @if (markBlocks().length === 0) {
                  <p class="hint">{{ 'inlineWorkbench.authoring.bugsEmpty' | t }}</p>
                } @else {
                  <ul class="items">
                    @for (block of markBlocks(); track block.from) {
                      <li class="item">
                        <generic-button variant="link" size="sm" (click)="jumpTo(block)">
                          {{ blockLabel(block) }}
                        </generic-button>
                        <generic-button
                          variant="ghost"
                          size="sm"
                          iconOnly
                          [ariaLabel]="
                            'inlineWorkbench.removeBlock' | t: { lines: blockLabel(block) }
                          "
                          (click)="removeBlock(block)"
                        >
                          <generic-icon name="close" [size]="16" />
                        </generic-button>
                      </li>
                    }
                  </ul>
                }
              } @else {
                <div class="list-head">
                  <generic-title [level]="2">
                    {{ 'inlineWorkbench.authoring.blanksTitle' | t }}
                  </generic-title>
                  <generic-badge tone="primary" appearance="soft" size="sm">
                    {{
                      'inlineWorkbench.authoring.blanksCount' | t: { count: blankItems().length }
                    }}
                  </generic-badge>
                </div>
                @if (blankItems().length === 0) {
                  <p class="hint">{{ 'inlineWorkbench.authoring.blanksEmpty' | t }}</p>
                } @else {
                  <ul class="items">
                    @for (item of blankItems(); track item.id) {
                      <li class="item">
                        <span class="item-text">
                          <strong>
                            {{ 'inlineAttempt.blanks.label' | t: { n: item.number } }}
                          </strong>
                          <span class="item-meta">
                            {{ 'inlineWorkbench.lineLabel' | t: { line: item.line } }}
                          </span>
                        </span>
                        <generic-button
                          variant="ghost"
                          size="sm"
                          [ariaLabel]="
                            'inlineWorkbench.authoring.configureNamed' | t: { n: item.number }
                          "
                          (click)="openBlank(item.id)"
                        >
                          {{ 'inlineWorkbench.authoring.configure' | t }}
                        </generic-button>
                      </li>
                    }
                  </ul>
                }
                <div class="settings">
                  <generic-radio-group
                    name="inline-answer-mode"
                    [label]="'inlineWorkbench.settings.answerMode' | t"
                    [options]="answerModeOptions()"
                    [value]="keyDraft().answerMode"
                    (valueChange)="setAnswerMode($event)"
                  />
                  <generic-radio-group
                    name="inline-scoring-mode"
                    [label]="'inlineWorkbench.settings.scoring' | t"
                    [options]="scoringOptions()"
                    [value]="keyDraft().scoringMode"
                    (valueChange)="setScoringMode($event)"
                  />
                  <p class="hint">{{ 'inlineWorkbench.settings.note' | t }}</p>
                </div>
              }
            </div>
            <p class="tip">{{ tip() }}</p>
          </aside>
        }
      </div>

      <div class="actions-bar">
        <p class="save-state" [class.save-state-saved]="isSaved()" role="status">
          @if (isSaved()) {
            <generic-icon name="check" [size]="16" />
          }
          {{ saveState() }}
        </p>
        <!-- Moving between the steps lives in the editor toolbar; this bar only saves. -->
        <div class="actions">
          @if (issues().length > 0) {
            <generic-popover
              placement="top"
              alignment="end"
              [width]="340"
              [triggerLabel]="'inlineWorkbench.warnings.trigger' | t: { count: issues().length }"
              [panelLabel]="'inlineWorkbench.warnings.title' | t"
              [(open)]="warningsOpen"
            >
              <generic-badge popoverTrigger tone="gold" appearance="soft" size="md">
                <generic-icon name="alert" [size]="14" />
                {{ 'inlineWorkbench.warnings.trigger' | t: { count: issues().length } }}
              </generic-badge>
              <section class="warnings">
                <generic-title [level]="3">
                  {{ 'inlineWorkbench.warnings.title' | t }}
                </generic-title>
                <ul class="warning-list">
                  @for (issue of issues(); track $index) {
                    <li>
                      <generic-button variant="link" size="sm" (click)="fixIssue(issue)">
                        {{ issueText(issue) }}
                      </generic-button>
                    </li>
                  }
                </ul>
              </section>
            </generic-popover>
          }
          <generic-button variant="primary" [disabled]="saving()" (click)="requestSave()">
            @if (saving()) {
              {{ 'common.actions.saving' | t }}
            } @else {
              {{ saveLabel() || ('inlineWorkbench.actions.save' | t) }}
            }
          </generic-button>
        </div>
      </div>
      <p class="tpi-sr-only" aria-live="polite">{{ announcement() }}</p>
    </section>

    <!-- Outside the grid of the workbench: an empty modal host there adds a row gap under the bar. -->

    <app-inline-statement-modal
      [open]="statementOpen()"
      [statement]="statement()"
      [saving]="savingStatement()"
      [error]="statementAttempted() ? statementError() : ''"
      (save)="submitStatement($event)"
      (closed)="statementOpen.set(false)"
    />
    <!-- ui-review: @let declares a template variable, it is not copy -->
    @let editing = editedBlank();
    <app-inline-blank-modal
      [open]="!!editing"
      [number]="editing?.number ?? 0"
      [line]="editing?.line ?? 0"
      [mode]="keyDraft().answerMode"
      [correct]="editing?.correct ?? ''"
      [alternatives]="editing?.alternatives ?? []"
      (saved)="saveBlank($event)"
      (removed)="deleteBlank()"
      (closed)="editingBlank.set(null)"
    />
  `,
  styleUrls: [
    '../inline-attempt-workbench/inline-attempt-workbench.component.css',
    './inline-authoring-workbench.component.css',
  ],
})
export class InlineAuthoringWorkbenchComponent {
  /** Name of the challenge, heading the workbench (not a native `title` tooltip). */
  readonly challengeTitle = input.required<string>();
  /** Bug hunting or code completion. */
  readonly type = input.required<ChallengeType>();
  /** Name of the language, shown under the code. */
  readonly languageLabel = input('');
  /** Monaco id of the language. */
  readonly monacoLanguage = input('java');
  /** Monaco theme, following the app. */
  readonly monacoTheme = input('vs');
  /** Name of the file of the code. */
  readonly fileName = input('Main.java');
  /** The code, with the markers of its blanks. */
  readonly source = input.required<string>();
  /** The answer key being edited. */
  readonly keyDraft = input.required<AnswerKeyDraft>();
  /** The saved statement. */
  readonly statement = input.required<string>();
  /** Whether the page is saving the statement or the challenge. */
  readonly saving = input(false);
  /** Why the last save of the statement failed. */
  readonly statementError = input('');
  /** How many statement saves ended well; one more closes the statement dialog. */
  readonly statementSaves = input(0);
  /** Whether the last save of the challenge succeeded. */
  readonly saved = input(false);
  /** Whether the code or the key changed since the last save. */
  readonly dirty = input(false);
  /**
   * Label of the save, naming where the page goes once the challenge is saved; «Guardar desafío»
   * when the page leaves it empty.
   */
  readonly saveLabel = input('');
  /**
   * Why the code editor holds a notice instead of Monaco: `loading` while the repository is being
   * created, `unavailable` when it failed; null shows the editor.
   */
  readonly editorWait = input<'loading' | 'unavailable' | null>(null);
  /** Emits the edited code. */
  readonly sourceChange = output<string>();
  /** Emits the edited answer key. */
  readonly keyChange = output<AnswerKeyDraft>();
  /** Emits the statement to save. */
  readonly statementSave = output<string>();
  /** Emits when the professor saves the challenge. */
  readonly save = output<void>();

  readonly phases = PHASES;
  readonly markerPattern = BLANK_MARKER_PATTERN;
  readonly titleId = `inline-authoring-title-${nextAuthoringId++}`;
  readonly tab = signal<SideTab>('statement');
  readonly reading = signal(false);
  readonly focusMode = signal(false);
  readonly warningsOpen = signal(false);
  readonly statementOpen = signal(false);
  /** Whether a save of the statement was asked since the dialog opened. */
  readonly statementAttempted = signal(false);
  /** Id of the blank whose configuration is open. */
  readonly editingBlank = signal<string | null>(null);
  /** Marks removed by «Limpiar marcas», kept to undo it. */
  readonly undoMarks = signal<readonly LineRange[] | null>(null);
  readonly announcement = signal('');

  private readonly i18n = inject(I18nPort);
  private readonly injector = inject(Injector);
  private readonly marker = viewChild(BugLineMarkerComponent);
  private readonly codeEditor = viewChild(MonacoEditorComponent);
  /** Step the professor chose; until then the setup starts where it makes sense. */
  private readonly chosenPhase = signal<AuthoringPhase | null>(null);
  private readonly awaitingStatement = signal(false);
  /** Statement saves already seen, to tell when the page saved one more. */
  private seenStatementSaves: number | null = null;

  /** The step shown: the code first when there is none yet, otherwise the answer. */
  readonly phase = computed<AuthoringPhase>(
    () => this.chosenPhase() ?? (this.source().trim() ? 'answer' : 'code'),
  );
  readonly phaseIndex = computed(() => PHASES.indexOf(this.phase()));
  readonly isBugHunting = computed(() => this.type() === ChallengeType.BugHunting);
  readonly lines = computed(() => linesOf(this.source()));
  readonly markBlocks = computed(() => normalizeBlocks(this.keyDraft().bugs.map(bug => bug.lines)));
  readonly markedLineCount = computed(() =>
    this.markBlocks().reduce((total, block) => total + block.to - block.from + 1, 0),
  );
  readonly issues = computed(() =>
    authoringIssues(this.statement(), this.source(), this.keyDraft()),
  );
  readonly savingStatement = computed(() => this.awaitingStatement() && this.saving());

  /** The blanks of the key, numbered and placed in the code. */
  readonly blankItems = computed(() => {
    const numbers = blankNumbers(this.source());
    return this.keyDraft()
      .blanks.map(blank => ({
        id: blank.id,
        number: numbers.get(blank.id) ?? 0,
        line: blankLine(this.source(), blank.id) ?? 0,
      }))
      .sort((first, second) => first.number - second.number);
  });

  /** The blank whose configuration is open, with what the dialog shows. */
  readonly editedBlank = computed(() => {
    const id = this.editingBlank();
    const blank = this.keyDraft().blanks.find(candidate => candidate.id === id);
    if (!id || !blank) return null;
    return {
      number: blankNumbers(this.source()).get(id) ?? 0,
      line: blankLine(this.source(), id) ?? 0,
      correct: blank.correct,
      alternatives: blankAlternatives(blank, this.keyDraft().answerMode),
    };
  });

  /** Lines marked as bugs, drawn on the code editor while the code changes. */
  readonly monacoMarks = computed<LineMark[]>(() => {
    this.i18n.lang();
    if (!this.isBugHunting()) return [];
    const tag = this.i18n.t('inlineWorkbench.marker.teacherTag');
    return this.markBlocks().map(block => ({ ...block, label: tag }));
  });

  readonly kindLabel = computed(() => {
    this.i18n.lang();
    return this.i18n.t(`inlineAttempt.kind.${this.type()}`);
  });

  readonly steps = computed<GenericStep[]>(() => {
    this.i18n.lang();
    return PHASES.map(phase => ({
      id: phase,
      label: this.i18n.t(`inlineWorkbench.authoring.steps.${phase}`),
    }));
  });

  readonly instruction = computed(() => {
    this.i18n.lang();
    const kind = this.isBugHunting() ? 'Bugs' : 'Blanks';
    return this.i18n.t(`inlineWorkbench.authoring.instruction.${this.phase()}${kind}`);
  });

  readonly tip = computed(() => {
    this.i18n.lang();
    return this.i18n.t(
      this.isBugHunting()
        ? 'inlineWorkbench.authoring.tipBugs'
        : 'inlineWorkbench.authoring.tipBlanks',
    );
  });

  readonly tabs = computed<GenericTabItem[]>(() => {
    this.i18n.lang();
    return [
      { id: 'statement', label: this.i18n.t('inlineWorkbench.tabs.statement') },
      { id: 'answer', label: this.i18n.t('inlineWorkbench.tabs.answer') },
    ];
  });

  readonly editorStatus = computed(() => {
    this.i18n.lang();
    return this.isBugHunting()
      ? this.i18n.t('inlineWorkbench.markedCount', { count: this.markedLineCount() })
      : this.i18n.t('inlineWorkbench.authoring.blanksCount', { count: this.blankItems().length });
  });

  readonly editorMeta = computed(() => {
    this.i18n.lang();
    const lines = this.i18n.t('inlineWorkbench.lineCount', { count: this.lines().length });
    return this.languageLabel() ? `${this.languageLabel()} · ${lines}` : lines;
  });

  readonly readiness = computed(() => statusView(this.issues().length > 0 ? 'attention' : 'done'));

  readonly readinessLabel = computed(() => {
    this.i18n.lang();
    if (this.issues().length > 0) {
      return this.i18n.t('inlineWorkbench.warnings.trigger', { count: this.issues().length });
    }
    return this.i18n.t(
      this.saved() && !this.dirty()
        ? 'inlineWorkbench.authoring.readySaved'
        : 'inlineWorkbench.authoring.ready',
    );
  });

  readonly saveState = computed(() => {
    this.i18n.lang();
    if (this.saving() && !this.awaitingStatement()) {
      return this.i18n.t('common.actions.saving');
    }
    if (this.dirty()) return this.i18n.t('inlineWorkbench.authoring.unsaved');
    return this.i18n.t(
      this.saved() ? 'inlineWorkbench.authoring.savedState' : 'inlineWorkbench.authoring.clean',
    );
  });

  readonly answerModeOptions = computed<GenericRadioOption[]>(() => {
    this.i18n.lang();
    return [
      { value: 'OPTIONS', label: this.i18n.t('inlineWorkbench.settings.options') },
      { value: 'FREE_TEXT', label: this.i18n.t('inlineWorkbench.settings.written') },
    ];
  });

  readonly scoringOptions = computed<GenericRadioOption[]>(() => {
    this.i18n.lang();
    return [
      { value: 'ALL_OR_NOTHING', label: this.i18n.t('inlineWorkbench.settings.allOrNothing') },
      { value: 'PROPORTIONAL', label: this.i18n.t('inlineWorkbench.settings.proportional') },
    ];
  });

  /** Whether the challenge is saved as it is shown. */
  readonly isSaved = computed(() => this.saved() && !this.dirty());

  constructor() {
    // The statement dialog closes once the page counts one more statement saved; a failure only
    // shows on its field and keeps it open.
    effect(() => {
      const saves = this.statementSaves();
      untracked(() => {
        const previous = this.seenStatementSaves;
        this.seenStatementSaves = saves;
        if (previous === null || saves === previous || !this.awaitingStatement()) return;
        this.awaitingStatement.set(false);
        this.statementOpen.set(false);
        this.announce('inlineWorkbench.statementModal.saved');
      });
    });
  }

  /** Tells whether a selection of the code editor can become a blank. */
  readonly canMarkSelection = (selection: EditorSelection): boolean =>
    isMarkableSpan(this.source(), selection);

  /**
   * Takes the code typed in the editor. Typing fixes the step on the code, so writing the first
   * line of an empty challenge does not move the professor on to the answer.
   * @param source the code
   */
  onCodeEdited(source: string): void {
    if (this.chosenPhase() === null) this.chosenPhase.set('code');
    this.sourceChange.emit(source);
  }

  /**
   * Goes to a step; the side column follows it.
   * @param phase the step
   */
  goTo(phase: AuthoringPhase | undefined): void {
    if (!phase) return;
    this.chosenPhase.set(phase);
    this.undoMarks.set(null);
    if (phase === 'answer') this.selectTab('answer');
  }

  /**
   * Shows a panel of the side column; the answer panel leaves the reading mode.
   * @param id the tab
   */
  selectTab(id: string): void {
    const tab: SideTab = id === 'answer' ? 'answer' : 'statement';
    if (tab === 'answer') this.reading.set(false);
    this.tab.set(tab);
  }

  /**
   * Readable lines of a block.
   * @param block the block
   * @returns «Línea 5» or «Líneas 5–7»
   */
  blockLabel(block: LineRange): string {
    return block.from === block.to
      ? this.i18n.t('inlineWorkbench.lineLabel', { line: block.from })
      : this.i18n.t('inlineWorkbench.blockLabel', { from: block.from, to: block.to });
  }

  /**
   * Text of a problem of the setup.
   * @param issue the problem
   * @returns what to do about it
   */
  issueText(issue: AuthoringIssue): string {
    return 'blankId' in issue
      ? this.i18n.t(`inlineWorkbench.issues.${issue.kind}`, { n: issue.number })
      : this.i18n.t(`inlineWorkbench.issues.${issue.kind}`);
  }

  /**
   * Takes the professor to a problem of the setup.
   * @param issue the problem
   */
  fixIssue(issue: AuthoringIssue): void {
    this.warningsOpen.set(false);
    switch (issue.kind) {
      case 'statement':
        this.selectTab('statement');
        this.openStatement();
        return;
      case 'code':
      case 'duplicateBlank':
        this.goTo('code');
        return;
      case 'blankAnswer':
      case 'blankOptions':
        this.goTo('answer');
        this.openBlank(issue.blankId);
        return;
      default:
        this.goTo('answer');
    }
  }

  /** Saves the challenge, or opens the list of what keeps it from being saved. */
  requestSave(): void {
    if (this.saving()) return;
    if (this.issues().length > 0) {
      this.warningsOpen.set(true);
      this.announce('inlineWorkbench.warnings.blocked');
      return;
    }
    this.save.emit();
  }

  openStatement(): void {
    this.statementAttempted.set(false);
    this.statementOpen.set(true);
  }

  /**
   * Asks the page to save the statement; the dialog closes once it is saved.
   * @param statement the statement typed
   */
  submitStatement(statement: string): void {
    this.statementAttempted.set(true);
    this.awaitingStatement.set(true);
    this.statementSave.emit(statement);
  }

  /**
   * Replaces the bugs with the marked blocks.
   * @param ranges the blocks
   */
  setBugs(ranges: readonly LineRange[]): void {
    this.undoMarks.set(null);
    this.keyChange.emit(withBugBlocks(this.keyDraft(), ranges));
  }

  /**
   * Unmarks a block of the list.
   * @param block the block
   */
  removeBlock(block: LineRange): void {
    this.setBugs(unmarkLineSpan(this.markBlocks(), block.from, block.to));
  }

  /** Unmarks every line, keeping them to undo it. */
  clearMarks(): void {
    const marks = this.markBlocks();
    this.setBugs([]);
    this.undoMarks.set(marks);
  }

  /** Brings back the marks «Limpiar marcas» removed. */
  undoClear(): void {
    const marks = this.undoMarks();
    if (marks) this.setBugs(marks);
  }

  /**
   * Goes to the first line of a block in the code.
   * @param block the block
   */
  jumpTo(block: LineRange): void {
    if (this.phase() === 'code') this.goTo('answer');
    afterNextRender(() => this.marker()?.focusLine(block.from), { injector: this.injector });
  }

  /**
   * Follows the marks the code editor moved while the code was edited.
   * @param spans the new lines of each block, in order
   */
  followMarks(spans: readonly LineSpan[]): void {
    const blocks = this.markBlocks();
    const moved =
      spans.length === blocks.length &&
      spans.some((span, index) => span.from !== blocks[index].from || span.to !== blocks[index].to);
    if (moved) this.keyChange.emit(withBugBlocks(this.keyDraft(), spans));
  }

  /**
   * Turns a fragment selected in the code editor into a blank; the edit goes through the editor,
   * so Ctrl+Z undoes it.
   * @param selection the selection
   */
  markFromEditor(selection: EditorSelection): void {
    const marked = markBlank(this.source(), this.keyDraft(), selection);
    if (!marked) {
      this.announce('inlineWorkbench.authoring.markInvalid');
      return;
    }
    // The key goes first: the page keeps a blank by id once the code arrives.
    this.keyChange.emit(marked.key);
    const editor = this.codeEditor();
    if (editor) {
      editor.replaceRange(selection.start, selection.end, this.markerOf(marked, selection));
    } else {
      this.sourceChange.emit(marked.source);
    }
    this.afterMark(marked.blankId);
  }

  /**
   * Turns a fragment selected in the code into a blank.
   * @param span the fragment
   */
  markFragment(span: CodeSpan): void {
    const marked = markBlank(this.source(), this.keyDraft(), span);
    if (!marked) {
      this.announce('inlineWorkbench.authoring.markInvalid');
      return;
    }
    this.keyChange.emit(marked.key);
    this.sourceChange.emit(marked.source);
    this.afterMark(marked.blankId);
  }

  /**
   * Opens the configuration of a blank.
   * @param blankId the blank
   */
  openBlank(blankId: string): void {
    this.editingBlank.set(blankId);
  }

  /**
   * Applies the configuration of the open blank.
   * @param settings its correct answer and alternatives
   */
  saveBlank(settings: BlankSettings): void {
    const id = this.editingBlank();
    if (!id) return;
    const number = blankNumbers(this.source()).get(id) ?? 0;
    this.keyChange.emit(configureBlank(this.keyDraft(), id, settings));
    this.editingBlank.set(null);
    this.announce('inlineWorkbench.blankModal.saved', { n: number });
  }

  /** Removes the open blank, putting its answer back in the code. */
  deleteBlank(): void {
    const id = this.editingBlank();
    if (!id) return;
    const number = blankNumbers(this.source()).get(id) ?? 0;
    const removed = removeBlank(this.source(), this.keyDraft(), id);
    this.keyChange.emit(removed.key);
    this.sourceChange.emit(removed.source);
    this.editingBlank.set(null);
    this.announce('inlineWorkbench.blankModal.removed', { n: number });
  }

  /**
   * Changes how the student answers every blank.
   * @param mode the answer mode
   */
  setAnswerMode(mode: string | undefined): void {
    if (mode === 'OPTIONS' || mode === 'FREE_TEXT') {
      this.keyChange.emit(withAnswerMode(this.keyDraft(), mode));
    }
  }

  /**
   * Changes how the blanks add up.
   * @param mode the scoring mode
   */
  setScoringMode(mode: string | undefined): void {
    if (mode === 'ALL_OR_NOTHING' || mode === 'PROPORTIONAL') {
      this.keyChange.emit(withScoringMode(this.keyDraft(), mode));
    }
  }

  /**
   * Text that replaces the selection in the code editor: the marker of the new blank. The
   * selection may carry spaces around it, which stay in the code.
   */
  private markerOf(marked: { readonly source: string }, selection: EditorSelection): string {
    const source = this.source();
    const before = source.slice(0, selection.start);
    const after = source.slice(selection.end);
    return marked.source.slice(before.length, marked.source.length - after.length);
  }

  /**
   * A blank just marked opens its configuration right away, however the student answers: with
   * options it needs its wrong ones, and written it is where the other accepted answers go.
   */
  private afterMark(blankId: string): void {
    this.editingBlank.set(blankId);
  }

  private announce(key: string, params?: Record<string, string | number>): void {
    this.announcement.set(this.i18n.t(key, params));
  }
}
