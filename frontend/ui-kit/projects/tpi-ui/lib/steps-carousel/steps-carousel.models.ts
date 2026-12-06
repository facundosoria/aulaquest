/**
 * Ring drawn around a highlighted zone of a step capture.
 *
 * All values are percentages (`0`–`100`) of the image's own width and height, so the ring keeps
 * its place when the capture is scaled.
 */
export interface GenericHelpHighlight {
  /** Distance from the left edge of the image, in percent. */
  x: number;
  /** Distance from the top edge of the image, in percent. */
  y: number;
  /** Width of the highlighted area, in percent. */
  width: number;
  /** Height of the highlighted area, in percent. */
  height: number;
}

/** Capture shown next to a help step, with the zones to ring. */
export interface GenericHelpStepImage {
  /** Image URL. Optional when using custom template/slot rendering or image ID. */
  src?: string;
  /** Text alternative of the capture. */
  alt: string;
  /** Unique ID or reference of the capture (e.g. for authenticated loading). */
  id?: string;
  /** Status of the capture image when managed by the consumer. */
  status?: 'loading' | 'ready' | 'error' | 'unavailable';
  /** Zones to outline on top of the capture. */
  highlights?: GenericHelpHighlight[];
}

/** Segment of step text, with optional bold emphasis. */
export interface GenericHelpStepSegment {
  /** Text content of the segment. */
  text: string;
  /** Whether this segment is rendered with `<strong>`. */
  bold?: boolean;
}

/** Suggestion shown on the done panel. */
export interface GenericHelpSuggestion {
  /** Visible label displayed on the suggestion chip button. */
  label: string;
  /** Assistant message associated with the suggestion. */
  message: string;
}

/** Context provided to a custom step image template. */
export interface GenericHelpImageContext {
  /** Implicit image data. */
  $implicit: GenericHelpStepImage;
  /** The step capture image data. */
  image: GenericHelpStepImage;
  /** The step being displayed. */
  step: GenericHelpStep;
  /** Index of the step. */
  index: number;
}

/** One step of a {@link GenericHelpGuide}. */
export interface GenericHelpStep {
  /** Explanation of what to do in this step. May contain inline `**bold**` markdown syntax. */
  text: string;
  /** Lead-in emphasised before `text`, e.g. the name of the control. */
  bold?: string;
  /** Pre-parsed text segments with bold flags, alternative to inline `**bold**`. */
  segments?: GenericHelpStepSegment[];
  /** Additional list of detail bullet points displayed under the step text. */
  details?: string[];
  /** Optional capture of the screen, with the zones to highlight. */
  image?: GenericHelpStepImage;
}

/**
 * Step-by-step guide for a Help chat or Help Center card.
 *
 * `locationSteps` are presented before `steps`: first where to go, then what to do. Both lists
 * share the same sequence and the same progress counter.
 */
export interface GenericHelpGuide {
  /** Card heading. */
  title: string;
  /** Short explanation of what the guide is for. */
  purpose?: string;
  /** Trail of screens leading to the one shown, e.g. `['Cursos', 'Programación IV']`. */
  breadcrumbs?: string[];
  /** Orientation steps shown before the task steps. */
  locationSteps?: GenericHelpStep[];
  /** Task steps. */
  steps: GenericHelpStep[];
  /** Closing note shown under the step navigation. */
  note?: string;
  /** Follow-up searches offered on the final done panel. */
  suggestions?: (string | GenericHelpSuggestion)[];
  /** Screen this guide belongs to, emitted when the user asks to open it. */
  screen?: string;
}
