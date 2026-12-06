import { GENERIC_MASCOTS } from '@2026-p4-fe/ui';
import type { GenericMascotKind, GenericMascotMood } from '@2026-p4-fe/ui';

/** Mood of a mascot (idle, shy, happy, oops and the two LLM moods). It is drawn by the UI kit. */
export type MascotMood = GenericMascotMood;

/**
 * Mascots an organization can pick; `NONE` means it shows no mascot at all. The drawings, and so
 * the list of kinds, come from the UI kit.
 */
export type MascotKind = GenericMascotKind | 'NONE';

/** A mascot the selectors offer. `NONE` is not an option: the switch turns the mascot off. */
export interface MascotOption {
  kind: Exclude<MascotKind, 'NONE'>;
  /** i18n key of the name shown in the selector; optional, see `label`. */
  labelKey: string;
  /** Name the UI kit gives the mascot, shown while `labelKey` has no translation. */
  label: string;
}

/**
 * Catalog of the selectors: every mascot the UI kit can draw. A new mascot is added in the UI kit
 * only; its name can be translated later with a `mascot.kinds.<kind in lower case>` key.
 */
export const MASCOT_OPTIONS: readonly MascotOption[] = GENERIC_MASCOTS.map(option => ({
  kind: option.kind,
  labelKey: `mascot.kinds.${option.kind.toLowerCase()}`,
  label: option.label,
}));

/** Where the mascot of an organization is shown. */
export interface MascotSettings {
  mascot: MascotKind;
  onSignIn: boolean;
  forStudents: boolean;
  forStaff: boolean;
}

/** Everything off: what an organization starts with. */
export const MASCOT_SETTINGS_OFF: MascotSettings = {
  mascot: 'NONE',
  onSignIn: false,
  forStudents: false,
  forStaff: false,
};
