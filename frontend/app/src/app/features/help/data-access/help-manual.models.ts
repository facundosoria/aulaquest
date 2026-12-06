import { HelpStepImage } from '../../../core/ui/help-steps/help-steps.models';

/** Audience a manual is written for; the backend decides it from the session. */
export type HelpAudience = 'STUDENT' | 'PROFESSOR' | 'GESTOR' | 'ADMIN';

/** The five fixed blocks of a manual feature. */
export type HelpBlockType = 'LOGICA' | 'UBICACION' | 'PROCEDIMIENTO' | 'RESULTADO' | 'ERRORES';

/** Order the blocks are shown in; `UBICACION` is the location strip, not a section. */
export const HELP_SECTION_ORDER: readonly HelpBlockType[] = [
  'LOGICA',
  'PROCEDIMIENTO',
  'RESULTADO',
  'ERRORES',
];

export interface HelpManualInfo {
  readonly audience: HelpAudience;
  readonly version: number;
  readonly activatedAt: string;
}

export interface HelpFeatureSummary {
  /** Number in the manual ("12.3"): the id of the guide in `?article=`. */
  readonly number: string;
  readonly title: string;
  readonly purpose: string;
}

export interface HelpFeatureGroup {
  readonly number: number;
  readonly title: string;
  readonly features: readonly HelpFeatureSummary[];
}

/** `GET /help/features`. `manual` is null when the audience has no active manual (still a 200). */
export interface HelpFeatureIndex {
  readonly manual: HelpManualInfo | null;
  readonly groups: readonly HelpFeatureGroup[];
}

export interface HelpBlockItem {
  readonly label: string | null;
  readonly text: string;
  readonly children: readonly string[];
  readonly image?: HelpStepImage;
  readonly richText?: string;
}

export interface HelpFeatureBlock {
  readonly type: HelpBlockType;
  readonly label: string;
  readonly page: number;
  readonly items: readonly HelpBlockItem[];
}

/** `GET /help/features/{number}`. Every text is plain: render it by interpolation only. */
export interface HelpFeatureDetail extends HelpFeatureSummary {
  readonly group: { readonly number: number; readonly title: string };
  readonly manual: HelpManualInfo;
  readonly location: readonly string[];
  /**
   * App path of the screen the guide describes, relative to the organization ("/admin/alerts"), set by
   * the platform. Null when none is loaded; never trusted before `resolveHelpScreenPath`.
   */
  readonly route?: string | null;
  readonly blocks: readonly HelpFeatureBlock[];
  readonly references: readonly { readonly number: string; readonly title: string }[];
}
