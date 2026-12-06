import { ApiError } from '../../../core/models/problem-details.model';

/** Basic fields of the challenge form that can show an engine refusal next to them. */
export type ChallengeFormField =
  'title' | 'description' | 'type' | 'difficulty' | 'retries' | 'approvalThreshold' | 'dueDate';

/** Form field behind each wire name the engine reports in `violations[].field`. */
const WIRE_FIELDS = new Map<string, ChallengeFormField>([
  ['title', 'title'],
  ['description', 'description'],
  ['type', 'type'],
  ['difficulty', 'difficulty'],
  ['retries', 'retries'],
  ['approval_threshold', 'approvalThreshold'],
  ['due_date', 'dueDate'],
]);

/** What a `validation-failed` answer refused, split by where the form can show it. */
export interface ChallengeRefusal {
  /** Basic fields the engine named, in its order. */
  fields: ChallengeFormField[];
  /** A value of the advanced settings (`settings.*`) was refused. */
  settings: boolean;
  /** Settings fields the engine named, camelCase and without the `settings.` prefix. */
  settingsFields: string[];
  /** Something the form cannot point at was refused, e.g. the request as a whole. */
  other: boolean;
}

/**
 * Reads the `violations` of an engine `validation-failed` problem; any other failure gives null.
 * The engine names fields by their snake_case wire name, e.g. `due_date` or `settings.max_score`.
 */
export function challengeRefusal(error: unknown): ChallengeRefusal | null {
  if (!(error instanceof ApiError) || error.slug !== 'validation-failed') {
    return null;
  }
  const violations: unknown = Reflect.get(error.problem, 'violations');
  const refusal: ChallengeRefusal = {
    fields: [],
    settings: false,
    settingsFields: [],
    other: false,
  };
  for (const violation of Array.isArray(violations) ? (violations as unknown[]) : []) {
    const wire: unknown =
      violation && typeof violation === 'object' ? Reflect.get(violation, 'field') : undefined;
    const field = typeof wire === 'string' ? WIRE_FIELDS.get(wire) : undefined;
    if (field) {
      if (!refusal.fields.includes(field)) {
        refusal.fields.push(field);
      }
    } else if (typeof wire === 'string' && /^settings\b/.test(wire)) {
      refusal.settings = true;
      const setting = settingsField(wire);
      if (setting && !refusal.settingsFields.includes(setting)) {
        refusal.settingsFields.push(setting);
      }
    } else {
      refusal.other = true;
    }
  }
  if (!refusal.fields.length && !refusal.settings) {
    refusal.other = true;
  }
  return refusal;
}

/** `settings.items_allowed` (or `settings.itemsAllowed`) as the settings field `itemsAllowed`. */
function settingsField(wire: string): string | undefined {
  const name = wire.replace(/^settings\.?/, '');
  return name
    ? name.replace(/_([a-z])/g, (_match, letter: string) => letter.toUpperCase())
    : undefined;
}

/**
 * Dictionary keys that explain a refusal in the form's error callout. Empty when the form cannot
 * point at what failed, so the caller keeps its general message.
 */
export function refusalMessageKeys(refusal: ChallengeRefusal | null): string[] {
  return [
    ...(refusal?.fields.length ? ['challengeForm.refused.fields'] : []),
    ...(refusal?.settings ? ['challengeForm.refused.settings'] : []),
  ];
}

/** Values the engine refused, by field: a field shows the refusal while it still holds its value. */
export type RefusedValues = Partial<Record<ChallengeFormField, string>>;

/** Keeps the value each refused field had when the form was sent. */
export function refusedValues(
  refusal: ChallengeRefusal | null,
  sent: Partial<Record<ChallengeFormField, string>>,
): RefusedValues {
  return Object.fromEntries((refusal?.fields ?? []).map(field => [field, sent[field]]));
}
