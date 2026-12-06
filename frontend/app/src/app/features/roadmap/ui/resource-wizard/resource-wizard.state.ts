import { type Signal, type WritableSignal, computed, signal } from '@angular/core';
import { Marked } from 'marked';

import type { GenericIconName } from '@2026-p4-fe/ui';

import { cleanRichHtml } from '../../../../core/ui/html-sanitize/html-sanitize';
import { validateContentFile } from '../../../courses/data-access/course-content.models';
import { parseYouTubeUrl } from '../../../courses/data-access/youtube-url';
import {
  NODE_DESCRIPTION_MAX_LENGTH,
  NODE_NAME_MAX_LENGTH,
  NODE_NAME_MIN_LENGTH,
  NODE_RESOURCE_URL_MAX_LENGTH,
} from '../../domain/node-limits';

/** The four kinds of resource the wizard can add. */
export type ResourceKind = 'file' | 'link' | 'video' | 'text';

/** Text resources are written as Markdown, static HTML, or sandboxed interactive HTML. */
export type TextFormat = 'markdown' | 'html' | 'interactive';

/** The three steps of the stepper, numbered as the boceto shows them. */
export type WizardStep = 1 | 2 | 3;

export const RESOURCE_KINDS: readonly ResourceKind[] = ['file', 'link', 'video', 'text'];

/**
 * Everything typed for one resource. Each kind keeps its own state, so switching kind never
 * erases what was written for another one.
 */
export interface ResourceDraft {
  readonly kind: ResourceKind | null;
  readonly title: string;
  readonly description: string;
  readonly file: File | null;
  readonly linkUrl: string;
  readonly videoUrl: string;
  readonly textFormat: TextFormat;
  readonly markdown: string;
  readonly html: string;
  readonly interactiveHtml?: string;
}

export function emptyResourceDraft(): ResourceDraft {
  return {
    kind: null,
    title: '',
    description: '',
    file: null,
    linkUrl: '',
    videoUrl: '',
    textFormat: 'markdown',
    markdown: '',
    html: '',
    interactiveHtml: '',
  };
}

/**
 * A field that stops the content step. `missing` = empty, `invalid` = written but wrong, `length` =
 * written but outside the length the roadmap accepts, `duplicate` = a title already used in the unit
 * or by another resource of the batch (the roadmap refuses two nodes with the same name in a unit).
 */
export interface ContentIssue {
  readonly field: 'kind' | 'title' | 'description' | 'file' | 'link' | 'video' | 'text';
  readonly reason: 'missing' | 'invalid' | 'length' | 'duplicate';
}

/**
 * A title as the roadmap compares names: without the outer spaces and ignoring case. `toLowerCase`
 * and not `toLocaleLowerCase`, so the comparison does not depend on the browser's language.
 */
export function comparableTitle(title: string): string {
  return title.trim().toLowerCase();
}

/** The draft fields a roadmap refusal can point to; changing one of them clears that refusal. */
const SERVER_FIELD_KEYS: readonly (keyof ResourceDraft)[] = [
  'title',
  'description',
  'linkUrl',
  'videoUrl',
];

/** The roadmap's text without its final full stop, so a template can add its own without «..». */
export function withoutFinalStop(text: string): string {
  return text.trim().replace(/\.+$/, '');
}

/** The roadmap's text as one sentence: exactly one full stop at the end. */
export function withFinalStop(text: string): string {
  return `${withoutFinalStop(text)}.`;
}

/** The lengths the wizard checks before the roadmap refuses the node (`GraphValidation`). */
export const RESOURCE_TITLE_MIN_LENGTH = NODE_NAME_MIN_LENGTH;
export const RESOURCE_TITLE_MAX_LENGTH = NODE_NAME_MAX_LENGTH;
export const RESOURCE_DESCRIPTION_MAX_LENGTH = NODE_DESCRIPTION_MAX_LENGTH;
export const RESOURCE_URL_MAX_LENGTH = NODE_RESOURCE_URL_MAX_LENGTH;

