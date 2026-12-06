import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  input,
  linkedSignal,
  model,
  signal,
} from '@angular/core';

import {
  GenericButton,
  GenericButtonStyle,
  GenericCallout,
  GenericInput,
  GenericSegmented,
  type GenericSegmentedOption,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import type { PrerequisiteMode } from '../../data-access/roadmap/roadmap.models';
import {
  describePrerequisiteRejection,
  type PrerequisiteRejection,
} from '../../domain/prerequisite-policy';
import {
  addEmptyDraftGroup,
  applyCandidateBatch,
  canvasVerdictOf,
  dissolveDraftGroup,
  draftHasGroup,
  draftLeafIds,
  invalidDraftLeafIds,
  invalidMinXpGroupIds,
  removeDraftLeaf,
  requirementGroupViews,
  requirementItemsOf,
  requirementSummary,
  setDraftMinXp,
  setDraftOp,
  toggleBatchCandidate,
  type BatchApplyMode,
  type BatchRejection,
  type RequirementCanvas,
  type RequirementDraft,
  type RequirementOwner,
} from '../../domain/requirement-picker';
import {
  RequirementsCanvasComponent,
  type RequirementPick,
} from '../requirements-canvas/requirements-canvas.component';

/** Id of the root group: it is the rule itself, not one of its groups. */
const ROOT_GROUP = 0;

/**
 * «Prerrequisitos» step of the creation wizard: builds the rule of an element that does not exist
 * yet. It is presentational: the wizard owns the draft (two-way `draft`) and the canvas, which it
 * builds with {@link requirementCanvasOf} around a placeholder owner, so eligibility and its
 * reasons come from the shared prerequisite policy and display order never limits the choice.
 *
 * Candidates marked on the canvas fill a batch kept apart from the draft; applying it revalidates
 * the whole batch and adds it, all or nothing, to the active group or wraps it in a new AND / OR
 * group there. Each group has its own AND / OR and optional minimum XP; groups nest and are never
 * flattened. «Se desbloquea con» reads the rule in words.
 *
 * Accessibility: every control is a real button or a labelled field, the canvas is walked with the
 * arrow keys, every change is announced in a polite live region, and the active group, refused
 * candidates and invalid minimums are said in words, never only in colour.
 */
@Component({
  selector: 'app-prerequisites-step',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    GenericButton,
    GenericButtonStyle,
    GenericCallout,
    GenericInput,
    GenericSegmented,
    RequirementsCanvasComponent,
    TPipe,
  ],
  template: `
    <p class="hint">{{ 'nodeWizard.prerequisites.hint' | t }}</p>

    @if (!hasCandidates()) {
      <generic-callout tone="info" [live]="false" [title]="'requirementsPicker.noneTitle' | t">
        {{ 'nodeWizard.prerequisites.noneBody' | t }}
      </generic-callout>
    } @else {
      <section class="block" aria-labelledby="wizard-prereq-candidates">
        <h4 id="wizard-prereq-candidates" class="block-title">
          {{ 'nodeWizard.prerequisites.candidatesTitle' | t }}
        </h4>
        <app-requirements-canvas
          [mode]="mode()"
          [units]="candidateUnits()"
          [selected]="batch()"
          [inRule]="leafIds()"
          (toggled)="onToggled($event)"
        />
        <p class="hint">
          {{ 'requirementsPicker.batch.title' | t: { n: batch().length } }} ·
          {{ 'requirementsPicker.batch.target' | t: { group: groupTitle(activeGroup()) } }}
        </p>
        <div class="actions">
          <button
            type="button"
            genericButton
            variant="primary"
            size="sm"
            [disabled]="batch().length === 0"
            (click)="applyBatch('active')"
          >
            {{ 'requirementsPicker.batch.applyActive' | t }}
          </button>
          <button
            type="button"
            genericButton
            variant="secondary"
            size="sm"
            [disabled]="batch().length === 0"
            (click)="applyBatch('and')"
          >
            {{ 'requirementsPicker.batch.applyAnd' | t }}
          </button>
          <button
            type="button"
            genericButton
            variant="secondary"
            size="sm"
            [disabled]="batch().length === 0"
            (click)="applyBatch('or')"
          >
            {{ 'requirementsPicker.batch.applyOr' | t }}
          </button>
          <button
            type="button"
            genericButton
            variant="quiet"
            size="sm"
            [disabled]="batch().length === 0"
            (click)="clearBatch()"
          >
            {{ 'requirementsPicker.batch.clear' | t }}
          </button>
        </div>
        @if (rejectedRows().length > 0) {
          <generic-callout
            tone="danger"
            [live]="false"
            [title]="'requirementsPicker.batch.rejectedTitle' | t"
          >
            <p>{{ 'requirementsPicker.batch.rejectedBody' | t }}</p>
            <ul class="leaves">
              @for (row of rejectedRows(); track row.id) {
                <li>{{ row.text }}</li>
              }
            </ul>
          </generic-callout>
        }
      </section>
    }

    <section class="block" aria-labelledby="wizard-prereq-rule">
      <h4 id="wizard-prereq-rule" class="block-title">
        {{ 'requirementsPicker.sideTitle' | t }}
      </h4>
      @if (invalidLeafIds().length > 0) {
        <generic-callout
          tone="warning"
          [live]="false"
          [title]="'nodeWizard.prerequisites.invalidTitle' | t"
        >
          {{ 'requirementsPicker.invalidBlock' | t }}
        </generic-callout>
      }
      @for (group of groupViews(); track group.id) {
        <div
          class="rule-group"
          role="group"
          [class.is-active]="isActiveGroup(group.id)"
          [style.--group-depth]="group.depth"
          [attr.data-group]="group.id"
          [attr.aria-label]="groupTitle(group.id)"
        >
          <div class="group-head">
            <button
              type="button"
              genericButton
              size="sm"
              [variant]="isActiveGroup(group.id) ? 'primary' : 'quiet'"
              [attr.aria-pressed]="isActiveGroup(group.id)"
              [attr.aria-label]="
                'requirementsPicker.useAsActiveAria' | t: { group: groupTitle(group.id) }
              "
              (click)="setActiveGroup(group.id)"
            >
              {{ groupTitle(group.id) }}
              @if (isActiveGroup(group.id)) {
                <span class="group-active">· {{ 'requirementsPicker.activeGroup' | t }}</span>
              }
            </button>
            @if (group.id !== 0) {
              <generic-button
                variant="ghost"
                size="sm"
                [ariaLabel]="
                  'graphEditor.rule.removeGroupAria' | t: { group: groupTitle(group.id) }
                "
                (click)="removeGroup(group.id)"
              >
                {{ 'graphEditor.rule.removeGroup' | t }}
              </generic-button>
            }
          </div>

          <generic-segmented
            size="sm"
            [label]="'graphEditor.rule.opLabel' | t: { group: groupTitle(group.id) }"
            [options]="opOptions()"
            [value]="group.op"
            (valueChange)="setOp(group.id, $event)"
          />

          <generic-input
            type="text"
            inputmode="numeric"
            autocomplete="off"
            [label]="'graphEditor.rule.xpLabel' | t: { group: groupTitle(group.id) }"
            [hint]="'requirementsPicker.xpHint' | t"
            [error]="isXpInvalid(group.id) ? ('requirementsPicker.xpInvalid' | t) : ''"
            [value]="group.minXpText"
            (valueChange)="setXp(group.id, $event)"
          />

          @if (group.leaves.length > 0) {
            <ul class="leaves">
              @for (leaf of group.leaves; track leaf.id) {
                <li class="leaf">
                  <span class="leaf-name">
                    {{ leaf.name }}
                    @if (leaf.invalidNote) {
                      <span class="leaf-invalid">{{ leaf.invalidNote }}</span>
                    }
                  </span>
                  <generic-button
                    variant="quiet"
                    size="sm"
                    [ariaLabel]="'graphEditor.rule.removeLeafAria' | t: { name: leaf.name }"
                    (click)="removeLeaf(leaf.id)"
                  >
                    {{ 'requirementsPicker.remove' | t }}
                  </generic-button>
                </li>
              }
            </ul>
          }
          @for (child of group.groups; track child.id) {
            <p class="hint">{{ 'graphEditor.rule.contains' | t: { group: child.label } }}</p>
          }
          @if (group.leaves.length === 0 && group.groups.length === 0) {
            <p class="hint">{{ 'requirementsPicker.groupEmpty' | t }}</p>
          }
        </div>
      }
      <div class="actions">
        <button type="button" genericButton variant="secondary" size="sm" (click)="addSubgroup()">
          {{ 'graphEditor.rule.addSubgroup' | t }}
        </button>
      </div>
    </section>

    <section class="block summary-block" aria-labelledby="wizard-prereq-summary">
      <h4 id="wizard-prereq-summary" class="block-title">
        {{ 'graphEditor.rule.unlocksWith' | t }}
      </h4>
      <p class="summary">{{ summary() || ('requirementsPicker.summaryEmpty' | t) }}</p>
    </section>

    <p class="tpi-sr-only" aria-live="polite">{{ announcement() }}</p>
  `,
  styleUrl: './prerequisites-step.component.css',
})
export class PrerequisitesStepComponent {
  private readonly i18n = inject(I18nPort);

