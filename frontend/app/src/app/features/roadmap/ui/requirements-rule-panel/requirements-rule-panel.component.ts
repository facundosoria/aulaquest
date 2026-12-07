import { NgTemplateOutlet } from '@angular/common';
import { ChangeDetectionStrategy, Component, computed, inject, input, output } from '@angular/core';

import {
  GenericBadge,
  GenericButton,
  GenericButtonStyle,
  GenericIcon,
  GenericSegmented,
  type GenericSegmentedOption,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import type { PrerequisiteMode } from '../../data-access/roadmap/roadmap.models';
import {
  draftLeafIds,
  type RequirementDraft,
  type RequirementDraftNode,
} from '../../domain/requirement-picker';

/** One element of the rule: a node, or a whole unit the student has to complete first. */
export interface RequirementsRuleRow {
  readonly id: string;
  readonly name: string;
  readonly kind: 'node' | 'unit';
  /** Unit the node lives in, printed under its name; empty for a unit. */
  readonly unitName?: string;
  /** 1-based place of the element in the rule, printed while the rule is being built on the map. */
  readonly order?: number;
}

/** An element a group holds: it is read inside the group, never picked one by one. */
export interface RequirementsRuleMember {
  readonly id: string;
  readonly name: string;
  readonly kind: 'node' | 'unit' | 'group';
}

/**
 * A group of the rule, listed as one more operand of the level it sits in: it carries its own
 * operator, how many elements it holds and those elements, painted read-only under it.
 */
export interface RequirementsRuleGroupRow {
  readonly id: string;
  readonly kind: 'group';
  /** Place of the group in the draft, which is also how the screen names it: `el equipo del módulo`. */
  readonly groupId: number;
  readonly op: PrerequisiteMode;
  readonly members: readonly RequirementsRuleMember[];
  readonly memberCount: number;
}

/** A first-level operand of the rule: a plain element or a whole group. */
export type RequirementsRuleOperand = RequirementsRuleRow | RequirementsRuleGroupRow;

/**
 * `id` of a first-level operand as the panel reports it: an element by its own id, a group by its
 * number. The caller marks and removes operands with this, so a group and an element never collide.
 */
export function ruleOperandRowId(operand: RequirementDraftNode): string {
  return operand.kind === 'leaf' ? operand.itemId : `group:${operand.id}`;
}

/**
 * The first-level operands of a draft as the panel paints them, numbered in the order they will be
 * saved. Shared by the screens that build a rule with the picker, so the same draft always reads
 * the same way wherever it is shown. `kindOf` says whether an element is a node or a whole unit,
 * since a draft only carries ids.
 */
export function requirementOperandRows(
  draft: RequirementDraft,
  nameOf: (itemId: string) => string,
  labelOf: (groupId: number) => string,
  kindOf: (itemId: string) => RequirementsRuleRow['kind'] = () => 'node',
): RequirementsRuleOperand[] {
  const order = new Map(draftLeafIds(draft).map((itemId, index) => [itemId, index + 1]));
  const memberOf = (operand: RequirementDraftNode): RequirementsRuleMember =>
    operand.kind === 'group'
      ? { id: ruleOperandRowId(operand), kind: 'group', name: labelOf(operand.id) }
      : { id: operand.itemId, kind: kindOf(operand.itemId), name: nameOf(operand.itemId) };
  return draft.operands.map((operand): RequirementsRuleOperand => {
    if (operand.kind === 'leaf') {
      return {
        id: operand.itemId,
        name: nameOf(operand.itemId),
        kind: kindOf(operand.itemId),
        order: order.get(operand.itemId),
      };
    }
    return {
      id: ruleOperandRowId(operand),
      kind: 'group',
      groupId: operand.id,
      op: operand.op,
      memberCount: operand.operands.length,
      members: operand.operands.map(memberOf),
    };
  });
}

/**
 * The rule of a node or a unit, painted the way the prerequisites picker paints it: one list of
 * what the student has to complete, the all / any choice when it means something, and the way into
 * the groups. It only paints and reports: the caller owns the rule and decides when to save it.
 * It is read in the selected node's fold and, with `editing`, it is the panel that builds the rule
 * the multi-selection on the map is picking.
 *
 * The list holds the first-level operands of the rule, so a group already built is one more row:
 * marking rows and pressing «Agrupar en Y / O» combines them, which is how groups nest. Every mark
 * and every action leaves through an output; the draft stays with the caller.
 */
@Component({
  selector: 'app-requirements-rule-panel',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    GenericBadge,
    GenericButton,
    GenericButtonStyle,
    GenericIcon,
    GenericSegmented,
    NgTemplateOutlet,
    TPipe,
  ],
  styleUrl: './requirements-rule-panel.component.css',
  template: `
    <section
      class="block"
      [attr.aria-label]="
        (editing() ? 'requirementsPicker.editingTitle' : 'requirementsPicker.sideTitle') | t
      "
    >
      <div class="rule-head">
        <p class="block-title">
          {{ (editing() ? 'requirementsPicker.editingLead' : 'requirementsPicker.ruleLead') | t }}
        </p>
        @if (rows().length > 0) {
          <generic-badge size="sm" tone="neutral">
            {{ (mode() === 'OR' ? 'requirementsPicker.opOr' : 'requirementsPicker.opAnd') | t }}
          </generic-badge>
        }
      </div>

      @if (rows().length === 0) {
        <p class="hint">
          {{
            (editing() ? 'requirementsPicker.editingEmpty' : 'requirementsPicker.pickedEmpty') | t
          }}
        </p>
      } @else {
        <ul class="picked-list">
          @for (row of rows(); track row.id) {
            <li class="picked-row">
              <!-- The operator is spelled between operands: a list does not say "and" by itself. -->
              @if (!$first) {
                <p class="rule-op">{{ opLabel() }}</p>
              }
              <div class="picked-main">
                @if (editing()) {
                  <button
                    type="button"
                    genericButton
                    variant="quiet"
                    size="sm"
                    class="picked-mark"
                    [attr.aria-pressed]="isMarked(row.id)"
                    [attr.aria-label]="markLabel(row)"
                    (click)="mark.emit(row.id)"
                  >
                    <ng-container
                      [ngTemplateOutlet]="operandBody"
                      [ngTemplateOutletContext]="{ $implicit: row }"
                    />
                  </button>
                } @else {
                  <span class="picked-mark">
                    <ng-container
                      [ngTemplateOutlet]="operandBody"
                      [ngTemplateOutletContext]="{ $implicit: row }"
                    />
                  </span>
                }
                <generic-button
                  iconOnly
                  variant="quiet"
                  size="sm"
                  [ariaLabel]="removeLabel(row)"
                  (click)="remove.emit(row.id)"
                >
                  <generic-icon name="close" [size]="16" />
                </generic-button>
              </div>

              @if (asGroup(row); as groupRow) {
                <!-- What the group holds is read here, never picked one by one: it is one operand. -->
                <p class="group-op">{{ groupOpLabel(groupRow) }}</p>
                <ul
                  class="group-members"
                  [attr.aria-label]="
                    'requirementsPicker.groupMembersLabel' | t: { n: groupRow.groupId }
                  "
                >
                  @for (member of groupRow.members; track member.id) {
                    <li class="group-member">
                      <span class="group-member-kind">{{ memberKindKey(member.kind) | t }}</span>
                      <span class="group-member-name">{{ member.name }}</span>
                    </li>
                  }
                </ul>
              }
            </li>
          }
        </ul>

        <!-- Two or more operands marked: wrap them in a new group, which is how groups nest. -->
        @if (showsGroupActions()) {
          <div class="group-actions">
            <generic-button variant="secondary" size="sm" (click)="group.emit('AND')">
              {{ 'requirementsPicker.groupAnd' | t }}
            </generic-button>
            <generic-button variant="secondary" size="sm" (click)="group.emit('OR')">
              {{ 'requirementsPicker.groupOr' | t }}
            </generic-button>
          </div>
          <p class="hint">{{ 'requirementsPicker.groupHint' | t }}</p>
        }

        @if (summary(); as preview) {
          <p class="rule-preview">
            <span class="rule-preview-label">{{ 'requirementsPicker.previewLabel' | t }}</span>
            {{ preview }}
          </p>
        }

        @if (showsMode()) {
          <generic-segmented
            [label]="'requirementsPicker.opLabel' | t"
            [options]="modeOptions()"
            [value]="mode()"
            (valueChange)="onModeChange($event)"
          />
        }
      }

      <!-- The caller owns the label and when it may be pressed: the folded panel shows no action. -->
      @if (submitLabel()) {
        <generic-button
          variant="primary"
          size="sm"
          class="submit"
          [disabled]="submitDisabled()"
          (click)="submitRule.emit()"
        >
          {{ submitLabel() }}
        </generic-button>
      }
    </section>

    <!-- What a row paints: inside the button that marks it, or as plain text in the read-only fold. -->
    <ng-template #operandBody let-row>
      @if (asGroup(row); as groupRow) {
        <generic-badge size="sm" tone="primary">
          {{ (groupRow.op === 'OR' ? 'requirementsPicker.opOr' : 'requirementsPicker.opAnd') | t }}
        </generic-badge>
        <span class="picked-text">
          <span class="picked-name">
            {{ 'requirementsPicker.groupLabel' | t: { n: groupRow.groupId } }}
          </span>
          <span class="picked-unit">
            {{ 'requirementsPicker.groupMembers' | t: { n: groupRow.memberCount } }}
          </span>
        </span>
      } @else if (asLeaf(row); as leaf) {
        @if (editing() && leaf.order) {
          <span class="picked-order" aria-hidden="true">{{ leaf.order }}</span>
        }
        <generic-badge size="sm" [tone]="leaf.kind === 'node' ? 'neutral' : 'primary'">
          {{
            (leaf.kind === 'node' ? 'requirementsPicker.kindNode' : 'requirementsPicker.kindUnit')
              | t
          }}
        </generic-badge>
        <span class="picked-text">
          <span class="picked-name">{{ leaf.name }}</span>
          @if (leaf.unitName) {
            <span class="picked-unit">{{ leaf.unitName }}</span>
          }
        </span>
      }
      @if (isMarked(row.id)) {
        <generic-icon name="check" [size]="16" />
      }
    </ng-template>
  `,
})
export class RequirementsRulePanelComponent {
  private readonly i18n = inject(I18nPort);