/**
 * A field the roadmap refused when the resource was added. It is shown on step 1 in red, with the
 * roadmap's text, until the teacher changes that field.
 */
export interface ServerFieldError {
  readonly field: 'title' | 'description' | 'link' | 'video';
  readonly message: string;
}

/** When the resource is visible: always, from a day on, or between two days (`yyyy-mm-dd`). */
export type AvailabilityKind = 'always' | 'from' | 'range';

export interface AvailabilityDraft {
  readonly kind: AvailabilityKind;
  readonly from: string;
  readonly to: string;
}

export function emptyAvailability(): AvailabilityDraft {
  return { kind: 'always', from: '', to: '' };
}

/** What the resource requires: the previous resource of the unit, nothing, or the ones picked. */
export type RequirementKind = 'order' | 'none' | 'pick';

export interface RequirementDraft {
  readonly kind: RequirementKind;
  /** Ids of the resources picked (roadmap activities), only read for `pick`. */
  readonly picked: readonly string[];
}

export function emptyRequirement(): RequirementDraft {
  return { kind: 'order', picked: [] };
}

export type AvailabilityIssue = 'from-missing' | 'range-missing' | 'range-order';
export type RequirementIssue = 'pick-empty';

/** A row of the unit as the panel «Así queda» shows it, read from the unit list. */
export interface WizardPanelRow {
  readonly id: string;
  readonly title: string;
  readonly icon: GenericIconName;
  readonly availability: string;
  readonly requirement: string | null;
}

/** Id of the row of a content that no node reads yet, in the unit list and in the panel. */
export function resourceRowKey(contentId: string): string {
  return `resource:${contentId}`;
}

/** One resource that the requirement can pick. A later one comes with the reason it cannot. */
export interface RequirementOption {
  readonly id: string;
  readonly title: string;
  readonly disabledReason: string | null;
}

export interface RequirementGroup {
  readonly id: string;
  readonly unit: string;
  readonly options: readonly RequirementOption[];
}

/** What the wizard hands over when the three steps are valid. */
export interface WizardSubmission {
  readonly draft: ResourceDraft;
  readonly availability: AvailabilityDraft;
  readonly requirement: RequirementDraft;
}

const NOCOOKIE_EMBED_HOST = 'www.youtube-nocookie.com';
const NOCOOKIE_EMBED_PATH = /^\/embed\/[A-Za-z0-9_-]{11}$/;

/** Only http and https addresses are valid links for a resource. */
export function isValidLinkUrl(raw: string): boolean {
  const value = raw.trim();
  if (!value) return false;
  try {
    const url = new URL(value);
    return url.protocol === 'http:' || url.protocol === 'https:';
  } catch {
    return false;
  }
}

/**
 * Player address of a YouTube video: `youtube-nocookie.com/embed/<id>`, with the start time when
 * the link has one. Accepts watch?v=, youtu.be/, shorts/ and embed/ links. Null for anything else.
 */
export function youTubeEmbedUrl(raw: string): string | null {
  const parsed = parseYouTubeUrl(raw);
  if (parsed.kind !== 'video') return null;
  const start = parsed.startSeconds ? `?start=${parsed.startSeconds}` : '';
  return `https://${NOCOOKIE_EMBED_HOST}/embed/${parsed.videoId}${start}`;
}

/**
 * True only for a youtube-nocookie embed address. The component marks a URL as trusted for the
 * iframe only when this holds, so nothing else can reach `bypassSecurityTrustResourceUrl`.
 */
export function isYouTubeNoCookieEmbed(url: string | null): boolean {
  if (!url) return false;
  try {
    const parsed = new URL(url);
    return (
      parsed.protocol === 'https:' &&
      parsed.hostname === NOCOOKIE_EMBED_HOST &&
      NOCOOKIE_EMBED_PATH.test(parsed.pathname)
    );
  } catch {
    return false;
  }
}

/**
 * The issues that stop the content step, in the order the form shows them.
 * @param draft what the resource holds
 * @param keepsFile the resource already has its file in Courses (an edit that does not replace it),
 * so a draft without a file is complete
 * @returns what is missing or wrong, empty when the step holds
 */
