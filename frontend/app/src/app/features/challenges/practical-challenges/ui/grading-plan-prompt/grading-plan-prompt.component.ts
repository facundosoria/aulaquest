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
  output,
  signal,
} from '@angular/core';

import {
  GenericBadge,
  GenericButton,
  GenericCallout,
  GenericIcon,
  GenericInput,
  GenericSkeleton,
  GenericTextarea,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../../core/i18n';

import { PlanIssue } from '../../data-access/grading-plan-draft';
import { planIssueText } from '../../data-access/grading-plan-issue-text';
import { PlanPromptEntry } from '../../data-access/grading-plan.models';
import { promptsMarkdownParts } from '../../data-access/llm-grading-prompt.markdown';
import { POLICY_ORIGINAL } from '../../data-access/llm-grading-prompt.policy';
import { LlmGradingInstructionSection } from '../../data-access/llm-grading-rubric.models';

/** Whitespace does not make the rules different from the platform's. */
const collapse = (text: string): string => text.replace(/\s+/g, ' ').trim();

/** Longest description of a criterion the backend accepts. */
const CRITERION_DESCRIPTION_MAX_LENGTH = 8000;

/** An edit of the teacher's text of one AI criterion. */
export interface PlanPromptCriterionChange {
  readonly itemId: string;
  readonly label?: string;
  readonly description?: string;
}

/** One AI criterion of the plan as the prompt document lists it. */
export interface PlanPromptCriterion {
  readonly itemId: string;
  /** Position of the item in the plan, which its issues carry. */
  readonly index: number;
  readonly label: string;
  readonly description: string;
  readonly weight: number;
}

/**
 * The prompt the AI items of a plan will send, as one document. Edit makes the teacher's own parts
 * editable in place: the name and description of each AI criterion and the existing sections of the
 * private guidance (nothing is added or removed here). The platform
 * rules are set by the system and stay read-only (a plan that already carries its own rules keeps
 * showing them); the criteria, the data of each correction and the shape of the answer are completed
 * by the system and stay locked, because the model's answer is read against them. The
 * action that approves is open at any time: on an unsaved or edited prompt it saves the plan and
 * approves it in one step, and approving is explicit and final until the prompt changes again.
 */
@Component({
  selector: 'app-grading-plan-prompt',
  imports: [
    GenericBadge,
    GenericButton,
    GenericCallout,
    GenericIcon,
    GenericInput,
    GenericSkeleton,
    GenericTextarea,
    TPipe,
  ],
  template: `
    <section
      class="prompt"
      data-testid="prompt-panel"
      [attr.aria-label]="'rubricAuthoring.gradingPlan.prompt.title' | t"
    >
      <header class="head">
        @if (showTitle()) {
          <h3 class="title">{{ 'rubricAuthoring.gradingPlan.prompt.title' | t }}</h3>
        }
        <generic-badge size="sm" [tone]="draft() ? 'neutral' : approved() ? 'success' : 'gold'">
          {{
            (draft()
              ? 'rubricAuthoring.gradingPlan.prompt.draft'
              : approved()
                ? 'rubricAuthoring.gradingPlan.prompt.approved'
                : 'rubricAuthoring.gradingPlan.prompt.pending'
            ) | t
          }}
        </generic-badge>
        @if (custom()) {
          <generic-badge size="sm" tone="gold" appearance="outline">
            {{ 'rubricAuthoring.gradingPlan.prompt.custom' | t }}
          </generic-badge>
        }
      </header>

      @if (!first() && loading()) {
        <generic-skeleton variant="card" [lines]="3" />
      } @else if (!first() && failed()) {
        <generic-callout tone="danger" density="compact">
          <p>{{ 'rubricAuthoring.gradingPlan.prompt.loadFailed' | t }}</p>
          <generic-button action variant="secondary" size="sm" (click)="retry.emit()">
            {{ 'rubricAuthoring.retry' | t }}
          </generic-button>
        </generic-callout>
      } @else if (first(); as current) {
        @if (failed()) {
          <!-- The text on screen is the last one that could be read: the editor never goes away. -->
          <generic-callout tone="warning" density="compact">
            <p>{{ 'rubricAuthoring.gradingPlan.prompt.loadFailed' | t }}</p>
            <generic-button action variant="secondary" size="sm" (click)="retry.emit()">
              {{ 'rubricAuthoring.retry' | t }}
            </generic-button>
          </generic-callout>
        }
        <p class="note">
          {{
            (draft()
              ? 'rubricAuthoring.gradingPlan.prompt.draftNote'
              : 'rubricAuthoring.gradingPlan.prompt.note'
            ) | t
          }}
        </p>
        @if (shown().length > 1) {
          <p class="note">{{ 'rubricAuthoring.gradingPlan.prompt.perItemNote' | t }}</p>
        }
        @if (translated() && !custom()) {
          <p class="note">{{ 'llmPromptApproval.policy.note' | t }}</p>
        }

        <div
          class="frame"
          role="region"
          tabindex="0"
          [attr.aria-label]="'llmPromptApproval.document.label' | t"
        >
          <div class="text rules" [textContent]="rulesView()"></div>
          @if (editing()) {
            @if (criteria().length > 0) {
              <fieldset class="guidance" data-testid="prompt-criteria-editor">
                <legend class="guidance-title">
                  {{ 'rubricAuthoring.gradingPlan.prompt.criteriaTitle' | t }}
                </legend>
                @for (criterion of criteria(); track criterion.itemId) {
                  <article
                    class="section"
                    data-testid="prompt-criterion"
                    [attr.data-item]="criterion.itemId"
                  >
                    <generic-input
                      [label]="'rubricAuthoring.gradingPlan.row.aiLabel' | t"
                      [value]="criterion.label"
                      [required]="true"
                      [error]="criterionError(criterion.index, 'label')"
                      (valueChange)="changeCriterion(criterion.itemId, { label: $event })"
                    />
                    <generic-textarea
                      [label]="'rubricAuthoring.gradingPlan.row.aiDescription' | t"
                      [value]="criterion.description"
                      [rows]="4"
                      [maxLength]="maxDescriptionLength"
                      [required]="true"
                      [error]="criterionError(criterion.index, 'description')"
                      (valueChange)="changeCriterion(criterion.itemId, { description: $event })"
                    />
                  </article>
                }
              </fieldset>
            }
            @if (sections().length > 0) {
              <fieldset class="guidance" data-testid="prompt-guidance-editor">
                <legend class="guidance-title">
                  {{ 'rubricAuthoring.gradingPlan.prompt.guidanceTitle' | t }}
                </legend>
                <p class="note">{{ 'rubricAuthoring.gradingPlan.prompt.guidanceHint' | t }}</p>
                @for (section of sections(); track section.sectionId; let index = $index) {
                  <article
                    class="section"
                    data-testid="prompt-guidance-section"
                    [attr.data-section]="section.sectionId"
                  >
                    <generic-input
                      [label]="'llmGradingRubric.sections.titleLabel' | t"
                      [value]="section.title"
                      [required]="true"
                      [error]="sectionError(index, 'title')"
                      (valueChange)="changeTitle(index, $event)"
                    />
                    <generic-textarea
                      [label]="'llmGradingRubric.sections.content' | t"
                      [value]="section.content"
                      [rows]="4"
                      [required]="true"
                      [error]="sectionError(index, 'content')"
                      (valueChange)="changeContent(index, $event)"
                    />
                  </article>
                }
              </fieldset>
            }
          } @else {
            @if (draft()) {
              @if (criteria().length > 0) {
                <div
                  class="locked"
                  [attr.aria-label]="'rubricAuthoring.gradingPlan.prompt.criteriaTitle' | t"
                >
                  <p class="locked-note">
                    <generic-icon name="bot" [size]="14" />
                    {{ 'rubricAuthoring.gradingPlan.prompt.criteriaTitle' | t }}
                  </p>
                  <div class="text" [textContent]="draftCriteriaView()"></div>
                  <p class="note">{{ 'rubricAuthoring.gradingPlan.prompt.guidanceNote' | t }}</p>
                </div>
              }
            } @else {
              <div
                class="locked"
                [attr.aria-label]="'rubricAuthoring.gradingPlan.prompt.criteriaTitle' | t"
              >
                <p class="locked-note">
                  <generic-icon name="bot" [size]="14" />
                  {{ 'rubricAuthoring.gradingPlan.prompt.criteriaTitle' | t }}
                </p>
                <div class="text" [textContent]="parts().rest"></div>
                <p class="note">{{ 'rubricAuthoring.gradingPlan.prompt.guidanceNote' | t }}</p>
              </div>
            }
            @if (sections().length > 0) {
              <div
                class="guidance"
                data-testid="prompt-guidance"
                [attr.aria-label]="'rubricAuthoring.gradingPlan.prompt.guidanceTitle' | t"
              >
                <div class="text" [textContent]="guidanceView()"></div>
              </div>
            }
          }
        </div>

        <footer class="foot">
          <span class="meta">
            {{
              'rubricAuthoring.gradingPlan.prompt.template'
                | t: { version: current.prompt.promptTemplateVersion }
            }}
            @if (approved() && current.prompt.approvedBy) {
              ·
              {{
                'rubricAuthoring.gradingPlan.prompt.approvedBy'
                  | t: { by: current.prompt.approvedBy }
              }}
            }
          </span>
          <span class="actions">
            <generic-button
              type="button"
              variant="secondary"
              size="sm"
              data-testid="prompt-edit"
              [disabled]="approving()"
              (click)="toggleEditing()"
            >
              {{
                (editing()
                  ? 'rubricAuthoring.gradingPlan.prompt.doneEditing'
                  : 'rubricAuthoring.gradingPlan.prompt.edit'
                ) | t
              }}
            </generic-button>
            @if (!approved()) {
              <generic-button
                type="button"
                variant="primary"
                size="sm"
                data-testid="prompt-approve"
                [disabled]="!canApprove() || approving() || confirmOpen()"
                (click)="askApprove()"
              >
                {{
                  (approving()
                    ? 'rubricAuthoring.gradingPlan.prompt.approving'
                    : 'rubricAuthoring.gradingPlan.prompt.approve'
                  ) | t
                }}
              </generic-button>
            }
          </span>
        </footer>
        @if (!approved() && !canApprove()) {
          <p class="note" data-testid="prompt-approve-hint">
            {{ 'rubricAuthoring.gradingPlan.prompt.approveAfterSave' | t }}
          </p>
        }
      }

      @if (confirmOpen()) {
        <!-- Inline: the prompt already lives in a drawer, and overlays are never stacked. -->
        <generic-callout
          tone="warning"
          density="compact"
          data-testid="prompt-approve-confirm"
          [title]="'rubricAuthoring.gradingPlan.prompt.confirmTitle' | t"
        >
          <p>{{ 'rubricAuthoring.gradingPlan.prompt.confirmBody' | t }}</p>
          <div action class="confirm-actions">
            <generic-button
              type="button"
              variant="ghost"
              size="sm"
              data-testid="prompt-approve-cancel"
              (click)="cancelApprove()"
            >
              {{ 'rubricAuthoring.gradingPlan.prompt.confirmNo' | t }}
            </generic-button>
            <generic-button
              type="button"
              variant="primary"
              size="sm"
              data-testid="prompt-approve-yes"
              (click)="approveNow()"
            >
              {{ 'rubricAuthoring.gradingPlan.prompt.confirmYes' | t }}
            </generic-button>
          </div>
        </generic-callout>
      }
    </section>
  `,
  host: {
    '[class.revealing]': 'revealing()',
    tabindex: '-1',
  },
  styleUrl: './grading-plan-prompt.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class GradingPlanPromptComponent {
  /** The prompts of every AI item of the plan, in the order of the plan; empty while not loaded. */
  readonly entries = input<readonly PlanPromptEntry[]>([]);
  /** The weight each AI item has in the plan, by item id. */
  readonly weights = input<ReadonlyMap<string, number>>(new Map());
  readonly loading = input(false);
  readonly failed = input(false);
  /** The approval of the pending prompts is in flight. */
  readonly approving = input(false);
  /** The prompt is a live preview of the unsaved plan: approving it saves the plan and approves in one step. */
  readonly draft = input(false);
  /**
   * Own base rules a stored plan already carries; null keeps the platform's. They are shown read-only:
   * the platform rules cannot be edited here.
   */
  readonly instructions = input<string | null>(null);
  /** The private guidance of the rubric, as the draft holds it; Edit changes it. */
  readonly sections = input<readonly LlmGradingInstructionSection[]>([]);
  /** The issues of the guidance and of the AI criteria, from the checks of the plan or the backend. */
  readonly issues = input<readonly PlanIssue[]>([]);
  /** The AI criteria of the plan, to show them while the prompt is still a draft preview. */
  readonly criteria = input<readonly PlanPromptCriterion[]>([]);
  /** Shows the title; off when a drawer already titles the prompt. */
  readonly showTitle = input(true);

  /** The prompts that still wait for approval, which the button approves together. */
  readonly approve = output<readonly PlanPromptEntry[]>();
  /** The whole guidance after an edit of any of its existing sections. */
  readonly sectionsChange = output<readonly LlmGradingInstructionSection[]>();
  /** The teacher's text of an AI criterion after an edit. */
  readonly criterionChange = output<PlanPromptCriterionChange>();
  readonly retry = output<void>();

  private readonly i18n = inject(I18nPort);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly injector = inject(Injector);
  private readonly destroyRef = inject(DestroyRef);

  /** Longest description of a criterion the backend accepts. */
  protected readonly maxDescriptionLength = CRITERION_DESCRIPTION_MAX_LENGTH;
  readonly editing = signal(false);
  readonly confirmOpen = signal(false);
  /** The panel is being revealed after the teacher followed the prompt action: it flashes once. */
  readonly revealing = signal(false);
  private revealTimer: ReturnType<typeof setTimeout> | null = null;

  constructor() {
    this.destroyRef.onDestroy(() => {
      if (this.revealTimer) clearTimeout(this.revealTimer);
    });
    effect(() => {
      const current = this.entries();
      if (current.length > 0) this.lastEntries.set(current);
    });
  }

  /**
   * Brings this panel into view and moves the focus to it, with a short highlight. Used when the
   * teacher follows the prompt action from the blocked exit: the destination is obvious.
   */
  revealNow(): void {
    const element = this.host.nativeElement;
    const reduceMotion =
      typeof window !== 'undefined' &&
      window.matchMedia?.('(prefers-reduced-motion: reduce)').matches === true;
    element.scrollIntoView({ behavior: reduceMotion ? 'auto' : 'smooth', block: 'center' });
    element.focus({ preventScroll: true });
    this.revealing.set(true);
    if (this.revealTimer) clearTimeout(this.revealTimer);
    this.revealTimer = setTimeout(() => this.revealing.set(false), 1600);
  }

  /** The last prompts that could be read, kept while a refresh is on its way or fails. */
  private readonly lastEntries = signal<readonly PlanPromptEntry[]>([]);
  /** What the document shows: the current prompts, or the last ones while there are none. */
  readonly shown = computed(() =>
    this.entries().length > 0 ? this.entries() : this.lastEntries(),
  );

  readonly first = computed(() => this.shown()[0] ?? null);
  readonly pending = computed(() =>
    this.entries().filter(entry => entry.prompt.approvalStatus !== 'APPROVED'),
  );
  readonly approved = computed(() => this.entries().length > 0 && this.pending().length === 0);
  /** Approving is open for any prompt still pending; on a draft it saves the plan first, in the same request. */
  readonly canApprove = computed(() => this.pending().length > 0);
  /** The teacher rewrote the rules, whether the draft carries them or they come from the saved plan. */
  readonly custom = computed(() => {
    if (this.instructions() !== null) return true;
    if (this.draft()) return false;
    const current = this.first();
    const saved = current?.editableInstructions ?? current?.prompt.editableInstructions;
    // `knownDefault` says the platform default is the one this screen knows; it does not say the
    // saved text is that default. Compare the text in force with the default itself.
    return !!saved && collapse(saved) !== collapse(this.originalDefault());
  });

  /**
   * The rules the backend ships, in the language the model receives them in. It never falls back to
   * `systemInstructions`: that text also carries the fixed contract, which is not the teacher's to
   * edit or approve as their own rules.
   */
  private readonly originalDefault = computed(
    () =>
      this.first()?.defaultInstructions ??
      this.first()?.prompt.defaultInstructions ??
      (this.knownDefault() ? POLICY_ORIGINAL.editable : ''),
  );
  /**
   * Whether the platform rules are the ones this screen has a translation of. The saved prompt of a
   * plan carries the whole text, so it is known by the platform text it matches.
   */
  private readonly knownDefault = computed(() => {
    const current = this.first();
    if (!current) return false;
    const defaults = current.defaultInstructions ?? current.prompt.defaultInstructions;
    if (defaults !== undefined) {
      return collapse(defaults) === collapse(POLICY_ORIGINAL.editable);
    }
    return collapse(current.prompt.systemInstructions) === collapse(POLICY_ORIGINAL.base);
  });
  /** The platform rules as the teacher reads them: in the language of the screen when it is translated. */
  private readonly defaultText = computed(() => {
    this.i18n.lang();
    return this.knownDefault()
      ? this.i18n.t('llmPromptApproval.policy.editable').trim()
      : this.originalDefault().trim();
  });
  /**
   * The rules in force: the plan's own text, the exact rules the backend saved, or the platform's. A
   * saved plan answers its editable rules separately, so they are never reconstructed from the full
   * prompt.
   */
  readonly editableText = computed(() => {
    const own = this.instructions();
    if (own !== null) return own;
    const current = this.first();
    const saved = current?.editableInstructions ?? current?.prompt.editableInstructions;
    // Saved rules that are still the platform's own read in the language of the screen, as the draft
    // does; the teacher's own text is shown exactly as saved.
    if (!this.draft() && saved && this.custom()) return saved;
    return this.defaultText();
  });

  /**
   * The prompt as text, in the language of the screen: the criteria the AI reads, without the fixed
   * contract or the private guidance. What the teacher approves is the rules plus those criteria.
   */
  readonly parts = computed(() => {
    this.i18n.lang();
    const entries = this.shown();
    return promptsMarkdownParts(
      entries.map(entry => entry.prompt),
      (key, params) => this.i18n.t(key, params),
      index => this.weights().get(entries[index].itemId) ?? null,
      { hideContract: true, hideGuidance: true },
    );
  });

  /** The criteria of the draft, in the same order and shape the saved prompt document uses. */
  readonly draftCriteriaView = computed(() => {
    this.i18n.lang();
    const criteria = this.criteria();
    return (
      '# ' +
      this.i18n.t('llmPromptApproval.document.criteria') +
      '\n\n' +
      criteria
        .map(
          (criterion, index) =>
            `${index + 1}. **${criterion.label}** (${this.i18n.t(
              'llmPromptApproval.criteria.weight',
              {
                weight: criterion.weight,
              },
            )}): ${criterion.description}`,
        )
        .join('\n')
    );
  });

  /** The rules as one read-only block of the document. */
  readonly rulesView = computed(() => {
    this.i18n.lang();
    return '# ' + this.i18n.t('llmPromptApproval.document.rules') + '\n\n' + this.editableText();
  });

  /** The rules on screen are a translation: the model receives the original in English unless they are the teacher's. */
  readonly translated = computed(() => this.knownDefault());

  /** The private guidance as one read-only block of the document, in the shape the prompt uses. */
  readonly guidanceView = computed(() => {
    this.i18n.lang();
    const heading = '# ' + this.i18n.t('rubricAuthoring.gradingPlan.prompt.guidanceTitle');
    return [
      heading,
      ...this.sections().map(section => `## ${section.title}\n\n${section.content.trim()}`),
    ].join('\n\n');
  });

  /** The text of the first issue of a field of a section; an issue without a field shows on its title. */
  sectionError(index: number, field: 'title' | 'content'): string {
    return this.issueText('section', index, field, 'title');
  }

  /** The text of the first issue of a field of a criterion; an issue without a field shows on its name. */
  criterionError(index: number, field: 'label' | 'description'): string {
    return this.issueText('item', index, field, 'label');
  }

  private issueText(
    target: 'item' | 'section',
    index: number,
    field: string,
    fallbackField: string,
  ): string {
    const issue = this.issues().find(
      candidate =>
        candidate.target === target &&
        candidate.index === index &&
        (candidate.field === field || (field === fallbackField && candidate.field === null)),
    );
    return issue ? planIssueText(this.i18n, issue) : '';
  }

  toggleEditing(): void {
    this.editing.update(open => !open);
  }

  /** An edit of the name or the description of an AI criterion, in place. */
  changeCriterion(itemId: string, change: Omit<PlanPromptCriterionChange, 'itemId'>): void {
    this.criterionChange.emit({ itemId, ...change });
  }

  changeTitle(index: number, title: string): void {
    this.replaceSection(index, { title });
  }

  changeContent(index: number, content: string): void {
    this.replaceSection(index, { content });
  }

  private replaceSection(
    index: number,
    change: Partial<Pick<LlmGradingInstructionSection, 'title' | 'content'>>,
  ): void {
    this.sectionsChange.emit(
      this.sections().map((section, position) =>
        position === index ? { ...section, ...change } : section,
      ),
    );
  }

  /** Shows the inline confirmation and moves the focus to its safe answer. */
  askApprove(): void {
    this.confirmOpen.set(true);
    afterNextRender(
      () =>
        this.host.nativeElement
          .querySelector<HTMLButtonElement>('[data-testid="prompt-approve-cancel"] button')
          ?.focus(),
      { injector: this.injector },
    );
  }

  /** Drops the confirmation without approving anything. */
  cancelApprove(): void {
    this.confirmOpen.set(false);
  }

  approveNow(): void {
    this.confirmOpen.set(false);
    if (this.canApprove()) this.approve.emit(this.pending());
  }
}
