/**
 * Models of the professor's grading plan templates (`/grading-plan-templates`): a whole plan
 * document saved under a name, private to the professor and tied to one language.
 *
 * They are the camelCase view of the wire the case-converter interceptor maps to and from
 * snake_case, the same way the plan document itself travels.
 */
import { GradingPlanDocument } from './grading-plan.models';

/** Most templates a professor can have, across all languages. */
export const PLAN_TEMPLATE_MAX_COUNT = 50;

/** Longest name the backend accepts. */
export const PLAN_TEMPLATE_NAME_MAX_LENGTH = 100;

/** Prefix of the starting-point value that stands for a template (built-in levels have none). */
const TEMPLATE_KEY_PREFIX = 'template:';

/** A saved plan of the professor. */
export interface GradingPlanTemplate {
  readonly templateId: string;
  readonly name: string;
  readonly language: string;
  readonly document: GradingPlanDocument;
  readonly createdAt: string;
  readonly updatedAt: string;
}

/** Body of `POST` and `PUT /grading-plan-templates`. */
export interface GradingPlanTemplateRequest {
  readonly name: string;
  readonly document: GradingPlanDocument;
}

/** Value of the starting-point select for a template. */
export function planTemplateKey(templateId: string): string {
  return `${TEMPLATE_KEY_PREFIX}${templateId}`;
}

/** The template id a starting-point value stands for, or null when it is not a template. */
export function planTemplateIdOf(key: string): string | null {
  return key.startsWith(TEMPLATE_KEY_PREFIX) ? key.slice(TEMPLATE_KEY_PREFIX.length) : null;
}

/** Name as it is compared and sent: trimmed; two names are the same ignoring case. */
export function normalizedTemplateName(name: string): string {
  return name.trim();
}

/** Whether two template names collide (case-insensitive, as the backend compares them). */
export function sameTemplateName(first: string, second: string): boolean {
  return (
    normalizedTemplateName(first).toLowerCase() === normalizedTemplateName(second).toLowerCase()
  );
}
