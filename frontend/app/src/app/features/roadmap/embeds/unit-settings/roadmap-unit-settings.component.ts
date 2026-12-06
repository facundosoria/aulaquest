import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';

import { GenericIcon, GenericSelect, type GenericSelectOption } from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import type { Biome } from '../../data-access/roadmap/biomes';
import { sectionPath, withSubsections } from '../../data-access/roadmap/roadmap.models';
import { RoadmapStore } from '../../data-access/roadmap/roadmap.store';
import { describeRuleTree, isNestedRule, ruleLeavesTyped } from '../../domain/rule-tree';
import { BIOME_LABEL, SELECTABLE_BIOMES } from '../../ui/labels';
import { describeUnitRule } from '../../ui/rules-wizard/rules-wizard.component';

/** Which piece of the unit settings a header slot shows. */
export type UnitSettingsPart = 'biome' | 'rule';

/**
 * Roadmap settings of a Courses section, shown in its header. The `biome` part is a compact
 * biome picker; the `rule` part is the unlock condition, shown only when the unit waits for
 * something. Only for whoever edits the course, and only once the section is a roadmap unit.
 */
@Component({
  selector: 'app-roadmap-unit-settings',
  standalone: true,
  imports: [GenericIcon, GenericSelect, TPipe],
  templateUrl: './roadmap-unit-settings.component.html',
  styleUrl: './roadmap-unit-settings.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class RoadmapUnitSettingsComponent {
  readonly store = inject(RoadmapStore);
  private readonly i18n = inject(I18nPort);

  /** Title of the Courses section: the roadmap unit is the one named after it. */
  readonly sectionTitle = input.required<string>();
  /** Whether the user can edit the course: the settings stay hidden otherwise. */
  readonly canWrite = input(false);
  /** Piece to show in this slot of the header. */
  readonly part = input<UnitSettingsPart>('biome');

  readonly unit = computed(() => this.store.unitOfCourseSection(this.sectionTitle()));

  /** Biome of a unit that never chose one, as the worlds draw it. */
  protected readonly defaultBiome: Biome = 'Forest';

  /** Every biome a teacher can choose, with its name. */
  readonly biomeOptions = computed<GenericSelectOption[]>(() => {
    this.i18n.lang();
    return SELECTABLE_BIOMES.map(biome => ({
      value: biome,
      label: this.i18n.t(BIOME_LABEL[biome].label),
    }));
  });

  /**
   * Changes only the biome of the unit (RF-CUR-04): the biome belongs to the roadmap, while the
   * name and order come from Courses, so they travel as they are.
   */
  changeBiome(value: string): void {
    const unit = this.unit();
    if (!unit || !(value in BIOME_LABEL) || value === (unit.biome ?? this.defaultBiome)) return;
    this.store.editSection(unit.id, {
      name: unit.name,
      xpThreshold: unit.xpThreshold,
      biome: value as Biome,
    });
  }

  /** Whether the unit opens from the start: no units to complete and no minimum XP. */
  readonly isOpenUnit = computed(() => {
    const unit = this.unit();
    if (!unit) return true;
    if (unit.rule && (isNestedRule(unit.rule) || ruleLeavesTyped(unit.rule, 'section').length > 0))
      return false;
    return (unit.prerequisiteSectionIds ?? []).length === 0 && !unit.rule?.minXp;
  });

  /** The rule of the unit in words: open, or which units it waits for. */
  readonly unitRuleText = computed(() => {
    this.i18n.lang();
    const unit = this.unit();
    if (!unit) return '';
    // Units and subsections are named by their path ("Unit › Subsection").
    const sections = this.store.sections();
    const pathName = (id: string): string =>
      sectionPath(sections, id)
        .map(pathSection => pathSection.name)
        .join(' › ');
    if (
      unit.rule &&
      (isNestedRule(unit.rule) ||
        ruleLeavesTyped(unit.rule, 'section').some(ref => ref.kind === 'node'))
    ) {
      const unitNames = new Map(
        withSubsections(sections).map(section => [section.id, pathName(section.id)]),
      );
      const nodeNames = new Map(
        withSubsections(sections).flatMap(section =>
          section.activities.map(node => [node.id, node.name] as const),
        ),
      );
      return describeRuleTree(
        unit.rule,
        id => unitNames.get(id) ?? nodeNames.get(id) ?? id,
        (key, params) => this.i18n.t(key, params),
        'unit',
      );
    }
    const required = new Set(unit.prerequisiteSectionIds ?? []);
    const names = withSubsections(sections)
      .filter(section => required.has(section.id))
      .map(section => pathName(section.id));
    return describeUnitRule(
      names,
      unit.prerequisiteMode ?? 'AND',
      unit.rule?.minXp,
      (key, params) => this.i18n.t(key, params),
    );
  });
}
