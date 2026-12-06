import { I18nPort } from '../../../../core/i18n';
import type { Activity } from '../../data-access/roadmap/roadmap.models';
import { activitiesOf, prerequisiteModeOf } from '../../data-access/roadmap/roadmap.models';
import { combinedRuleOf, describeRuleTree } from '../../domain/rule-tree';
import {
  connectionsWithoutBoundary,
  prerequisitesOf,
  ruleElementNames,
} from '../../domain/unlock-rules';
import { RoadmapStore } from '../../data-access/roadmap/roadmap.store';
import { describeRule } from '../../ui/rules-wizard/rules-wizard.component';

export interface NodeRequirementsSummary {
  readonly isMandatory: boolean;
  readonly mandatoryLabel: string;
  readonly ruleText: string;
  readonly formatted: string;
}

/**
 * Returns the formatted obligatoriedad and requirements text for a roadmap node,
 * using the exact same phrasing as the editor view (HU-68, #581).
 */
export function nodeRequirementsOf(
  node: Activity,
  store: RoadmapStore,
  i18n: I18nPort,
): NodeRequirementsSummary {
  i18n.lang();
  const isMandatory = node.isMandatory ?? true;
  const mandatoryLabel = i18n.t(isMandatory ? 'courseBuilder.mandatory' : 'courseBuilder.optional');

  const combined = combinedRuleOf(node);
  let ruleText: string;
  if (combined) {
    const names = ruleElementNames(store.sections());
    ruleText = describeRuleTree(
      combined,
      id => names.get(id) ?? id,
      (key, params) => i18n.t(key, params),
    );
  } else {
    const required = new Set(
      prerequisitesOf(connectionsWithoutBoundary(store.sections(), store.connections()), node.id),
    );
    const names = activitiesOf(store.sections())
      .filter(activity => required.has(activity.id))
      .map(activity => activity.name);
    const rule = describeRule(names, prerequisiteModeOf(node));
    ruleText = i18n.t(rule.key, rule.params);
  }

  return {
    isMandatory,
    mandatoryLabel,
    ruleText,
    formatted: `${mandatoryLabel} · ${ruleText}`,
  };
}
