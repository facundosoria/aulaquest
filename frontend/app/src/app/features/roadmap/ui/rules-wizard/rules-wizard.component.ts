import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  Injector,
  afterNextRender,
  computed,
  inject,
  input,
  output,
  signal,
  viewChildren,
} from '@angular/core';

import {
  GenericButton,
  GenericCallout,
  GenericCheckbox,
  GenericConfirmModal,
  GenericDrawer,
  GenericInput,
  GenericRadioGroup,
  type GenericStep,
  GenericStepper,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import { OverlayFocusDirective } from '../../../../core/a11y/overlay-focus.directive';
import type { PrerequisiteMode, RuleGroup } from '../../data-access/roadmap/roadmap.models';
import {
  MAX_RULE_DEPTH,
  describeRuleTree,
  hasMinXp,
  isNestedRule,
  isRuleGroup,
  isValidMinXp,
  needsRuleTree,
  parseMinXp,
  ruleDepth,
  ruleGroup,
  ruleLeaf,
  ruleLeaves,
  ruleLeavesTyped,
} from '../../domain/rule-tree';
import type { RuleCandidate } from '../../domain/unlock-rules';

/** What the rule belongs to: a node (requires nodes of its unit) or a unit (requires units). */
export type RulesKind = 'node' | 'unit';

/**
 * The rule as chosen: what has to be completed before, and whether all or any of it. `rule` is
 * only there when it has groups (`A y (B o C)`); then `mode` is its root's and `prerequisiteIds`
 * every node it names. Without groups it is the flat rule, as it always was.
 */
export interface RulesChoice {
  mode: PrerequisiteMode;
  prerequisiteIds: string[];
  rule?: RuleGroup;
}

/** A group being built: its own AND / OR over the nodes ticked in it. */
interface GroupDraft {
  id: number;
  op: PrerequisiteMode;
  ids: string[];
}

export type RulesStepId = 'prerequisites' | 'mode' | 'review';

const STEP_ORDER: RulesStepId[] = ['prerequisites', 'mode', 'review'];

/** «Todos los marcados» / «Cualquiera de los marcados». */
const MODE_OPTIONS: { value: PrerequisiteMode; label: string }[] = [
  { value: 'AND', label: 'rulesWizard.modeAll' },
  { value: 'OR', label: 'rulesWizard.modeAny' },
];

/**
 * Rules editor of a node or a unit, opened from it: what has to be completed before. The caller
 * passes the candidates (for a node, every other mandatory node of the roadmap; for a unit, the
 * units before it — see `nodeRuleCandidates` / `unitRuleCandidates`) and the saved rule. Three steps:
 * prerequisites, «todos / cualquiera» (only with two or more, skipped otherwise) and review.
 * With nothing to require it only says so. A node rule can also hold groups, each with its own
 * «todos / cualquiera» (`A y (B o C)`, one level of nesting): they are added, ticked and removed
 * with plain buttons and checkboxes, and every change is announced.
 */
@Component({
  selector: 'app-rules-wizard',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    OverlayFocusDirective,
    GenericButton,
    GenericCallout,
    GenericCheckbox,
    GenericConfirmModal,
    GenericDrawer,
    GenericInput,
    GenericRadioGroup,
    GenericStepper,
    TPipe,
  ],
  template: `
    <generic-drawer
      [closeLabel]="'common.actions.close' | t"
      [open]="true"
      size="md"
      [title]="key('titleFor') | t: { name: subject() }"
      [subtitle]="key('subtitle') | t"
      [confirmClose]="true"
      (closeRequested)="requestCancel()"
    >
      @if (unsupported()) {
        <!-- A saved rule with more levels than this editor offers: shown, never rewritten. -->
        <div class="pane">
          <generic-callout tone="warning" [title]="unsupportedKey('Title') | t">
            {{ unsupportedKey('Body') | t }}
          </generic-callout>
          <p class="summary">{{ summary() }}</p>
          <div class="actions">
            <span class="spacer"></span>
            <generic-button variant="ghost" (click)="requestCancel()">
              {{ 'rulesWizard.close' | t }}
            </generic-button>
          </div>
        </div>
      } @else if (candidates().length === 0 && kind() === 'node') {
        <!-- Nothing before it: no steps to go through (a unit can still ask for XP). -->
        <div class="pane">
          <generic-callout tone="info" [title]="key('firstTitle') | t">
            {{ key('firstBody') | t }}
          </generic-callout>
          <div class="actions">
            <span class="spacer"></span>
            <generic-button variant="ghost" (click)="requestCancel()">
              {{ 'rulesWizard.close' | t }}
            </generic-button>
          </div>
        </div>
      } @else {
        <generic-stepper
          [steps]="steps()"
          [currentIndex]="activeIndex()"
          (stepClick)="onStepClick($event.index)"
        />

        <!-- Step 1: what has to be completed before, and groups of it -->
        @if (activeStep() === 'prerequisites') {
          <div class="pane">
            @if (candidates().length === 0) {
              <generic-callout tone="info" [title]="key('firstTitle') | t">
                {{ key('firstBody') | t }}
              </generic-callout>
            } @else {
              @if (kind() === 'unit' && previousIds().length > 0) {
                <div class="shortcut">
                  <generic-button variant="secondary" size="sm" (click)="selectAllPrevious()">
                    {{ 'rulesWizard.unit.allPrevious' | t }}
                  </generic-button>
                </div>
              }
              <fieldset class="candidates">
                <legend>{{ key('question') | t }}</legend>
                @for (candidate of candidates(); track candidate.id) {
                  <generic-checkbox
                    [label]="candidate.name"
                    [description]="
                      candidate.misplaced ? (misplacedKey() | t) : (candidate.detail ?? '')
                    "
                    [disabled]="candidate.blocked"
                    [checked]="isSelected(candidate.id)"
                    (checkedChange)="toggle(candidate.id, $event)"
                  />
                }
              </fieldset>
            }

            @if (kind() === 'unit') {
              <generic-input
                class="xp-field"
                type="text"
                inputmode="numeric"
                autocomplete="off"
                [label]="'rulesWizard.unit.xpLabel' | t"
                [hint]="'rulesWizard.unit.xpHint' | t"
                [error]="xpInvalid() ? ('rulesWizard.unit.xpInvalid' | t) : ''"
                [value]="xpText()"
                (valueChange)="setXp($event)"
              />
            }

            @if (canGroup()) {
              @for (group of groupDrafts(); track group.id; let position = $index) {
                <section class="group" [attr.aria-labelledby]="'rule-group-title-' + group.id">
                  <div class="group-head">
                    <h4 #groupTitle tabindex="-1" [id]="'rule-group-title-' + group.id">
                      {{ 'rulesWizard.group.title' | t: { n: position + 1 } }}
                    </h4>
                    <generic-button variant="ghost" size="sm" (click)="removeGroup(group.id)">
                      {{ 'rulesWizard.group.remove' | t: { n: position + 1 } }}
                    </generic-button>
                  </div>
                  <fieldset class="candidates">
                    <legend>{{ 'rulesWizard.group.members' | t: { n: position + 1 } }}</legend>
                    @for (candidate of candidates(); track candidate.id) {
                      <generic-checkbox
                        [label]="candidate.name"
                        [description]="
                          candidate.misplaced
                            ? ('rulesWizard.misplaced' | t)
                            : (candidate.detail ?? '')
                        "
                        [disabled]="candidate.blocked"
                        [checked]="group.ids.includes(candidate.id)"
                        (checkedChange)="toggleInGroup(group.id, candidate.id, $event)"
                      />
                    }
                  </fieldset>
                </section>
              }
              <div class="add-group">
                <generic-button variant="secondary" size="sm" (click)="addGroup()">
                  {{ 'rulesWizard.group.add' | t }}
                </generic-button>
                @if (groupDrafts().length === 0) {
                  <p class="hint">{{ 'rulesWizard.group.hint' | t }}</p>
                }
              </div>
            }

            @if (showIssues() && emptyGroups().length > 0) {
              <generic-callout tone="danger" [title]="'rulesWizard.group.errorsTitle' | t">
                <ul class="issues">
                  @for (number of emptyGroups(); track number) {
                    <li>{{ 'rulesWizard.group.empty' | t: { n: number } }}</li>
                  }
                </ul>
              </generic-callout>
            }
            <p class="summary" aria-live="polite">{{ summary() }}</p>
            <p class="visually-hidden" aria-live="polite">{{ announcement() }}</p>
            <div class="actions">
              <generic-button variant="ghost" (click)="requestCancel()">
                {{ 'rulesWizard.cancel' | t }}
              </generic-button>
              <span class="spacer"></span>
              <generic-button variant="primary" (click)="next()">
                {{ 'rulesWizard.next' | t }}
              </generic-button>
            </div>
          </div>
        }

        <!-- Step 2: all or any, for the rule and for each group that needs it -->
        @if (activeStep() === 'mode') {
          <div class="pane">
            @if (rootModeApplies()) {
              <generic-radio-group
                name="rule-mode"
                [label]="
                  (hasGroups() ? 'rulesWizard.group.rootModeQuestion' : 'rulesWizard.modeQuestion')
                    | t
                "
                [options]="rootModeOptions()"
                [(value)]="modeValue"
              />
            }
            @for (group of groupDrafts(); track group.id; let position = $index) {
              @if (group.ids.length >= 2) {
                <generic-radio-group
                  [name]="'rule-group-mode-' + group.id"
                  [label]="'rulesWizard.group.modeQuestion' | t: { n: position + 1 }"
                  [options]="modeOptions()"
                  [value]="group.op"
                  (valueChange)="setGroupMode(group.id, $event)"
                />
              }
            }
            <p class="summary" aria-live="polite">{{ summary() }}</p>
            <div class="actions">
              <generic-button variant="ghost" (click)="back()">
                {{ 'rulesWizard.back' | t }}
              </generic-button>
              <span class="spacer"></span>
              <generic-button variant="primary" (click)="next()">
                {{ 'rulesWizard.next' | t }}
              </generic-button>
            </div>
          </div>
        }

        <!-- Step 3: review and save -->
        @if (activeStep() === 'review') {
          <div class="pane">
            <h3>{{ 'rulesWizard.reviewTitle' | t }}</h3>
            <dl class="review">
              <div>
                <dt>{{ key('reviewSubject') | t }}</dt>
                <dd>{{ subject() }}</dd>
              </div>
              <div>
                <dt>{{ 'rulesWizard.reviewRule' | t }}</dt>
                <dd>{{ summary() }}</dd>
              </div>
            </dl>
            <div class="actions">
              <generic-button variant="ghost" (click)="back()">
                {{ 'rulesWizard.back' | t }}
              </generic-button>
              <span class="spacer"></span>
              <generic-button variant="success" (click)="save()">
                {{ 'rulesWizard.save' | t }}
              </generic-button>
            </div>
          </div>
        }
      }
    </generic-drawer>

    <generic-confirm-modal
      [destructive]="true"
      [open]="discardConfirmationOpen()"
      [title]="'rulesWizard.discard.title' | t"
      [message]="'rulesWizard.discard.message' | t"
      [confirmLabel]="'rulesWizard.discard.confirm' | t"
      [cancelLabel]="'rulesWizard.discard.cancel' | t"
      (confirmed)="confirmDiscard()"
      (cancelled)="discardConfirmationOpen.set(false)"
    />
  `,
  styleUrl: './rules-wizard.component.css',
})
export class RulesWizardComponent {
  private readonly i18n = inject(I18nPort);
  private readonly injector = inject(Injector);