export function contentIssues(draft: ResourceDraft, keepsFile = false): readonly ContentIssue[] {
  const issues: ContentIssue[] = [];
  const title = draft.title.trim();
  if (!draft.kind) issues.push({ field: 'kind', reason: 'missing' });
  if (!title) issues.push({ field: 'title', reason: 'missing' });
  else if (title.length < RESOURCE_TITLE_MIN_LENGTH || title.length > RESOURCE_TITLE_MAX_LENGTH) {
    issues.push({ field: 'title', reason: 'length' });
  }
  if (draft.description.trim().length > RESOURCE_DESCRIPTION_MAX_LENGTH) {
    issues.push({ field: 'description', reason: 'length' });
  }
  switch (draft.kind) {
    case 'file':
      if (!draft.file) {
        if (!keepsFile) issues.push({ field: 'file', reason: 'missing' });
      } else if (validateContentFile(draft.file)) issues.push({ field: 'file', reason: 'invalid' });
      break;
    case 'link':
      if (!draft.linkUrl.trim()) issues.push({ field: 'link', reason: 'missing' });
      else if (draft.linkUrl.trim().length > RESOURCE_URL_MAX_LENGTH) {
        issues.push({ field: 'link', reason: 'length' });
      } else if (!isValidLinkUrl(draft.linkUrl)) issues.push({ field: 'link', reason: 'invalid' });
      break;
    case 'video':
      if (!draft.videoUrl.trim()) issues.push({ field: 'video', reason: 'missing' });
      else if (draft.videoUrl.trim().length > RESOURCE_URL_MAX_LENGTH) {
        issues.push({ field: 'video', reason: 'length' });
      } else if (!youTubeEmbedUrl(draft.videoUrl)) {
        issues.push({ field: 'video', reason: 'invalid' });
      }
      break;
    case 'text':
      if (!textSourceOf(draft, draft.textFormat).trim()) {
        issues.push({ field: 'text', reason: 'missing' });
      }
      break;
    default:
      break;
  }
  return issues;
}

export function isContentValid(draft: ResourceDraft): boolean {
  return contentIssues(draft).length === 0;
}

/**
 * The first thing wrong with the availability, or null. Dates are `yyyy-mm-dd`, so they compare as
 * text. The end day may be the start day, as in the boceto, but never an earlier one.
 */
export function availabilityIssue(availability: AvailabilityDraft): AvailabilityIssue | null {
  if (availability.kind === 'from' && !availability.from) return 'from-missing';
  if (availability.kind === 'range') {
    if (!availability.from || !availability.to) return 'range-missing';
    if (availability.to < availability.from) return 'range-order';
  }
  return null;
}

export function requirementIssue(requirement: RequirementDraft): RequirementIssue | null {
  return requirement.kind === 'pick' && requirement.picked.length === 0 ? 'pick-empty' : null;
}

/**
 * The window the node is saved with: the first day from its start of day, the last one until its
 * end of day. Empty when the availability has no date to keep.
 */
export function availabilityWindow(availability: AvailabilityDraft): {
  availableFrom?: string;
  availableUntil?: string;
} {
  if (availabilityIssue(availability)) return {};
  if (availability.kind === 'from') return { availableFrom: startOfDayIso(availability.from) };
  if (availability.kind === 'range') {
    return {
      availableFrom: startOfDayIso(availability.from),
      availableUntil: endOfDayIso(availability.to),
    };
  }
  return {};
}

function startOfDayIso(day: string): string {
  const [year, month, date] = day.split('-').map(Number);
  return new Date(year, month - 1, date, 0, 0, 0, 0).toISOString();
}

function endOfDayIso(day: string): string {
  const [year, month, date] = day.split('-').map(Number);
  return new Date(year, month - 1, date, 23, 59, 59, 999).toISOString();
}

/** A day of the form fields in the boceto's style: `20/11/2026`. */
export function dayText(day: string): string {
  return day ? day.split('-').reverse().join('/') : '';
}

