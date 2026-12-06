import { ArcadeTone } from '../types';

export type GenericCourseTone =
  'celeste' | 'rosa' | 'naranja' | 'verde' | 'violeta' | 'dorado' | 'magenta';

export interface GenericCourseBadge {
  label: string;
  tone?: ArcadeTone;
  /** `solid` is the pre-0.5.0 name of `soft`. */
  appearance?: 'soft' | 'outline' | 'solid';
}