  /** Whether the rule requires nodes (a node owner) or units (a unit owner). */
  readonly mode = input<RequirementOwner>('node');
  /** Course drawn around the placeholder owner, with the policy's verdict on every candidate. */
  readonly canvas = input.required<RequirementCanvas>();
  /** The rule being built; the wizard keeps it, so going back and forth never loses it. */
  readonly draft = model.required<RequirementDraft>();

  /** Candidates marked on the canvas, in marking order; not part of the rule until applied. */
  readonly batch = signal<string[]>([]);
  /** Group the batch and new subgroups go into: the root until the teacher picks another one. */
  readonly activeGroup = linkedSignal<RequirementDraft, number>({
    source: this.draft,
    computation: (draft, previous) =>
      previous && draftHasGroup(draft, previous.value) ? previous.value : ROOT_GROUP,
  });
  readonly batchRejected = signal<readonly BatchRejection[]>([]);
  /** Last change to read out. */
  readonly announcement = signal('');

  private readonly verdictOf = computed(() => canvasVerdictOf(this.canvas(), this.mode()));

  /** Units worth drawing: a node rule only needs units with nodes in them. */
  readonly candidateUnits = computed(() =>
    this.mode() === 'section'
      ? this.canvas().units
      : this.canvas().units.filter(unit => unit.items.length > 0),
  );