type Translate = (key: string, params?: Record<string, string | number>) => string;

/** The availability in words, with the keys of the unit list: «Sin límite de tiempo», «Desde el …», «Del … al …». */
export function availabilityLabel(availability: AvailabilityDraft, t: Translate): string {
  if (availability.kind === 'always') return t('roadmapNodes.availability.always');
  if (availability.kind === 'from') {
    return availability.from
      ? t('roadmapNodes.availability.from', { date: dayText(availability.from) })
      : t('resourceWizard.availability.noDate');
  }
  if (!availability.from || !availability.to) return t('resourceWizard.availability.noDate');
  return t('roadmapNodes.availability.range', {
    from: dayText(availability.from),
    to: dayText(availability.to),
  });
}

/**
 * The requirement in words for the panel: the previous resource of the unit when it follows the
 * order, otherwise the picked ones («Después de «X»» or how many there are).
 */
export function requirementLabel(
  requirement: RequirementDraft,
  previous: { title: string } | null,
  titleOf: (id: string) => string,
  t: Translate,
): string {
  if (requirement.kind === 'none') return t('roadmapNodes.requirement.none');
  if (requirement.kind === 'order') {
    return previous
      ? t('roadmapNodes.requirement.after', { name: previous.title })
      : t('roadmapNodes.requirement.none');
  }
  if (requirement.picked.length === 0) return t('resourceWizard.requirements.pending');
  if (requirement.picked.length === 1) {
    return t('roadmapNodes.requirement.after', { name: titleOf(requirement.picked[0]) });
  }
  return t('resourceWizard.requirements.afterMany', { count: requirement.picked.length });
}

export function textSourceOf(draft: ResourceDraft, format: TextFormat): string {
  return format === 'markdown'
    ? draft.markdown
    : format === 'interactive'
      ? (draft.interactiveHtml ?? '')
      : draft.html;
}

/** Markdown to HTML, as the editor of the course does it. Output is sanitized before any preview. */
export function markdownToHtml(markdown: string): string {
  return new Marked().parse(markdown, { async: false });
}

/** What a student would see for a text resource: sanitized, never raw author markup. */
export function textPreviewHtml(source: string, format: TextFormat): string {
  if (!source.trim()) return '';
  const html = format === 'markdown' ? markdownToHtml(source) : source;
  return cleanRichHtml(html);
}

/** Format of an imported text file, from its extension; null when it is not .md or .html. */
export function importFormatOf(fileName: string): TextFormat | null {
  if (/\.(md|markdown)$/i.test(fileName)) return 'markdown';
  if (/\.html?$/i.test(fileName)) return 'html';
  return null;
}

/**
 * Size in the boceto's style: «512 B», «860 KB» or «1,5 MB» (decimal comma). Under a kilobyte it
 * says the bytes, so a small file does not read as «0 KB».
 */
export function formatFileSize(bytes: number): string {
  if (bytes >= 1048576) return `${(bytes / 1048576).toFixed(1).replace('.', ',')} MB`;
  if (bytes < 1024) return `${bytes} B`;
  return `${Math.round(bytes / 1024)} KB`;
}

/** A replacement of the text the teacher already wrote, waiting for confirmation. */
export interface PendingReplace {
  readonly label: 'import' | 'convert';
  readonly apply: () => void;
}

/** The signals a resource of a batch is built with: the common steps and its own settings. */
export interface SharedWizardSignals {
  readonly availability: WritableSignal<AvailabilityDraft>;
  readonly requirement: WritableSignal<RequirementDraft>;
  readonly step: WritableSignal<WizardStep>;
  readonly reached: WritableSignal<WizardStep>;
  readonly contentErrorsShown: WritableSignal<boolean>;
  readonly availabilityErrorsShown: WritableSignal<boolean>;
  readonly requirementErrorsShown: WritableSignal<boolean>;
  /** True when every resource of the batch has valid content. */
  readonly contentValid: Signal<boolean>;
}

/**
 * Signal state of the wizard. It holds one resource with its availability and requirement. A step
 * only moves forward when it is valid; going back is always allowed.
 */