  /** First-level operands of the rule, in the order they will be saved. */
  readonly rows = input.required<readonly RequirementsRuleOperand[]>();
  /** Ids of the operands marked to be grouped; a mark never removes anything from the rule. */
  readonly marked = input<readonly string[]>([]);
  readonly mode = input<PrerequisiteMode>('AND');
  /**
   * The rule is being built on the map instead of being read in a fold: the panel then numbers
   * the chosen elements and shows the action that saves the rule. Default off, so the folded use
   * keeps its own texts and no action.
   */
  readonly editing = input(false);
  /** Text of the action that saves the rule; empty (the default) hides it. */
  readonly submitLabel = input('');
  readonly submitDisabled = input(false);
  /** The rule in words as it is being built, e.g. `A y (B o C)`. Empty hides the line. */
  readonly summary = input('');

  /** An operand was marked or unmarked; the caller owns the mark. */
  readonly mark = output<string>();
  /** Wrap what is marked in a new group with this operator. */
  readonly group = output<PrerequisiteMode>();
  /** Take that operand out of the rule: a leaf, or the whole group. */
  readonly remove = output<string>();
  readonly modeChange = output<PrerequisiteMode>();
  readonly submitRule = output<void>();

  readonly modeOptions = computed<GenericSegmentedOption[]>(() => {
    this.i18n.lang();
    return [
      { value: 'AND', label: this.i18n.t('requirementsPicker.opAnd') },
      { value: 'OR', label: this.i18n.t('requirementsPicker.opOr') },
    ];
  });

