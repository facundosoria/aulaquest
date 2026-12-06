import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  Injector,
  afterNextRender,
  computed,
  inject,
  input,
  linkedSignal,
  output,
  signal,
  viewChild,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';

import {
  GenericBadge,
  GenericButton,
  GenericCallout,
  GenericConfirmModal,
  GenericInput,
  GenericSkeleton,
  GenericTextarea,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../../core/i18n';
import { ToastService } from '../../../../../core/services/toast.service';
import { HelpHintComponent } from '../../../../../core/ui/help-hint/help-hint.component';

import {
  LlmGradingRubric,
  LlmGradingRubricRequest,
  LlmRubricDraft,
  LlmRubricIssue,
  criterionIdFrom,
  draftOf,
  requestOf,
  uniqueIdentifier,
  validateLlmRubric,
  weightValue,
  weightsTotal,
  withDerivedIdentifiers,
} from '../../data-access/llm-grading-rubric.models';
import {
  LlmGradingRubricService,
  LlmRubricWriteError,
} from '../../data-access/llm-grading-rubric.service';
import { adjustLlmWeights, aiPlanItems } from '../../data-access/plan-items';
import { RubricSaveOptions } from '../../data-access/rubric-save-options';
import { WriteHttpError } from '../../data-access/write-http-error';
import { PlanNavComponent } from '../../ui/plan-nav/plan-nav.component';
import { PlanTotalComponent } from '../../ui/plan-total/plan-total.component';

/**
 * Editor of the challenge-owned LLM grading rubric: public criteria with weights and private
 * instruction sections. It mounts when the course has AI enabled and the challenge evaluator is
 * `LLM`, or while the teacher prepares the rubric of an activation, so the internal rubric editor
 * keeps its own flow untouched.
 *
 * A `204` from the backend means "no rubric selected yet": the tab starts from the editable
 * template instead of reporting an error. Weights must add up to exactly 100 before the save is
 * enabled, and the private sections never leave the teacher's read. Saving never selects the
 * evaluator: the tab only tells its container through `saved`.
 */
@Component({
  selector: 'app-llm-grading-rubric-tab',
  imports: [
    GenericBadge,
    GenericButton,
    GenericCallout,
    GenericConfirmModal,
    GenericInput,
    GenericSkeleton,
    GenericTextarea,
    HelpHintComponent,
    PlanNavComponent,
    PlanTotalComponent,
    TPipe,
  ],
  template: `
    <section class="llm-rubric" [attr.aria-busy]="loading()">
      <div
        class="plan-layout"
        [class.plan-layout-solo]="!draft()"
        [class.plan-layout-rail]="navCollapsed()"
      >
        @if (draft(); as form) {
          <app-plan-nav
            [items]="planItems()"
            [selected]="activeKey()"
            [groupLabel]="'rubricAuthoring.plan.groupAi' | t"
            (selectItem)="selectedKey.set($event)"
          >
            <app-plan-total
              planNavTop
              [total]="total()"
              [adjustable]="!saving() && form.criteria.length > 0"
              (adjust)="adjustWeights()"
            />
            <div planNavBottom class="side-bottom">
              <generic-button
                variant="secondary"
                size="sm"
                [disabled]="saving()"
                (click)="addCriterion()"
              >
                {{ 'llmGradingRubric.criteria.add' | t }}
              </generic-button>
            </div>
          </app-plan-nav>
        }

        <div class="plan-main">
          <header class="llm-heading">
            <h2>{{ 'llmGradingRubric.title' | t }}</h2>
            <app-help-hint
              [title]="'llmGradingRubric.title' | t"
              [steps]="['llmGradingRubric.intro' | t]"
            />
            @if (savedRubric(); as saved) {
              <p class="version">
                <generic-badge tone="success" size="sm">
                  {{ 'llmGradingRubric.version' | t: { version: saved.rubricVersion } }}
                </generic-badge>
                <span class="muted">
                  {{
                    'llmGradingRubric.templateVersion' | t: { version: saved.promptTemplateVersion }
                  }}
                </span>
              </p>
            }
          </header>

          @if (loading()) {
            <generic-skeleton variant="card" [lines]="6" />
          } @else if (loadFailed()) {
            <generic-callout tone="danger" [title]="'llmGradingRubric.errors.load' | t">
              <p>{{ 'llmGradingRubric.errors.loadBody' | t }}</p>
              <generic-button action variant="secondary" size="sm" (click)="reload()">
                {{ 'llmGradingRubric.errors.retry' | t }}
              </generic-button>
            </generic-callout>
          } @else if (draft(); as form) {
            @if (!configured()) {
              <generic-callout tone="info" [title]="'llmGradingRubric.notConfiguredTitle' | t">
                {{ 'llmGradingRubric.notConfiguredBody' | t }}
              </generic-callout>
            }

            <!-- Outside the fieldsets: these reasons must stay visible whichever row is open. -->
            @for (issue of blockingIssues(); track issue.key) {
              <generic-callout
                class="blocking"
                tone="warning"
                density="compact"
                [title]="messageOf(issue)"
              />
            }

            <form class="llm-form" novalidate (submit)="save($event)">
              <!-- Every row stays mounted and the unselected ones are hidden: switching loses nothing. -->
              <fieldset class="criteria" [hidden]="!criteriaVisible()" [disabled]="saving()">
                <legend>{{ 'llmGradingRubric.criteria.title' | t }}</legend>
                <generic-badge class="criteria-engine-badge" size="sm" tone="primary">
                  {{ 'rubricAuthoring.plan.groupAi' | t }}
                </generic-badge>
                <p class="hint">{{ 'llmGradingRubric.criteria.hint' | t }}</p>

                @if (form.criteria.length === 0) {
                  <p class="muted">{{ 'llmGradingRubric.criteria.empty' | t }}</p>
                }

                @for (criterion of form.criteria; track criterion.criterionId; let index = $index) {
                  <article
                    class="criterion"
                    [attr.data-criterion]="criterion.criterionId"
                    [hidden]="activeKey() !== 'llm:' + criterion.criterionId"
                  >
                    <header class="criterion-head">
                      <div class="criterion-title">
                        <h2 class="criterion-name">
                          {{ criterion.label || ('rubricAuthoring.plan.untitled' | t) }}
                        </h2>
                      </div>
                      <generic-button
                        class="remove-criterion"
                        variant="quiet"
                        size="sm"
                        [disabled]="saving()"
                        (click)="askRemoveCriterion(index)"
                      >
                        {{ 'llmGradingRubric.criteria.remove' | t }}
                      </generic-button>
                    </header>
                    <div class="criterion-grid">
                      <generic-input
                        [label]="'llmGradingRubric.criteria.label' | t"
                        [placeholder]="'llmGradingRubric.criteria.labelPlaceholder' | t"
                        [value]="criterion.label"
                        [disabled]="saving()"
                        [required]="true"
                        [error]="messageFor('criteria', index)"
                        (valueChange)="changeLabel(index, $event)"
                      />
                      <generic-input
                        type="number"
                        [stepper]="false"
                        inputmode="decimal"
                        [label]="'llmGradingRubric.criteria.weight' | t"
                        [hint]="'llmGradingRubric.criteria.weightHint' | t"
                        [value]="criterion.weight"
                        [step]="0.01"
                        [min]="0.01"
                        [max]="100"
                        [disabled]="saving()"
                        [required]="true"
                        [error]="messageFor('weights', index)"
                        (valueChange)="changeWeight(index, $event)"
                      />
                    </div>
                    <generic-textarea
                      [label]="'llmGradingRubric.criteria.description' | t"
                      [placeholder]="'llmGradingRubric.criteria.descriptionPlaceholder' | t"
                      [hint]="'llmGradingRubric.criteria.descriptionHint' | t"
                      [value]="criterion.description"
                      [rows]="2"
                      [disabled]="saving()"
                      [required]="true"
                      (valueChange)="changeDescription(index, $event)"
                    />
                  </article>
                }
              </fieldset>

              <fieldset class="sections" [hidden]="!sectionsVisible()" [disabled]="saving()">
                <legend>{{ 'llmGradingRubric.sections.title' | t }}</legend>
                <app-help-hint
                  [title]="'llmGradingRubric.sections.title' | t"
                  [steps]="['llmGradingRubric.sections.hint' | t]"
                />
                <generic-badge tone="gold" size="sm" appearance="outline">
                  {{ 'llmGradingRubric.sections.private' | t }}
                </generic-badge>

                @if (form.sections.length === 0) {
                  <p class="muted">{{ 'llmGradingRubric.sections.empty' | t }}</p>
                }

                @for (section of form.sections; track section.sectionId; let index = $index) {
                  <article class="section" [attr.data-section]="section.sectionId">
                    <generic-input
                      [label]="'llmGradingRubric.sections.titleLabel' | t"
                      [placeholder]="'llmGradingRubric.sections.titlePlaceholder' | t"
                      [value]="section.title"
                      [disabled]="saving()"
                      [required]="true"
                      [error]="messageFor('sections', index)"
                      (valueChange)="changeSectionTitle(index, $event)"
                    />
                    <generic-textarea
                      [label]="'llmGradingRubric.sections.content' | t"
                      [placeholder]="'llmGradingRubric.sections.contentPlaceholder' | t"
                      [value]="section.content"
                      [rows]="4"
                      [disabled]="saving()"
                      [required]="true"
                      (valueChange)="changeSectionContent(index, $event)"
                    />
                    <div class="section-footer">
                      <generic-button
                        variant="quiet"
                        size="sm"
                        [disabled]="saving()"
                        (click)="askRemoveSection(index)"
                      >
                        {{ 'llmGradingRubric.sections.remove' | t }}
                      </generic-button>
                    </div>
                  </article>
                }

                <generic-button
                  variant="secondary"
                  size="sm"
                  [disabled]="saving()"
                  (click)="addSection()"
                >
                  {{ 'llmGradingRubric.sections.add' | t }}
                </generic-button>
              </fieldset>

              <footer class="llm-actions">
                <p class="pending">
                  @if (pendingChanges() > 0) {
                    {{ 'llmGradingRubric.pendingChanges' | t: { count: pendingChanges() } }}
                  } @else {
                    {{ 'llmGradingRubric.noChanges' | t }}
                  }
                </p>
                <div class="buttons">
                  <generic-button
                    variant="ghost"
                    [disabled]="saving() || pendingChanges() === 0"
                    (click)="askDiscard()"
                  >
                    {{ 'llmGradingRubric.discard' | t }}
                  </generic-button>
                  <generic-button type="submit" variant="primary" [disabled]="!canSave()">
                    {{ (saving() ? 'llmGradingRubric.saving' : 'llmGradingRubric.save') | t }}
                  </generic-button>
                </div>
              </footer>
            </form>
          }
        </div>
      </div>
      <generic-confirm-modal
        destructive
        [open]="pending() !== null"
        [title]="'llmGradingRubric.confirm.' + pendingKind() + '.title' | t"
        [message]="'llmGradingRubric.confirm.' + pendingKind() + '.message' | t"
        [confirmLabel]="'llmGradingRubric.confirm.' + pendingKind() + '.confirm' | t"
        [cancelLabel]="'common.actions.cancel' | t"
        (confirmed)="confirmPending()"
        (cancelled)="cancelPending()"
      />
    </section>
  `,
  styleUrl: './llm-grading-rubric-tab.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class LlmGradingRubricTabComponent {
  readonly challengeId = input.required<string>();
  /** The backend stored a version; the container may go on with a pending activation. */
  readonly saved = output<LlmGradingRubric>();

  private readonly service = inject(LlmGradingRubricService);
  private readonly toast = inject(ToastService);
  private readonly i18n = inject(I18nPort);
  private readonly destroyRef = inject(DestroyRef);
  private readonly injector = inject(Injector);
  private readonly nav = viewChild(PlanNavComponent);

  readonly rubric = this.service.rubric(() => this.challengeId());
  /** Only a challenge without a stored rubric (a 204) needs the template to start from. */
  readonly template = this.service.templateResource(
    () => this.rubric.hasValue() && this.rubric.value() === null,
  );

  readonly loading = computed(() => {
    if (this.rubric.error() || this.template.error()) return false;
    if (!this.rubric.hasValue()) return true;
    // A 204 starts from the template, so the screen waits for it before showing the form.
    return this.rubric.value() === null && !this.template.hasValue();
  });
  readonly loadFailed = computed(() => !!this.rubric.error() || !!this.template.error());
  /** A 204 means "not configured": it is a valid state, not a failure. */
  readonly configured = computed(() => this.rubric.hasValue() && this.rubric.value() !== null);
  readonly savedRubric = computed(() => (this.rubric.hasValue() ? this.rubric.value() : null));

  /** Stored content, or the editable default when the challenge has none yet. */
  private readonly base = computed(() => {
    if (!this.rubric.hasValue()) return null;
    const stored = this.rubric.value();
    if (stored) return stored;
    return this.template.hasValue() ? this.template.value() : null;
  });

  readonly draft = linkedSignal<
    LlmGradingRubric | LlmGradingRubricRequest | null,
    LlmRubricDraft | null
  >({
    source: () => this.base(),
    computation: (base, previous) => (base ? draftOf(base) : (previous?.value ?? null)),
  });

  readonly saving = signal(false);
  /** The plan is folded into its rail: the main panel gets the width back. */
  readonly navCollapsed = signal(false);

  readonly total = computed(() => weightsTotal(this.draft()?.criteria ?? []));

  /**
   * The draft with the identifiers the backend will store: an added row takes its name from its
   * label or title, while the rows of the stored rubric (or the template) keep theirs. The form
   * keeps tracking rows by their placeholder, so typing a label never re-creates its fields.
   */
  private readonly resolved = computed<LlmRubricDraft | null>(() => {
    const draft = this.draft();
    const base = this.base();
    return draft ? withDerivedIdentifiers(draft, base ? draftOf(base) : null) : null;
  });

  private readonly issues = computed<readonly LlmRubricIssue[]>(() => {
    const resolved = this.resolved();
    return resolved ? validateLlmRubric(resolved) : [];
  });

  /** Key of the plan item the teacher picked; a stale one falls back to the first row. */
  readonly selectedKey = signal<string | null>(null);

  /** Rows of the sidebar: one per criterion plus the fixed instructions row. */
  readonly planItems = computed(() => {
    const draft = this.draft();
    return draft ? aiPlanItems(draft, this.issues()) : [];
  });

  readonly activeKey = computed(() => {
    const keys = this.planItems().map(item => item.key);
    const picked = this.selectedKey();
    return picked && keys.includes(picked) ? picked : (keys[0] ?? '');
  });

  /** Criteria are listed unless the instructions are open; an empty list always shows its hint. */
  readonly criteriaVisible = computed(
    () => this.activeKey() !== 'instructions' || (this.draft()?.criteria.length ?? 0) === 0,
  );
  readonly sectionsVisible = computed(() => this.activeKey() === 'instructions');

  /** Issues that belong to no row (no criteria, weights that do not add up): they block the save. */
  readonly blockingIssues = computed(() => this.issues().filter(issue => issue.index === null));

  /** How many fields differ from the stored (or template) rubric. */
  readonly pendingChanges = computed(() => {
    const base = this.base();
    const draft = this.draft();
    if (!base || !draft) return 0;
    const stored = draftOf(base);
    let changed = 0;

    const byId = new Map(stored.criteria.map(criterion => [criterion.criterionId, criterion]));
    for (const criterion of draft.criteria) {
      const original = byId.get(criterion.criterionId);
      if (!original) {
        changed++;
        continue;
      }
      byId.delete(criterion.criterionId);
      if (original.label !== criterion.label) changed++;
      if (original.description !== criterion.description) changed++;
      // Compared as numbers: `50` and `50.0` are the same weight and store the same version.
      if (weightValue(original.weight) !== weightValue(criterion.weight)) changed++;
    }
    changed += byId.size;

    const sectionsById = new Map(stored.sections.map(section => [section.sectionId, section]));
    for (const section of draft.sections) {
      const original = sectionsById.get(section.sectionId);
      if (!original) {
        changed++;
        continue;
      }
      sectionsById.delete(section.sectionId);
      if (original.title !== section.title) changed++;
      if (original.content !== section.content) changed++;
    }
    changed += sectionsById.size;

    return changed;
  });

  /** An unconfigured challenge may store the template exactly as it comes. */
  readonly canSave = computed(
    () =>
      !this.saving() &&
      (this.pendingChanges() > 0 || !this.configured()) &&
      this.issues().length === 0,
  );

  /** Message of the first issue of a row, shown as the field error. */
  messageFor(field: LlmRubricIssue['field'], index: number): string {
    const issue = this.issues().find(item => item.field === field && item.index === index);
    return issue ? this.messageOf(issue) : '';
  }

  messageOf(issue: LlmRubricIssue): string {
    return this.i18n.t(`llmGradingRubric.validation.${issue.key}`, issue.params);
  }

  /** @returns the identifier the criterion at `index` will be stored with */
  criterionIdAt(index: number): string {
    return this.resolved()?.criteria[index]?.criterionId ?? '';
  }

  /** @returns the identifier the section at `index` will be stored with */
  sectionIdAt(index: number): string {
    return this.resolved()?.sections[index]?.sectionId ?? '';
  }

  addCriterion(): void {
    const draft = this.draft();
    if (!draft || this.saving()) return;
    const used = draft.criteria.map(criterion => criterion.criterionId);
    const placeholder = uniqueIdentifier(criterionIdFrom(''), used);
    this.selectedKey.set(`llm:${placeholder}`);
    this.patch({
      criteria: [
        ...draft.criteria,
        {
          // A placeholder that tracks the row; the stored id comes from its label (`resolved`).
          criterionId: placeholder,
          label: '',
          description: '',
          weight: '0',
        },
      ],
    });
  }

  /** Scales the weights proportionally so they add up to exactly 100. */
  adjustWeights(): void {
    const draft = this.draft();
    if (!draft || this.saving()) return;
    this.patch({ criteria: adjustLlmWeights(draft.criteria) });
  }

  /** What waits for the teacher's yes: dropping the changes, a criterion or a section. */
  readonly pending = signal<
    | { kind: 'discard' }
    | { kind: 'criterion'; index: number }
    | { kind: 'section'; index: number }
    | null
  >(null);
  protected readonly pendingKind = computed(() => this.pending()?.kind ?? 'discard');

  askDiscard(): void {
    if (this.saving() || this.pendingChanges() === 0) return;
    this.pending.set({ kind: 'discard' });
  }

  askRemoveCriterion(index: number): void {
    if (this.saving() || !this.draft()) return;
    this.pending.set({ kind: 'criterion', index });
  }

  askRemoveSection(index: number): void {
    if (this.saving() || !this.draft()) return;
    this.pending.set({ kind: 'section', index });
  }

  cancelPending(): void {
    this.pending.set(null);
  }

  confirmPending(): void {
    const action = this.pending();
    this.pending.set(null);
    if (!action) return;
    if (action.kind === 'discard') this.reset();
    else if (action.kind === 'criterion') this.removeCriterion(action.index);
    else this.removeSection(action.index);
  }

  /** Removes a criterion; if it was the open one, its nearest neighbour opens and takes the focus. */
  removeCriterion(index: number): void {
    const draft = this.draft();
    if (!draft || this.saving()) return;
    const wasOpen = this.activeKey() === `llm:${draft.criteria[index]?.criterionId}`;
    const remaining = draft.criteria.filter((_, position) => position !== index);
    this.patch({ criteria: remaining });
    if (!wasOpen) return;
    const neighbour = remaining[index] ?? remaining[index - 1];
    const key = neighbour ? `llm:${neighbour.criterionId}` : 'instructions';
    this.selectedKey.set(key);
    // The button that had the focus is gone with its row: hand the focus to the new open row.
    afterNextRender(() => this.nav()?.focusItem(key), { injector: this.injector });
  }

  changeLabel(index: number, label: string): void {
    const draft = this.draft();
    if (!draft) return;
    // A stored criterion keeps its identifier when it is renamed, so the feedback already published
    // for it never breaks; only an added one is named after its label (`resolved`).
    this.replaceCriterion(index, { ...draft.criteria[index], label });
  }

  changeDescription(index: number, description: string): void {
    const draft = this.draft();
    if (!draft) return;
    this.replaceCriterion(index, { ...draft.criteria[index], description });
  }

  changeWeight(index: number, weight: string): void {
    const draft = this.draft();
    if (!draft) return;
    this.replaceCriterion(index, { ...draft.criteria[index], weight });
  }

  addSection(): void {
    const draft = this.draft();
    if (!draft || this.saving()) return;
    const used = draft.sections.map(section => section.sectionId);
    this.patch({
      sections: [
        ...draft.sections,
        {
          sectionId: uniqueIdentifier('section_new', used),
          title: '',
          content: '',
        },
      ],
    });
  }

  removeSection(index: number): void {
    const draft = this.draft();
    if (!draft || this.saving()) return;
    this.patch({ sections: draft.sections.filter((_, position) => position !== index) });
  }

  changeSectionTitle(index: number, title: string): void {
    const draft = this.draft();
    if (!draft) return;
    this.replaceSection(index, { ...draft.sections[index], title });
  }

  changeSectionContent(index: number, content: string): void {
    const draft = this.draft();
    if (!draft) return;
    this.replaceSection(index, { ...draft.sections[index], content });
  }

  reload(): void {
    this.rubric.reload();
    this.template.reload();
  }

  /** Goes back to the stored rubric, or to the template when there is none. */
  reset(): void {
    if (this.saving()) return;
    const base = this.base();
    this.draft.set(base ? draftOf(base) : null);
  }

  save(event?: Event, options?: RubricSaveOptions): void {
    event?.preventDefault();
    const resolved = this.resolved();
    if (!resolved || !this.canSave()) return;

    this.saving.set(true);
    this.service
      .save(this.challengeId(), requestOf(resolved))
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: saved => {
          this.saving.set(false);
          this.rubric.set(saved);
          if (!options?.quietSuccess) this.toast.success(this.i18n.t('llmGradingRubric.saved'));
          this.saved.emit(saved);
          options?.onSettled?.(true);
        },
        error: (failure: unknown) => {
          this.saving.set(false);
          this.toast.error(
            this.i18n.t(
              failure instanceof LlmRubricWriteError && failure.status === 403
                ? 'llmGradingRubric.errors.forbidden'
                : 'llmGradingRubric.errors.save',
            ),
            failure instanceof WriteHttpError && failure.status === 400
              ? failure.detail
              : undefined,
          );
          options?.onSettled?.(false);
        },
      });
  }

  private replaceCriterion(index: number, criterion: LlmRubricDraft['criteria'][number]): void {
    const draft = this.draft();
    if (!draft) return;
    this.patch({
      criteria: draft.criteria.map((item, position) => (position === index ? criterion : item)),
    });
  }

  private replaceSection(index: number, section: LlmRubricDraft['sections'][number]): void {
    const draft = this.draft();
    if (!draft) return;
    this.patch({
      sections: draft.sections.map((item, position) => (position === index ? section : item)),
    });
  }

  private patch(change: Partial<LlmRubricDraft>): void {
    const draft = this.draft();
    if (draft) this.draft.set({ ...draft, ...change });
  }
}