export class ResourceWizardState {
  readonly draft = signal<ResourceDraft>(emptyResourceDraft());
  readonly availability: WritableSignal<AvailabilityDraft>;
  readonly requirement: WritableSignal<RequirementDraft>;
  readonly step: WritableSignal<WizardStep>;
  readonly reached: WritableSignal<WizardStep>;
  /** Errors of a step are shown only after the first attempt to leave it. */
  readonly contentErrorsShown: WritableSignal<boolean>;
  readonly availabilityErrorsShown: WritableSignal<boolean>;
  readonly requirementErrorsShown: WritableSignal<boolean>;
  readonly pendingReplace = signal<PendingReplace | null>(null);
  /** The field the roadmap refused on the last try; cleared when the teacher changes that content. */
  readonly serverError = signal<ServerFieldError | null>(null);

  /** The content issues, plus a repeated title when the batch says the title is already taken. */
  readonly issues = computed<readonly ContentIssue[]>(() => {
    const issues = contentIssues(this.draft(), this.keepsFile());
    if (issues.some(issue => issue.field === 'title') || !this.titleTaken()) return issues;
    const duplicate: ContentIssue = { field: 'title', reason: 'duplicate' };
    const index = issues.findIndex(issue => issue.field !== 'kind');
    return index < 0
      ? [...issues, duplicate]
      : [...issues.slice(0, index), duplicate, ...issues.slice(index)];
  });
  /** Whether the content step holds: this resource's own, or every resource of a batch. */
  readonly contentValid: Signal<boolean>;
  /** Edit mode: the file is already in Courses, so the draft needs no new one to be complete. */
  readonly keepsFile = signal(false);
  readonly availabilityProblem = computed(() => availabilityIssue(this.availability()));
  readonly requirementProblem = computed(() => requirementIssue(this.requirement()));
  readonly embedUrl = computed(() => youTubeEmbedUrl(this.draft().videoUrl));
  readonly leftoverKinds = computed<readonly ResourceKind[]>(() => {
    const draft = this.draft();
    return RESOURCE_KINDS.filter(kind => kind !== draft.kind && hasWrittenFor(draft, kind));
  });

  /**
   * A resource of a batch gets the steps of the batch and its own availability and requirement
   * (`shared`), so moving between steps is the batch's. Alone, it keeps its own.
   */
  /**
   * @param titleTaken Whether the title is used by another resource of the unit or of the batch; a
   * lone resource has no unit to compare with, so its title is never taken.
   */
  constructor(
    shared?: SharedWizardSignals,
    private readonly titleTaken: () => boolean = () => false,
  ) {
    this.availability = shared?.availability ?? signal<AvailabilityDraft>(emptyAvailability());
    this.requirement = shared?.requirement ?? signal<RequirementDraft>(emptyRequirement());
    this.step = shared?.step ?? signal<WizardStep>(1);
    this.reached = shared?.reached ?? signal<WizardStep>(1);
    this.contentErrorsShown = shared?.contentErrorsShown ?? signal(false);
    this.availabilityErrorsShown = shared?.availabilityErrorsShown ?? signal(false);
    this.requirementErrorsShown = shared?.requirementErrorsShown ?? signal(false);
    this.contentValid = shared?.contentValid ?? computed(() => this.issues().length === 0);
  }

  /** Changes the kind; what was written for the other kinds stays in the draft. */
  pickKind(kind: ResourceKind): void {
    this.patch({ kind });
  }

  patch(changes: Partial<ResourceDraft>): void {
    this.draft.update(draft => ({ ...draft, ...changes }));
    if (this.serverError() && SERVER_FIELD_KEYS.some(key => key in changes)) {
      this.serverError.set(null);
    }
  }

  /** Changes the availability; the dates typed stay when the kind changes. */
  setAvailability(changes: Partial<AvailabilityDraft>): void {
    this.availability.update(current => ({ ...current, ...changes }));
  }

