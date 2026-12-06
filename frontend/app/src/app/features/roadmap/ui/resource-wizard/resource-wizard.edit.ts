import { formatDate } from '@angular/common';
import type { GenericIconName } from '@2026-p4-fe/ui';

import type { I18nPort } from '../../../../core/i18n';
import { contentPreviewKindOf } from '../../../courses/data-access/content-preview';
import {
  indexingOf,
  teacherNoticeOf,
  type ContentIndexing,
  type TeacherIndexingNotice,
} from '../../../courses/data-access/course-content-indexing';
import type { CourseContent } from '../../../courses/data-access/course-content.models';
import { isHtmlPage } from '../../../courses/data-access/html-page';
import { contentIconName } from '../../../courses/ui/section-resource-list/section-resource-list.component';
import type { Activity, EditableActivity } from '../../data-access/roadmap/roadmap.models';
import { NODE_TYPE_LIST_ICON } from '../labels';

import {
  emptyAvailability,
  emptyRequirement,
  type AvailabilityDraft,
  type RequirementDraft,
  type ResourceDraft,
  type ResourceKind,
  type TextFormat,
  type WizardPanelRow,
} from './resource-wizard.state';

/**
 * What the editor of one resource starts from: the resource as Courses holds it and the reading node
 * that reads it, with the availability and the requirement the node has now. The parent builds it
 * from the list of the unit; the wizard never reads the store to show what was saved.
 */
export interface ResourceEditTarget {
  /** Row of the unit list the resource belongs to; the «Así queda» panel marks it. */
  readonly rowKey: string;
  /** Courses content of the resource. */
  readonly contentId: string;
  readonly kind: ResourceKind;
  readonly title: string;
  readonly description: string;
  /** Address of a link or a video; empty for the other kinds. */
  readonly url: string;
  /** Format of a text resource; ignored for the other kinds. */
  readonly textFormat: TextFormat;
  /** The reading node of the resource, or null when no node reads it yet. */
  readonly node: Activity | null;
  readonly availability: AvailabilityDraft;
  readonly requirement: RequirementDraft;
  /** Why the AI tutor could not use the material; the edit shows it so the replacement fixes it. */
  readonly indexingNotice?: TeacherIndexingNotice | null;
}

/** The draft the wizard shows in edit mode, once the text of a text resource is read. */
export interface ResourceEditSeed {
  readonly rowKey: string;
  /** The title the resource has in Courses: the hint says the map changes when it differs. */
  readonly originalTitle: string;
  readonly draft: ResourceDraft;
  readonly availability: AvailabilityDraft;
  readonly requirement: RequirementDraft;
}

/** The draft of a resource as it is in Courses, before the teacher changes anything. */
export function draftOfTarget(target: ResourceEditTarget, text = ''): ResourceDraft {
  const isText = target.kind === 'text';
  return {
    kind: target.kind,
    title: target.title,
    description: target.description,
    file: null,
    linkUrl: target.kind === 'link' ? target.url : '',
    videoUrl: target.kind === 'video' ? target.url : '',
    textFormat: target.textFormat,
    markdown: isText && target.textFormat === 'markdown' ? text : '',
    html: isText && target.textFormat === 'html' ? text : '',
    interactiveHtml: isText && target.textFormat === 'interactive' ? text : '',
  };
}

/** Availability of a node as the wizard shows it: the local days of its window. */
export function availabilityOfWindow(
  availableFrom: string | undefined,
  availableUntil: string | undefined,
): AvailabilityDraft {
  if (!availableFrom) return emptyAvailability();
  if (!availableUntil) return { kind: 'from', from: dayOfIso(availableFrom), to: '' };
  return { kind: 'range', from: dayOfIso(availableFrom), to: dayOfIso(availableUntil) };
}

/**
 * Requirement of a node as the wizard shows it, from the ids it requires now. Only those ids are
 * saved, not the option chosen, so a node that requires just the one before it reads as «seguir el
 * orden de la unidad»: the same requirement. That one is kept marked in the list of «Recursos que
 * elijo», so switching to it shows what the requirement is and not an empty choice.
 */
