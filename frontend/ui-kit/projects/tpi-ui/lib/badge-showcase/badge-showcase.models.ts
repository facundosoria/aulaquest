import { GenericIconName } from '../icon/icon-names';
import { InsigniaKind } from '../insignia-icon/insignia-art';

/** An achievement badge (insignia) as shown in `generic-badge-showcase`. */
export interface GenericAchievementBadge {
  /** Unique id, used for tracking and in `badgeClick`. */
  id: string;
  /** Badge name, e.g. "Sección perfecta". */
  label: string;
  /**
   * Custom image art (e.g. a rendered medallion). When set it replaces the pixel art in the art
   * slot; `art` stays the fallback when it is empty.
   */
  imageUrl?: string;
  /** Alternative text of `imageUrl`. Empty or missing means the image is decorative. */
  imageAlt?: string;
  /** Pixel art drawn by `generic-insignia-icon`. */
  art?: InsigniaKind;
  /** @deprecated Use `art`. Used only as a fallback when `art` is not set: draws a line icon. */
  iconName?: GenericIconName;
  /** Base colour of the art; defaults to the primary accent. */
  color?: string;
  /** Whether the student already earned it; locked badges render greyed out. */
  earned: boolean;
  /** Criterion shown under the name. */
  description?: string;
}