  readonly hasCandidates = computed(() =>
    this.mode() === 'section'
      ? this.canvas().units.some(unit => unit.eligible)
      : requirementItemsOf(this.canvas()).some(item => item.eligible && !item.self),
  );

  private readonly names = computed(() => {
    const names = new Map<string, string>();
    for (const unit of this.canvas().units) {
      names.set(unit.id, unit.name);
      for (const item of unit.items) names.set(item.id, item.name);
    }
    return names;
  });

  readonly leafIds = computed(() => draftLeafIds(this.draft()));
  readonly invalidLeafIds = computed(() => invalidDraftLeafIds(this.draft(), this.verdictOf()));
  private readonly invalidXpGroups = computed(() => new Set(invalidMinXpGroupIds(this.draft())));

  readonly groupViews = computed(() => {
    const invalid = new Set(this.invalidLeafIds());
    return requirementGroupViews(
      this.draft(),
      id => this.nameOf(id),
      id => this.i18n.t('graphEditor.rule.subgroup', { n: id }),
    ).map(group => ({
      ...group,
      leaves: group.leaves.map(leaf => ({
        ...leaf,
        invalidNote: invalid.has(leaf.id)
          ? this.i18n.t('requirementsPicker.invalidNote', {
              reason: this.reasonText(this.verdictOf()(leaf.id).reasons),
            })
          : '',
      })),
    }));
  });

  readonly rejectedRows = computed(() =>
    this.batchRejected().map(rejection => ({
      id: rejection.id,
      text: this.i18n.t('requirementsPicker.batch.rejectedRow', {
        name: this.nameOf(rejection.id),
        reason: rejection.reasons.map(reason => this.reasonText([reason])).join('; '),
      }),
    })),
  );

  readonly summary = computed(() =>
    requirementSummary(this.draft(), id => this.nameOf(id), {
      and: this.i18n.t('rulesWizard.group.and'),
      or: this.i18n.t('rulesWizard.group.or'),
      xp: minXp => this.i18n.t('graphEditor.rule.xpAtLeast', { xp: minXp }),
    }),
  );

