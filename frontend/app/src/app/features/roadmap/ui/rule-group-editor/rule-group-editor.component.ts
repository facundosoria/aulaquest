import { ChangeDetectionStrategy, Component, computed, inject, input, output } from '@angular/core';

import {
  GenericButton,
  GenericButtonStyle,
  GenericInput,
  GenericSegmented,
  type GenericSegmentedOption,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import type { PrerequisiteMode } from '../../data-access/roadmap/roadmap.models';
import type { RequirementGroupView } from '../../domain/requirement-picker';

/** Id of the root group: it is the rule itself, not one of its groups. */
const ROOT_GROUP = 0;

/** One element of a group; `invalidNote` says in words why the policy now refuses it. */
export interface RuleGroupEditorLeaf {
  readonly id: string;
  readonly name: string;
  readonly invalidNote?: string;
}

/** A flattened group view (`requirementGroupViews`), optionally with invalid notes on its leaves. */
export interface RuleGroupEditorGroup extends Omit<RequirementGroupView, 'leaves'> {
  readonly leaves: readonly RuleGroupEditorLeaf[];
}

export interface RuleGroupOpChange {
  readonly groupId: number;
  readonly op: PrerequisiteMode;
}

export interface RuleGroupXpChange {
  readonly groupId: number;
  readonly text: string;
}

let nextEditorId = 0;

/**
 * The AND / OR groups of a requirement draft, one card per group, indented by depth. Each card
 * picks the active group (the one new requirements go into), its operator, its minimum XP and lets
 * the teacher remove its elements or the group itself (its members stay in the parent).
 *
 * Purely presentational: it renders the views it gets and emits every change; the page owns the
 * draft. Subgroups are listed by reference; with `markable` they become toggles the page uses to
 * nest them into a new group, otherwise they are a plain «Contains …» note.
 *
 * Accessibility: every control is a real button or field with a name that includes the group,
 * the active and marked states are said in words and with `aria-pressed`, never only in colour,
 * and the XP error is tied to its field.
 */
@Component({
  selector: 'app-rule-group-editor',
  standalone: true,
  imports: [GenericButton, GenericButtonStyle, GenericInput, GenericSegmented, TPipe],
  templateUrl: './rule-group-editor.component.html',
  styleUrl: './rule-group-editor.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class RuleGroupEditorComponent {
  private readonly i18n = inject(I18nPort);

  /** The root and its groups, depth first, as `requirementGroupViews` returns them. */
  readonly groups = input.required<readonly RuleGroupEditorGroup[]>();
  /** Visible name of a group (`Regla completa`, `el equipo del módulo`...). */
  readonly titleOf = input.required<(groupId: number) => string>();
  /** Group the next requirements go into. */
  readonly activeGroupId = input(ROOT_GROUP);
  /** Group whose minimum XP was typed wrong; -1 when none. */
  readonly invalidXpGroupId = input(-1);
  /** Hides the minimum XP of the root while it is empty (a node rule with nothing required). */
  readonly hideEmptyRootXp = input(false);
  /** Whether subgroups are toggles to nest them into a new group. */
  readonly markable = input(false);
  readonly markedGroupIds = input<readonly number[]>([]);

  readonly activeGroupChange = output<number>();
  readonly opChange = output<RuleGroupOpChange>();
  readonly xpChange = output<RuleGroupXpChange>();
  readonly removeLeaf = output<string>();
  readonly removeGroup = output<number>();
  readonly markToggle = output<number>();

  /** Prefix of the ids of this instance, so two editors on one page never share one. */
  protected readonly idPrefix = `rule-group-editor-${nextEditorId++}`;

  protected readonly opOptions = computed<GenericSegmentedOption[]>(() => [
    { value: 'AND', label: this.i18n.t('requirementsPicker.opAnd') },
    { value: 'OR', label: this.i18n.t('requirementsPicker.opOr') },
  ]);

  protected isRoot(groupId: number): boolean {
    return groupId === ROOT_GROUP;
  }

  protected showsXp(group: RuleGroupEditorGroup): boolean {
    if (!this.hideEmptyRootXp() || group.id !== ROOT_GROUP) return true;
    return group.leaves.length + group.groups.length > 0;
  }

  protected isMarked(groupId: number): boolean {
    return this.markedGroupIds().includes(groupId);
  }

  protected onOp(groupId: number, value: string): void {
    this.opChange.emit({ groupId, op: value === 'OR' ? 'OR' : 'AND' });
  }
}
