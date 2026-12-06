import type { GenericHelpStepSegment } from './steps-carousel.models';

// Internal helpers of the steps carousel and its viewer. Not part of the public API.

/**
 * Parses markdown `**bold**` inside a text string into an array of segments.
 */
export function parseHelpStepText(text: string): GenericHelpStepSegment[] {
  if (!text) return [];
  const segments: GenericHelpStepSegment[] = [];
  const regex = /\*\*(.+?)\*\*/g;
  let lastIndex = 0;
  let match: RegExpExecArray | null;
  while ((match = regex.exec(text)) !== null) {
    if (match.index > lastIndex) {
      segments.push({ text: text.slice(lastIndex, match.index), bold: false });
    }
    segments.push({ text: match[1], bold: true });
    lastIndex = regex.lastIndex;
  }
  if (lastIndex < text.length) {
    segments.push({ text: text.slice(lastIndex), bold: false });
  }
  return segments;
}

/** Resolves the text segments of a step: explicit `segments` win over inline `**bold**` markdown. */
export function resolveHelpStepSegments(step: {
  text: string;
  segments?: GenericHelpStepSegment[];
}): GenericHelpStepSegment[] {
  return step.segments?.length ? step.segments : parseHelpStepText(step.text);
}

/** Pre-resolved text of a step, ready to render without calling functions from a template. */
export interface GenericHelpStepText {
  /** Lead-in emphasised before the text. */
  bold?: string;
  /** Segments of the main text. */
  segments: GenericHelpStepSegment[];
  /** Segments of each detail bullet. */
  details: GenericHelpStepSegment[][];
}

/** Resolves the full text of a step (lead-in, segments and detail bullets) once. */
export function buildHelpStepText(step: {
  text: string;
  bold?: string;
  segments?: GenericHelpStepSegment[];
  details?: string[];
}): GenericHelpStepText {
  return {
    bold: step.bold,
    segments: resolveHelpStepSegments(step),
    details: (step.details ?? []).map(detail => parseHelpStepText(detail)),
  };
}

/** Whether highlight rings should be drawn over a capture. */
export function canShowHelpHighlights(
  image: { src?: string; status?: string } | undefined,
  failedImages: ReadonlySet<string>,
): boolean {
  if (!image) return false;
  if (image.status === 'unavailable' || image.status === 'error') return false;
  if (image.src && failedImages.has(image.src)) return false;
  return true;
}