  setRequirementKind(kind: RequirementKind): void {
    this.requirement.update(current => ({ ...current, kind }));
  }

  /** Marks or unmarks one resource of the «Recursos que elijo» list. */
  togglePicked(id: string, picked: boolean): void {
    this.requirement.update(current => ({
      ...current,
      picked: picked
        ? [...current.picked.filter(item => item !== id), id]
        : current.picked.filter(item => item !== id),
    }));
  }

  /** Whether a step holds what it needs to be left behind. */
  stepValid(step: WizardStep): boolean {
    if (step === 1) return this.contentValid();
    if (step === 2) return this.availabilityProblem() === null;
    return this.requirementProblem() === null;
  }

  /** The first step that is not valid, in order; null when all three are. */
  firstInvalidStep(): WizardStep | null {
    for (const step of [1, 2, 3] as const) {
      if (!this.stepValid(step)) return step;
    }
    return null;
  }

  /** Shows the errors of a step, after the first try to leave it. */
  showErrors(step: WizardStep): void {
    if (step === 1) this.contentErrorsShown.set(true);
    else if (step === 2) this.availabilityErrorsShown.set(true);
    else this.requirementErrorsShown.set(true);
  }

  /**
   * Moves to a step. Going forward checks every step on the way: the first one that is not valid
   * keeps the user there (or on it) and shows its errors.
   */
  goTo(target: WizardStep): boolean {
    const current = this.step();
    if (target > current) {
      for (let step = current; step < target; step++) {
        const wizardStep = step;
        if (!this.stepValid(wizardStep)) {
          this.showErrors(wizardStep);
          if (wizardStep !== current) this.step.set(wizardStep);
          return false;
        }
      }
    }
    if (target > current && target > this.reached()) {
      this.reached.set(target);
    }
    this.step.set(target);
    return true;
  }

  next(): boolean {
    const step = this.step();
    if (step >= 3) return false;
    return this.goTo((step + 1) as WizardStep);
  }

  back(): void {
    const step = this.step();
    if (step > 1) this.step.set((step - 1) as WizardStep);
  }

  /**
   * The final confirmation: the submission when every step is valid. Otherwise the first step that
   * is not valid is shown with its errors, and null is returned.
   */
  submission(): WizardSubmission | null {
    const invalid = this.firstInvalidStep();
    if (invalid) {
      this.goTo(invalid);
      this.showErrors(invalid);
      return null;
    }
    return {
      draft: this.draft(),
      availability: this.availability(),
      requirement: this.requirement(),
    };
  }

  /**
   * Puts an imported or converted text in place. When the same format already has text, the change
   * waits as a pending replacement, so nothing the teacher wrote disappears without confirmation.
   */
  replaceText(
    format: TextFormat,
    text: string,
    label: PendingReplace['label'],
  ): 'applied' | 'confirm' {
    const current = textSourceOf(this.draft(), format);
    const apply = (): void => {
      this.pendingReplace.set(null);
      this.patch(
        format === 'markdown'
          ? { markdown: text, textFormat: 'markdown' }
          : format === 'interactive'
            ? { interactiveHtml: text, textFormat: 'interactive' }
            : { html: text, textFormat: 'html' },
      );
    };
    if (current.trim() && current !== text) {
      this.pendingReplace.set({ label, apply });
      return 'confirm';
    }
    apply();
    return 'applied';
  }

  /** Converts the Markdown into the HTML buffer, asking first when the HTML already has text. */
  convertToHtml(): 'applied' | 'confirm' {
    return this.replaceText('html', markdownToHtml(this.draft().markdown), 'convert');
  }

  cancelReplace(): void {
    this.pendingReplace.set(null);
  }
}

function hasWrittenFor(draft: ResourceDraft, kind: ResourceKind): boolean {
  switch (kind) {
    case 'file':
      return !!draft.file;
    case 'link':
      return !!draft.linkUrl.trim();
    case 'video':
      return !!draft.videoUrl.trim();
    case 'text':
      return !!(draft.markdown.trim() || draft.html.trim() || draft.interactiveHtml?.trim());
  }
}
