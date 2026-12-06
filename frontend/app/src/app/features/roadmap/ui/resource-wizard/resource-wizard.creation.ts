import { canBePrerequisite } from '../../domain/prerequisite-policy';
import { flatRule } from '../../domain/rule-tree';
import type { RuleGroup } from '../../data-access/roadmap/roadmap.models';
import {
  isEditableActivity,
  withSubsections,
  type Activity,
  type NewActivity,
  type Section,
} from '../../data-access/roadmap/roadmap.models';

import type { RequirementDraft, RequirementGroup } from './resource-wizard.state';

/**
 * The resource a new one follows in its unit: the last node of the unit that can be a prerequisite.
 * It is the same one the roadmap store chains a new node to when it is added at the end.
 */
export function previousPrerequisiteOf(unit: Section): Activity | undefined {
  return unit.activities.filter(isEditableActivity).filter(canBePrerequisite).at(-1);
}

/**
 * The unlock rule of the new node. «Seguir el orden» requires the previous resource of the unit
 * (the regla de prerrequisito de T10, sin cambios); «Nada» has no rule; «Recursos que elijo» requires
 * every resource picked.
 */
export function requirementRuleOf(
  requirement: RequirementDraft,
  previous: Activity | undefined,
): RuleGroup | undefined {
  if (requirement.kind === 'none') return undefined;
  if (requirement.kind === 'order') return previous ? flatRule('AND', [previous.id]) : undefined;
  return requirement.picked.length ? flatRule('AND', requirement.picked) : undefined;
}

/**
 * The resources a requirement can pick, unit by unit in the order of the roadmap. Only mandatory
 * readings and challenges can be a prerequisite; a unit after the one of the new resource is listed
 * too, with the reason it cannot be picked.
 */
export function requirementGroupsOf(
  sections: readonly Section[],
  unitId: string,
  laterReason: string,
): RequirementGroup[] {
  const units = withSubsections(sections);
  const targetIndex = units.findIndex(unit => unit.id === unitId);
  return units.flatMap((unit, index) => {
    const options = unit.activities
      .filter(isEditableActivity)
      .filter(canBePrerequisite)
      .map(activity => ({
        id: activity.id,
        title: activity.name,
        disabledReason: targetIndex >= 0 && index > targetIndex ? laterReason : null,
      }));
    return options.length ? [{ id: unit.id, unit: unit.name, options }] : [];
  });
}

/** The node the resource creates: a reading that reads its content, with its window of availability. */
export function readingNodeFor(input: {
  readonly title: string;
  /** Typed in the wizard; the course editor keeps it on the node too, not on the content. */
  readonly description: string;
  readonly contentId: string;
  readonly resourceUrl?: string;
  readonly window: { availableFrom?: string; availableUntil?: string };
}): NewActivity {
  const description = input.description.trim();
  return {
    name: input.title,
    type: 'theory',
    isMandatory: true,
    available: true,
    contentId: input.contentId,
    ...(description ? { description } : {}),
    ...(input.resourceUrl ? { resourceUrl: input.resourceUrl } : {}),
    ...input.window,
  };
}