  /** Whose rule it is: the texts follow it. */
  readonly kind = input<RulesKind>('node');
  /** Name of the node or unit whose rule is edited. */
  readonly subject = input.required<string>();
  /** What the rule can require, in course order. */
  readonly candidates = input.required<readonly RuleCandidate[]>();
  /** Saved prerequisites, the starting point. */
  readonly selected = input<readonly string[]>([]);
  /** Saved mode, the starting point. */
  readonly mode = input<PrerequisiteMode>('AND');
  /**
   * Saved rule when it has groups or a minimum XP; it wins over `selected` / `mode`, which cannot
   * say it.
   */
  readonly rule = input<RuleGroup | undefined>(undefined);

  readonly completed = output<RulesChoice>();
  readonly cancelled = output<void>();

  private readonly groupTitles = viewChildren<ElementRef<HTMLElement>>('groupTitle');
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);

  private readonly picked = signal<string[] | null>(null);
  private readonly pickedMode = signal<PrerequisiteMode | null>(null);
  private readonly pickedGroups = signal<GroupDraft[] | null>(null);
  private readonly pickedXp = signal<string | null>(null);

  /**
   * A saved rule the editor cannot say: more levels of groups than it offers, a unit rule with
   * groups or nodes, or a node rule that asks for XP. It is shown, never rewritten.
   */
  readonly unsupported = computed(() => {
    const saved = this.rule();
    if (!saved) return false;
    if (this.kind() === 'unit')
      return (
        isNestedRule(saved) || ruleLeavesTyped(saved, 'section').some(ref => ref.kind === 'node')
      );
    return ruleDepth(saved) > MAX_RULE_DEPTH || hasMinXp(saved);
  });

  /** Saved rule split in what the editor handles: the nodes of the root and its groups. */
  private readonly initial = computed(() => {
    const saved = this.rule();
    if (!saved || this.unsupported()) {
      return {
        ids: [...this.selected()],
        mode: this.mode(),
        groups: [] as GroupDraft[],
        minXp: undefined,
      };
    }
    const groups: GroupDraft[] = [];
    const ids: string[] = [];
    for (const operand of saved.operands) {
      if (isRuleGroup(operand)) {
        groups.push({ id: groups.length + 1, op: operand.op, ids: ruleLeaves(operand) });
      } else {
        ids.push(operand.elementId);
      }
    }
    return { ids, mode: saved.op, groups, minXp: saved.minXp };
  });

  readonly selectedIds = computed(() => this.picked() ?? this.initial().ids);
  readonly chosenMode = computed(() => this.pickedMode() ?? this.initial().mode);
  /** The groups under the root; only a node rule has them. */
  readonly groupDrafts = computed(() => this.pickedGroups() ?? this.initial().groups);

  /** The minimum XP as typed; a unit rule only. Starts from the saved one. */
  protected readonly xpText = computed(() => this.pickedXp() ?? String(this.initial().minXp ?? ''));
  private readonly typedXp = computed(() => parseMinXp(this.xpText()));
  /** Whether what is typed in the minimum XP field is not a whole number of 0 or more. */
  protected readonly xpInvalid = computed(() => {
    const typed = this.typedXp();
    return this.kind() === 'unit' && typed !== undefined && !isValidMinXp(typed);
  });
  /** The minimum XP of the rule: undefined while empty (no minimum) or invalid. */
  readonly minXp = computed(() => {
    const typed = this.typedXp();
    return this.kind() === 'unit' && typed !== undefined && isValidMinXp(typed) ? typed : undefined;
  });

  /** Something picked or typed differs from the saved rule: closing asks before discarding it. */
  readonly dirty = computed(() => {
    const initial = this.initial();
    const ids = this.selectedIds();
    return (
      ids.length !== initial.ids.length ||
      ids.some(id => !initial.ids.includes(id)) ||
      this.chosenMode() !== initial.mode ||
      JSON.stringify(this.groupDrafts()) !== JSON.stringify(initial.groups) ||
      this.xpText() !== String(initial.minXp ?? '')
    );
  });
  readonly discardConfirmationOpen = signal(false);

  /** «Cancelar», X, Escape and the backdrop: with a change it asks first. */
  requestCancel(): void {
    if (this.dirty()) {
      this.discardConfirmationOpen.set(true);
      return;
    }
    this.cancelled.emit();
  }

  confirmDiscard(): void {
    this.discardConfirmationOpen.set(false);
    this.cancelled.emit();
  }

  /** What «todas las anteriores» picks: the candidates that come before and can be required. */
  protected readonly previousIds = computed(() =>
    this.candidates()
      .filter(candidate => !candidate.blocked && !candidate.misplaced)
      .map(candidate => candidate.id),
  );

  /** Whether groups can be built: node rules only (a unit rule stays flat). */
  readonly canGroup = computed(() => this.kind() === 'node' && this.candidates().length >= 2);
  readonly hasGroups = computed(() => this.groupDrafts().length > 0);

  /** String bridge of the radio group with the mode union. */
  get modeValue(): string {
    return this.chosenMode();
  }
  set modeValue(value: string | undefined) {
    if (value === 'AND' || value === 'OR') this.pickedMode.set(value);
  }

  protected readonly modeOptions = computed(() => {
    this.i18n.lang();
    return MODE_OPTIONS.map(option => ({ ...option, label: this.i18n.t(option.label) }));
  });

  /** «Todos / cualquiera» of the root: with groups it also covers them. */
  protected readonly rootModeOptions = computed(() => {
    this.i18n.lang();
    if (!this.hasGroups()) return this.modeOptions();
    return [
      { value: 'AND', label: this.i18n.t('rulesWizard.group.rootAll') },
      { value: 'OR', label: this.i18n.t('rulesWizard.group.rootAny') },
    ];
  });

  /** Step on screen: prerequisites, then all/any (only with two or more), then review. */
  readonly activeStep = signal<RulesStepId>('prerequisites');
  protected readonly activeIndex = computed(() => STEP_ORDER.indexOf(this.activeStep()));

  /** Whether the root needs «todos / cualquiera»: two or more things to combine. */
  readonly rootModeApplies = computed(
    () => this.selectedIds().length + this.groupDrafts().length >= 2,
  );

  /** Whether «todos / cualquiera» applies anywhere: with fewer than two things it means nothing. */
  readonly modeApplies = computed(
    () => this.rootModeApplies() || this.groupDrafts().some(group => group.ids.length >= 2),
  );

  /** Numbers (1-based) of the groups with nothing ticked, which cannot be saved. */
  protected readonly emptyGroups = computed(() =>
    this.groupDrafts().flatMap((group, index) => (group.ids.length === 0 ? [index + 1] : [])),
  );
  /** Whether to show why the step cannot go on: only after the teacher tried. */
  protected readonly showIssues = signal(false);
  /** Text for screen readers when a group is added or removed. */
  protected readonly announcement = signal('');

  protected readonly steps = computed<GenericStep[]>(() => {
    this.i18n.lang();
    return [
      { id: 'prerequisites', label: this.i18n.t('rulesWizard.step.prerequisites') },
      {
        id: 'mode',
        label: this.i18n.t(
          this.modeApplies() ? 'rulesWizard.step.mode' : 'rulesWizard.step.modeSkipped',
        ),
        locked: !this.modeApplies(),
      },
      { id: 'review', label: this.i18n.t('rulesWizard.step.review') },
    ];
  });

  /**
   * The rule as it stands, in course order: the ticked nodes of the root, then its groups. Groups
   * with nothing ticked are left out (they block saving, see {@link emptyGroups}); with fewer
   * than two things combined the mode is «todos».
   */
  readonly currentRule = computed<RuleGroup>(() => {
    const order = new Map(this.candidates().map((candidate, index) => [candidate.id, index]));
    const inOrder = (ids: readonly string[]): string[] =>
      [...ids].sort(
        (a, b) =>
          (order.get(a) ?? Number.MAX_SAFE_INTEGER) - (order.get(b) ?? Number.MAX_SAFE_INTEGER),
      );
    const groups = this.groupDrafts()
      .filter(group => group.ids.length > 0)
      .map(group =>
        ruleGroup(group.ids.length >= 2 ? group.op : 'AND', inOrder(group.ids).map(ruleLeaf)),
      );
    const operands = [...inOrder(this.selectedIds()).map(ruleLeaf), ...groups];
    return ruleGroup(operands.length >= 2 ? this.chosenMode() : 'AND', operands, this.minXp());
  });

  /** What the rule will say once saved, in words. */
  protected readonly summary = computed(() => {
    this.i18n.lang();
    const saved = this.rule();
    const rule = this.unsupported() && saved ? saved : this.currentRule();
    if (isNestedRule(rule) || this.unsupported()) return this.treeText(rule);
    const names = ruleLeaves(rule)
      .map(id => this.candidates().find(candidate => candidate.id === id)?.name)
      .filter((name): name is string => !!name);
    if (this.kind() === 'unit') {
      return describeUnitRule(names, rule.op, rule.minXp, (key, params) =>
        this.i18n.t(key, params),
      );
    }
    const description = describeRule(names, rule.op, this.kind());
    return this.i18n.t(description.key, description.params);
  });

  /** Dictionary key of a text that depends on whether it is a node or a unit rule. */
  protected key(text: string): string {
    return `rulesWizard.${this.kind()}.${text}`;
  }

  /** Dictionary key of the text for a rule the editor cannot change («Title» / «Body»). */
  protected unsupportedKey(part: 'Title' | 'Body'): string {
    if (this.kind() === 'unit') return `rulesWizard.unit.unsupported${part}`;
    const saved = this.rule();
    return saved && ruleDepth(saved) <= MAX_RULE_DEPTH && hasMinXp(saved)
      ? `rulesWizard.xpUnsupported${part}`
      : `rulesWizard.unsupported${part}`;
  }

  /** Why a saved prerequisite no longer comes before the subject: it is a node or a unit. */
  protected misplacedKey(): string {
    return this.kind() === 'unit' ? 'rulesWizard.unit.misplaced' : 'rulesWizard.misplaced';
  }

  /** Forward: the mode step is skipped when it does not apply. */
  next(): void {
    if (this.activeStep() === 'prerequisites') {
      if (!this.canLeavePrerequisites()) return;
      this.activeStep.set(this.modeApplies() ? 'mode' : 'review');
    } else if (this.activeStep() === 'mode') {
      this.activeStep.set('review');
    }
  }

  /** Backwards: the mode step is skipped when it does not apply. */
  back(): void {
    if (this.activeStep() === 'review') {
      this.activeStep.set(this.modeApplies() ? 'mode' : 'prerequisites');
    } else if (this.activeStep() === 'mode') {
      this.activeStep.set('prerequisites');
    }
  }

  /** A click on the stepper: any step but the mode while it does not apply. */
  onStepClick(index: number): void {
    const step = STEP_ORDER[index];
    if (!step || (step === 'mode' && !this.modeApplies())) return;
    if (step !== 'prerequisites' && !this.canLeavePrerequisites()) return;
    this.activeStep.set(step);
  }

  /** Whether the candidate is ticked in the root. */
  isSelected(id: string): boolean {
    return this.selectedIds().includes(id);
  }

  /** Ticks or unticks a candidate (blocked ones never arrive: their checkbox is disabled). */
  toggle(id: string, checked: boolean): void {
    const current = this.selectedIds();
    this.picked.set(
      checked ? [...new Set([...current, id])] : current.filter(selected => selected !== id),
    );
  }

  /**
   * «Todas las anteriores»: ticks every unit before this one and chooses «todos», so the unit opens
   * once all of them are completed. Units that cannot be required are left alone, and the focus
   * stays on the button; the change is announced.
   */
  selectAllPrevious(): void {
    const previous = this.previousIds();
    this.picked.set(previous);
    this.pickedMode.set('AND');
    this.announcement.set(
      previous.length === 1
        ? this.i18n.t('rulesWizard.unit.allPreviousOne')
        : this.i18n.t('rulesWizard.unit.allPreviousDone', { n: previous.length }),
    );
  }

  /** Types in the minimum XP field. */
  setXp(text: string): void {
    this.pickedXp.set(text);
  }

  /** Adds an empty group and moves the focus to its title, so the teacher can go on from there. */
  addGroup(): void {
    const groups = this.groupDrafts();
    const id = Math.max(0, ...groups.map(group => group.id)) + 1;
    this.pickedGroups.set([...groups, { id, op: 'OR', ids: [] }]);
    this.announcement.set(this.i18n.t('rulesWizard.group.added', { n: groups.length + 1 }));
    afterNextRender(() => this.groupTitles().at(-1)?.nativeElement.focus(), {
      injector: this.injector,
    });
  }

  /** Removes a group and puts the focus back on «Agregar grupo», the control that made it. */
  removeGroup(id: number): void {
    const groups = this.groupDrafts();
    const index = groups.findIndex(group => group.id === id);
    if (index < 0) return;
    this.pickedGroups.set(groups.filter(group => group.id !== id));
    this.announcement.set(this.i18n.t('rulesWizard.group.removed', { n: index + 1 }));
    afterNextRender(
      () => this.host.nativeElement.querySelector<HTMLElement>('.add-group button')?.focus(),
      { injector: this.injector },
    );
  }

  /** Ticks or unticks a candidate inside one group. */
  toggleInGroup(groupId: number, id: string, checked: boolean): void {
    this.pickedGroups.set(
      this.groupDrafts().map(group =>
        group.id !== groupId
          ? group
          : {
              ...group,
              ids: checked
                ? [...new Set([...group.ids, id])]
                : group.ids.filter(selected => selected !== id),
            },
      ),
    );
  }

  /** «Todos / cualquiera» of one group (the radio group hands over a string). */
  setGroupMode(groupId: number, value: string | undefined): void {
    if (value !== 'AND' && value !== 'OR') return;
    this.pickedGroups.set(
      this.groupDrafts().map(group => (group.id === groupId ? { ...group, op: value } : group)),
    );
  }

  /**
   * Emits the rule in course order; with fewer than two prerequisites the mode is «todos». The
   * tree travels only when it has groups or a minimum XP: a flat rule keeps the flat shape.
   */
  save(): void {
    if (this.unsupported() || !this.canLeavePrerequisites()) return;
    const rule = this.currentRule();
    this.completed.emit({
      mode: rule.op,
      prerequisiteIds: ruleLeaves(rule),
      ...(needsRuleTree(rule) ? { rule } : {}),
    });
  }

  /**
   * Whether the choice is valid: no group left empty and a minimum XP that is a whole number of 0
   * or more. Otherwise it says why and sends the focus to the first thing to fix (the XP field
   * first, then the groups), from whichever step the teacher was.
   */
  private canLeavePrerequisites(): boolean {
    const first = this.emptyGroups()[0];
    if (first === undefined && !this.xpInvalid()) return true;
    this.activeStep.set('prerequisites');
    this.showIssues.set(true);
    afterNextRender(
      () =>
        first === undefined || this.xpInvalid()
          ? this.host.nativeElement.querySelector<HTMLElement>('.xp-field input')?.focus()
          : this.groupTitles()[first - 1]?.nativeElement.focus(),
      { injector: this.injector },
    );
    return false;
  }

  /** A rule with groups or XP in words: `Requiere: A y (B o C)`, in unit words for a unit. */
  private treeText(rule: RuleGroup): string {
    const names = new Map(this.candidates().map(candidate => [candidate.id, candidate.name]));
    return describeRuleTree(
      rule,
      id => names.get(id) ?? id,
      (key, params) => this.i18n.t(key, params),
      this.kind(),
    );
  }
}