export function requirementOfIds(
  ids: readonly string[],
  previousId: string | undefined,
): RequirementDraft {
  if (ids.length === 0) return { kind: 'none', picked: [] };
  if (previousId && ids.length === 1 && ids[0] === previousId) {
    return { kind: 'order', picked: [previousId] };
  }
  return { kind: 'pick', picked: [...ids] };
}

/** Whether two availabilities mean the same window (dates count only for the kinds that use them). */
export function sameAvailability(left: AvailabilityDraft, right: AvailabilityDraft): boolean {
  if (left.kind !== right.kind) return false;
  if (left.kind === 'always') return true;
  if (left.from !== right.from) return false;
  return left.kind === 'from' || left.to === right.to;
}

/** Whether two requirements ask for the same resources (the ids only count for «Recursos que elijo»). */
export function sameRequirement(left: RequirementDraft, right: RequirementDraft): boolean {
  if (left.kind !== right.kind) return false;
  if (left.kind !== 'pick') return true;
  const a = [...left.picked].sort();
  const b = [...right.picked].sort();
  return a.length === b.length && a.every((id, index) => id === b[index]);
}

/** The reading node of the resource that comes right before `nodeId` in its unit, if any. */
export function previousNodeIn(
  activities: readonly Activity[],
  nodeId: string,
  canPrecede: (activity: Activity) => boolean,
): Activity | undefined {
  const index = activities.findIndex(activity => activity.id === nodeId);
  return activities.slice(0, Math.max(index, 0)).filter(canPrecede).at(-1);
}

/** Resource kind, text format, icon and indexing state derived from a Courses content item. */
export interface WizardContentDescriptor {
  readonly kind: 'FILE' | 'LINK' | 'VIDEO';
  readonly richContentFormat?: TextFormat;
  readonly icon: GenericIconName;
  readonly indexing?: ContentIndexing;
}

/** Input shared by the simple view and the graph editor to build a {@link ResourceEditTarget}. */
export interface BuildResourceEditTargetInput {
  readonly rowKey: string;
  readonly contentId: string;
  readonly title: string;
  readonly kind: 'FILE' | 'LINK' | 'VIDEO';
  readonly url: string | null | undefined;
  readonly richContentFormat?: TextFormat;
  readonly indexing?: ContentIndexing;
  readonly node: Activity | null;
  readonly unitActivities: readonly Activity[];
  readonly prerequisiteIds: readonly string[];
  readonly canPrecede: (activity: Activity) => boolean;
}

/** Input shared by the simple view and the graph editor to build a «Así queda» panel row. */
export interface WizardPanelRowInput {
  readonly id: string;
  readonly title: string;
  readonly icon: GenericIconName;
  readonly availableFrom?: string;
  readonly availableUntil?: string;
  /** Prerequisite display names, or `null` when a complex rule handles prerequisites instead. */
  readonly prerequisiteNames: readonly string[] | null;
  readonly i18n: I18nPort;
}

/** The kind the resource wizard edits a resource as: a text, a link, a video or a file. */
export function wizardKindOf(resource: {
  readonly kind: 'FILE' | 'LINK' | 'VIDEO';
  readonly richContentFormat?: TextFormat;
}): ResourceKind {
  if (resource.richContentFormat) return 'text';
  if (resource.kind === 'LINK') return 'link';
  return resource.kind === 'VIDEO' ? 'video' : 'file';
}

/** Derives wizard kind metadata, icon and AI-indexing state from a Courses {@link CourseContent}. */
export function wizardContentDescriptorOf(content: CourseContent): WizardContentDescriptor {
  const richContentFormat: TextFormat | undefined =
    content.type === 'HTML_INTERACTIVE'
      ? 'interactive'
      : isHtmlPage(content)
        ? 'html'
        : contentPreviewKindOf(content) === 'markdown'
          ? 'markdown'
          : undefined;
  const kind: 'FILE' | 'LINK' | 'VIDEO' =
    content.type === 'VIDEO_EXTERNAL' ? 'VIDEO' : content.type === 'LINK' ? 'LINK' : 'FILE';
  const icon: GenericIconName = richContentFormat
    ? 'book'
    : content.type === 'FILE'
      ? 'pdf'
      : contentIconName(content);
  const indexing = indexingOf(content);
  return {
    kind,
    ...(richContentFormat ? { richContentFormat } : {}),
    icon,
    ...(indexing ? { indexing } : {}),
  };
}