  /** All / any only means something with two or more operands at the root. */
  readonly showsMode = computed(() => this.rows().length > 1);

  /** Grouping needs two operands: one alone is already what it is. */
  readonly showsGroupActions = computed(() => this.marked().length > 1);

  isMarked(rowId: string): boolean {
    return this.marked().includes(rowId);
  }

  /** The row as a group, or null when it is a plain element; the template narrows with it. */
  asGroup(row: RequirementsRuleOperand): RequirementsRuleGroupRow | null {
    return row.kind === 'group' ? row : null;
  }

  /** The row as a plain element, or null when it is a group. */
  asLeaf(row: RequirementsRuleOperand): RequirementsRuleRow | null {
    return row.kind === 'group' ? null : row;
  }

  /** Accessible name of the mark control: it says what marking the row does, not only that it is on. */
  markLabel(row: RequirementsRuleOperand): string {
    if (row.kind === 'group') {
      return this.i18n.t(
        this.isMarked(row.id)
          ? 'requirementsPicker.unmarkGroupAria'
          : 'requirementsPicker.markGroupAria',
        { n: row.groupId },
      );
    }
    return this.i18n.t(
      this.isMarked(row.id)
        ? 'requirementsPicker.unmarkLeafAria'
        : 'requirementsPicker.markLeafAria',
      { name: row.name },
    );
  }

  /** Accessible name of the removal: a group leaves as a group, keeping what it held. */
  removeLabel(row: RequirementsRuleOperand): string {
    return row.kind === 'group'
      ? this.i18n.t('requirementsPicker.removeGroupAria', { n: row.groupId })
      : this.i18n.t('requirementsPicker.removeAria', { name: row.name });
  }

  /** Dictionary key of the word that names what an element of a group is. */
  memberKindKey(kind: RequirementsRuleMember['kind']): string {
    if (kind === 'group') return 'requirementsPicker.groupKind';
    return kind === 'node' ? 'requirementsPicker.kindNode' : 'requirementsPicker.kindUnit';
  }

  onModeChange(value: string): void {
    this.modeChange.emit(value === 'OR' ? 'OR' : 'AND');
  }

  /** The root operator, spelled between the operands of the list. */
  opLabel(): string {
    this.i18n.lang();
    return this.i18n.t(
      this.mode() === 'OR' ? 'requirementsPicker.opOr' : 'requirementsPicker.opAnd',
    );
  }

  /** The operator of one group, printed on top of its members. */
  groupOpLabel(row: RequirementsRuleGroupRow): string {
    this.i18n.lang();
    return this.i18n.t(row.op === 'OR' ? 'requirementsPicker.opOr' : 'requirementsPicker.opAnd');
  }
}
