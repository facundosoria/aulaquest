export interface HelpStepZone {
  readonly x: number;
  readonly y: number;
  readonly width: number;
  readonly height: number;
}

export interface HelpStepImage {
  readonly id: string;
  readonly alt: string;
  readonly width: number;
  readonly height: number;
  readonly zones: readonly HelpStepZone[];
}

export interface HelpStep {
  readonly kind: 'LOCATION' | 'STEP';
  readonly number: number;
  readonly text: string;
  readonly details?: readonly string[];
  readonly image?: HelpStepImage;
}

export interface HelpGuide {
  readonly featureNumber: string;
  readonly title: string;
  readonly purpose?: string;
  readonly stepCount: number;
  readonly location: readonly string[];
  readonly route?: string;
  readonly note?: string;
  readonly steps: readonly HelpStep[];
  readonly suggestions: readonly { readonly label: string; readonly message: string }[];
}

/** Margin the thumbnail keeps around the highlighted zones, in % of the screenshot. */
export const THUMBNAIL_MARGIN = 10;

/**
 * Visible area of a screenshot, in % of it: the bounding box of its zones plus `THUMBNAIL_MARGIN`,
 * or the whole screenshot when it has no zones or `full` is set.
 */
export function thumbnailCrop(image: HelpStepImage, full = false): HelpStepZone {
  if (full || !image.zones.length) return { x: 0, y: 0, width: 100, height: 100 };
  const left = Math.max(0, Math.min(...image.zones.map(zone => zone.x)) - THUMBNAIL_MARGIN);
  const top = Math.max(0, Math.min(...image.zones.map(zone => zone.y)) - THUMBNAIL_MARGIN);
  const right = Math.min(
    100,
    Math.max(...image.zones.map(zone => zone.x + zone.width)) + THUMBNAIL_MARGIN,
  );
  const bottom = Math.min(
    100,
    Math.max(...image.zones.map(zone => zone.y + zone.height)) + THUMBNAIL_MARGIN,
  );
  return { x: left, y: top, width: right - left, height: bottom - top };
}