/** Icon shown in the unit list and «Así queda» panel for a node (or its linked resource). */
export function wizardNodeIconOf(
  node: EditableActivity,
  resourceIcon?: GenericIconName,
): GenericIconName {
  if (resourceIcon) return resourceIcon;
  return node.livesPolicy === 'RECOVERY' ? 'heart' : NODE_TYPE_LIST_ICON[node.type];
}

/** Builds the {@link ResourceEditTarget} the wizard needs to open in edit mode. */
export function buildResourceEditTarget(input: BuildResourceEditTargetInput): ResourceEditTarget {
  const previous = input.node
    ? previousNodeIn(input.unitActivities, input.node.id, input.canPrecede)
    : undefined;
  return {
    rowKey: input.rowKey,
    contentId: input.contentId,
    kind: wizardKindOf({ kind: input.kind, richContentFormat: input.richContentFormat }),
    title: input.title,
    // The description and the text are read from Courses when the wizard opens.
    description: '',
    url: input.url ?? '',
    textFormat: input.richContentFormat ?? 'markdown',
    node: input.node,
    availability: input.node
      ? availabilityOfWindow(input.node.availableFrom, input.node.availableUntil)
      : emptyAvailability(),
    requirement: input.node
      ? requirementOfIds(input.prerequisiteIds, previous?.id)
      : emptyRequirement(),
    indexingNotice: teacherNoticeOf(input.indexing, { kind: input.kind }),
  };
}

/** Availability summary shown in unit lists and the wizard preview: always, from, until, or range. */
export function wizardAvailabilityText(
  i18n: I18nPort,
  availableFrom?: string,
  availableUntil?: string,
): string {
  const fmt = (value: string): string => formatDate(value, 'dd/MM/yyyy', i18n.locale());
  if (availableFrom && availableUntil) {
    return i18n.t('roadmapNodes.availability.range', {
      from: fmt(availableFrom),
      to: fmt(availableUntil),
    });
  }
  if (availableFrom) return i18n.t('roadmapNodes.availability.from', { date: fmt(availableFrom) });
  if (availableUntil)
    return i18n.t('roadmapNodes.availability.until', { date: fmt(availableUntil) });
  return i18n.t('roadmapNodes.availability.always');
}

/** Requirement summary shown in unit lists and the wizard preview; null when a rule handles it. */
export function wizardRequirementText(
  i18n: I18nPort,
  prerequisiteNames: readonly string[] | null,
): string | null {
  if (prerequisiteNames === null) return null;
  if (prerequisiteNames.length === 0) return i18n.t('roadmapNodes.requirement.none');
  if (prerequisiteNames.length === 1) {
    return i18n.t('roadmapNodes.requirement.after', { name: prerequisiteNames[0] });
  }
  return i18n.t('roadmapNodes.requirement.afterMany', { count: prerequisiteNames.length });
}

/** Builds a row for the resource wizard's «Así queda» preview panel. */
export function wizardPanelRowOf(input: WizardPanelRowInput): WizardPanelRow {
  return {
    id: input.id,
    title: input.title,
    icon: input.icon,
    availability: wizardAvailabilityText(input.i18n, input.availableFrom, input.availableUntil),
    requirement: wizardRequirementText(input.i18n, input.prerequisiteNames),
  };
}

/** Local day (`yyyy-mm-dd`) of an ISO instant, as the date fields read it. */
function dayOfIso(iso: string): string {
  const date = new Date(iso);
  const pad = (value: number): string => String(value).padStart(2, '0');
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())}`;
}
