import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  input,
  output,
  signal,
} from '@angular/core';

import { GenericButtonStyle, GenericIcon, type GenericIconName } from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import type { NodeType, PrerequisiteMode } from '../../data-access/roadmap/roadmap.models';
import { NODE_TYPE_LIST_ICON } from '../labels';

/** One prerequisite of a node, ready to show as a chip. */
export interface PrerequisiteChip {
  readonly id: string;
  readonly name: string;
  /** Kind of node, for its icon; null when the node has none (a reading without a type). */
  readonly type: NodeType | null;
  /** Name of its unit when it lives in another one than the list's; null otherwise. */
  readonly unit: string | null;
  /** Mode of the group it is in: all of them (AND) or any one (OR). */
  readonly mode: PrerequisiteMode;
  /** Whether the viewer already passed it; null where there is no progress (the editor). */
  readonly completed: boolean | null;
}

/** How many chips show before the rest folds into a «+N» control. */
const DEFAULT_VISIBLE_CHIPS = 3;

/**
 * The prerequisites of a node: one «Depends on (all):» label followed by one chip each, the same
 * in the editor and in the student's list. A chip takes the viewer to its node,
 * and the chips past the limit fold behind an expand control.
 */
@Component({
  selector: 'app-prerequisite-chips',
  standalone: true,
  imports: [GenericButtonStyle, GenericIcon, TPipe],
  templateUrl: './prerequisite-chips.component.html',
  styleUrl: './prerequisite-chips.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class PrerequisiteChipsComponent {
  private readonly i18n = inject(I18nPort);

  readonly prerequisites = input.required<readonly PrerequisiteChip[]>();
  /** i18n key of how the prerequisites combine; null with fewer than two. */
  readonly modeKey = input<string | null>(null);
  readonly limit = input(DEFAULT_VISIBLE_CHIPS);
  /** Id of the prerequisite the viewer chose. */
  readonly chosen = output<string>();

  protected readonly expanded = signal(false);

  protected readonly label = computed(() => {
    const title = this.i18n.t('roadmapNodes.dependency.title');
    const modeKey = this.modeKey();
    return modeKey ? `${title} (${this.i18n.t(modeKey)}):` : `${title}:`;
  });

  protected readonly visible = computed(() =>
    this.expanded() ? this.prerequisites() : this.prerequisites().slice(0, this.limit()),
  );

  protected readonly foldable = computed(() => this.prerequisites().length > this.limit());

  protected readonly hiddenCount = computed(() => this.prerequisites().length - this.limit());

  protected toggle(): void {
    this.expanded.update(open => !open);
  }

  protected iconOf(chip: PrerequisiteChip): GenericIconName {
    return chip.type ? NODE_TYPE_LIST_ICON[chip.type] : 'book';
  }

  protected variantOf(chip: PrerequisiteChip): 'success' | 'ghost' {
    return chip.completed ? 'success' : 'ghost';
  }

  /** The chip's name for screen readers: unit included, and the status when there is one. */
  protected ariaLabel(chip: PrerequisiteChip): string {
    const name = chip.unit
      ? this.i18n.t('roadmapNodes.dependency.inUnit', { name: chip.name, unit: chip.unit })
      : chip.name;
    if (chip.completed === null) return this.i18n.t('roadmapNodes.dependency.goTo', { name });
    const status = this.i18n.t(
      chip.completed ? 'courseMap.statusCompleted' : 'roadmapNodes.dependency.pending',
    );
    return this.i18n.t('roadmapNodes.dependency.goToStatus', { name, status });
  }
}