  readonly opOptions = computed<GenericSegmentedOption[]>(() => [
    { value: 'AND', label: this.i18n.t('graphEditor.rule.opAnd') },
    { value: 'OR', label: this.i18n.t('graphEditor.rule.opOr') },
  ]);

  groupTitle(groupId: number): string {
    return groupId === ROOT_GROUP
      ? this.i18n.t('graphEditor.rule.root')
      : this.i18n.t('graphEditor.rule.subgroup', { n: groupId });
  }

  protected isActiveGroup(groupId: number): boolean {
    return this.activeGroup() === groupId;
  }

  protected isXpInvalid(groupId: number): boolean {
    return this.invalidXpGroups().has(groupId);
  }

  /** A click on the canvas marks or unmarks a candidate of the batch; the rule does not change. */
  onToggled(pick: RequirementPick): void {
    const batch = toggleBatchCandidate(this.batch(), pick.id);
    this.batch.set(batch);
    this.batchRejected.set([]);
    this.announce(
      batch.includes(pick.id)
        ? 'requirementsPicker.announce.batchMarked'
        : 'requirementsPicker.announce.batchUnmarked',
      { name: pick.name, n: batch.length },
    );
  }

  clearBatch(): void {
    this.batch.set([]);
    this.batchRejected.set([]);
  }

  setActiveGroup(groupId: number): void {
    this.activeGroup.set(groupId);
    this.announce('requirementsPicker.announce.activeGroup', { group: this.groupTitle(groupId) });
  }

  /**
   * Revalidates the whole batch against the latest draft and applies it all or nothing; a refusal
   * leaves the rule as it was and lists every reason.
   */
  applyBatch(mode: BatchApplyMode): void {
    const target = this.activeGroup();
    const result = applyCandidateBatch(this.draft(), this.batch(), target, mode, this.verdictOf());
    if (!result.ok) {
      this.batchRejected.set(result.rejected);
      if (result.cause === 'rejected') this.announce('requirementsPicker.announce.batchRejected');
      if (result.cause === 'group-missing') this.announce('requirementsPicker.batch.groupMissing');
      return;
    }
    this.clearBatch();
    if (result.added.length === 0) {
      this.announce('requirementsPicker.announce.batchNothing');
      return;
    }
    this.draft.set(result.draft);
    this.announce('requirementsPicker.announce.batchApplied', {
      count: result.added.length,
      group: this.groupTitle(result.groupId ?? target),
    });
  }

  /** «+ Subgrupo»: an empty OR group inside the active one, which becomes active. */
  addSubgroup(): void {
    const created = addEmptyDraftGroup(this.draft(), this.activeGroup(), 'OR');
    if (!created) return;
    this.draft.set(created.draft);
    this.activeGroup.set(created.groupId);
    this.announce('graphEditor.announce.subgroupAdded', {
      group: this.groupTitle(created.groupId),
    });
  }

  setOp(groupId: number, value: string): void {
    const op: PrerequisiteMode = value === 'OR' ? 'OR' : 'AND';
    this.draft.set(setDraftOp(this.draft(), groupId, op));
  }

  setXp(groupId: number, text: string): void {
    this.draft.set(setDraftMinXp(this.draft(), groupId, text));
  }

  removeLeaf(id: string): void {
    this.draft.set(removeDraftLeaf(this.draft(), id));
    this.announce('requirementsPicker.announce.unpicked', { name: this.nameOf(id) });
  }

  /** Removes a group and keeps its members, so nothing chosen is lost. */
  removeGroup(groupId: number): void {
    this.draft.set(dissolveDraftGroup(this.draft(), groupId));
    this.announce('requirementsPicker.announce.groupRemoved', { n: groupId });
  }

  private nameOf(id: string): string {
    return this.names().get(id) ?? id;
  }

  private reasonText(reasons: readonly PrerequisiteRejection[]): string {
    return describePrerequisiteRejection(reasons, (key, params) => this.i18n.t(key, params));
  }

  private announce(key: string, params?: Record<string, string | number>): void {
    this.announcement.set(this.i18n.t(key, params));
  }
}