/**
 * The rule in words, as the editor and the rows show it: nothing required, one, or all / any of
 * several. Node and unit rules read differently («Requiere: …» / «Se abre al completar: …»).
 */
export function describeRule(
  names: readonly string[],
  mode: PrerequisiteMode,
  kind: RulesKind = 'node',
): { key: string; params: Record<string, string> } {
  const prefix = `rulesWizard.${kind}`;
  if (names.length === 0) return { key: `${prefix}.open`, params: {} };
  if (names.length === 1) return { key: `${prefix}.requiresOne`, params: { name: names[0] } };
  return {
    key: mode === 'OR' ? `${prefix}.requiresAny` : `${prefix}.requiresAll`,
    params: { names: names.join(', ') },
  };
}

/**
 * The rule of a unit in words: {@link describeRule} for the units it waits for, plus the minimum XP
 * when it asks for one («Se abre al completar: A y B · XP mínimo: 500»).
 */
export function describeUnitRule(
  names: readonly string[],
  mode: PrerequisiteMode,
  minXp: number | undefined,
  translate: (key: string, params?: Record<string, string | number>) => string,
): string {
  const units = describeRule(names, mode, 'unit');
  if (minXp === undefined) return translate(units.key, units.params);
  if (names.length === 0) return translate('rulesWizard.unit.onlyXp', { xp: minXp });
  return translate('rulesWizard.unit.withXp', {
    rule: translate(units.key, units.params),
    xp: minXp,
  });
}
