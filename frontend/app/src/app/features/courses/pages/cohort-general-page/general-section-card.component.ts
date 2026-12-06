import { NgTemplateOutlet } from '@angular/common';
import { CdkDragHandle } from '@angular/cdk/drag-drop';
import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  afterNextRender,
  computed,
  effect,
  inject,
  Injector,
  input,
  linkedSignal,
  output,
  signal,
  untracked,
  viewChild,
} from '@angular/core';

import {
  GenericBadge,
  GenericDisclosure,
  GenericDropdown,
  GenericIcon,
  GenericMenuItem,
  GenericStatusLabel,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import { VisionColorPipe } from '../../../../core/a11y/vision-color.pipe';
import { COURSES_HELP_TOPICS } from '../../help-topics';

import {
  DEFAULT_SECTION_SETTINGS,
  SectionBlockedBy,
  SectionResponse,
  VisibilityConfig,
  visibilityConfig,
} from '../../data-access/section.models';
import { NodeDraftStorage } from '../../../roadmap/data-access/node-draft/node-draft.storage';
import { contentActionItems as buildContentActionItems } from '../../ui/section-content-actions/section-content-actions';
import { RichContentComponent } from '../../ui/rich-content/rich-content.component';
import { SectionMarkdownComponent } from '../../ui/section-markdown/section-markdown.component';
import { RoadmapStore } from '../../../roadmap/data-access/roadmap/roadmap.store';
import { resourceCountOf } from '../../data-access/section-resource-counts';
import type { CourseContent } from '../../data-access/course-content.models';
import { RoadmapUnitSettingsComponent } from '../../../roadmap/embeds';
import { GeneralSubsectionCardComponent } from './general-subsection-card.component';
import { sectionBodyContent } from './section-body-content';
import { SectionResourcesContainerComponent } from './section-resources-container.component';

/** A menu action picked on a section or on one of its subsections. */
export interface SectionCardAction {
  readonly section: SectionResponse;
  readonly item: GenericMenuItem;
}

/**
 * One root section of the cohort overview, with its subsections.
 * The page owns the data and handles every action; the card only renders it and reports the
 * picked menu entry. It embeds the smart resources container, so it lives next to it in the page
 * folder instead of in `ui/`, which must not import from `pages/`.
 */
@Component({
  selector: 'app-general-section-card',
  standalone: true,
  imports: [
    CdkDragHandle,
    GenericBadge,
    GenericDisclosure,
    GenericDropdown,
    GenericIcon,
    GenericStatusLabel,
    NgTemplateOutlet,
    RichContentComponent,
    SectionMarkdownComponent,
    GeneralSubsectionCardComponent,
    RoadmapUnitSettingsComponent,
    SectionResourcesContainerComponent,
    TPipe,
    VisionColorPipe,
  ],
  templateUrl: './general-section-card.component.html',
  styleUrl: './general-section-card.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class GeneralSectionCardComponent {
  protected readonly help = COURSES_HELP_TOPICS;
  readonly section = input.required<SectionResponse>();
  /** Zero-based position among the root sections, shown as "01", "02"... */
  readonly position = input.required<number>();
  readonly subsections = input<readonly SectionResponse[]>([]);
  readonly subsectionsByParent = input<(parentId: string) => readonly SectionResponse[]>(() => []);
  readonly canWrite = input(false);
  readonly studentView = input(false);
  readonly roadmapOnly = input(false);
  /** The section or subsection whose completion request is in flight. */
  readonly completingSectionId = input<string | null>(null);
  /** Nodes identified by the backend as completion prerequisites. */
  readonly completionEligibleSectionIds = input<ReadonlySet<string>>(new Set<string>());
  /** Safe prerequisite references keyed by locked section id. */
  readonly blockedBy = input<Record<string, readonly SectionBlockedBy[]>>({});
  readonly blockedByMap = computed(
    () => new Map<string, readonly SectionBlockedBy[]>(Object.entries(this.blockedBy())),
  );
  /** Access summaries by section id; empty for roles that cannot see restrictions. */
  readonly restrictions = input<Record<string, readonly string[]>>({});
  /** Section being modified right now: its menu entries are disabled. */
  readonly mutatingId = input<string | null>(null);
  /** Indicates a drag & drop reorder interaction is actively taking place. */
  readonly isDragging = input(false);
  /** Published resources per section id, read once by the page; null while they load. */
  readonly resourceCounts = input<ReadonlyMap<string, number> | null>(null);
  /** Contents of every section read once by the page; see the resources container. */
  readonly contentsBySection = input<ReadonlyMap<string, readonly CourseContent[]> | null>();
  /** Opens or closes all root sections when the overview page requests a bulk action. */
  readonly bulkExpanded = input<boolean | null>(null);

  private pointerDownX = 0;
  private pointerDownY = 0;
  private pointerDownTime = 0;
  private wasDragged = false;

  /** A section other than the one the student is on: it shows no "current" mark. */
  readonly notCurrentForStudent = input(false);
  /** Emitted when an entry of a section (or subsection) menu is picked. */
  readonly action = output<SectionCardAction>();
  /** Student requested toggling the backend-persisted completion of this node. */
  readonly completionRequested = output<SectionResponse>();
  /** A material changed while the page supplies the contents: the page reads them again. */
  readonly contentsChanged = output<void>();
  /** Manual toggle overrides by section id: preserved when reordering or refreshing. */
  private readonly userOverrides = signal<Record<string, boolean>>({});

  /** Roadmap editor of the section; missing while the section stays collapsed. */
  private readonly resources = viewChild(SectionResourcesContainerComponent);
  private readonly injector = inject(Injector);
  /** Native disclosure element of the section. */
  private readonly disclosureRef = viewChild<ElementRef<HTMLDetailsElement>>('disclosure');
  /** Kit disclosure of the student view: it keeps its own open state. */
  private readonly studentDisclosure = viewChild(GenericDisclosure);
  constructor() {
    effect(() => {
      const state = this.bulkExpanded();
      if (state === null || state === undefined) return;
      untracked(() => {
        this.userOverrides.update(map => ({ ...map, [this.section().id]: state }));
        this.sectionExpanded.set(state);
      });
    });
  }

  /**
   * Courses section where a new reading waits for the teacher, back from uploading its resource.
   * Read once: the draft is taken as soon as the node editor of that section shows up.
   */
  private readonly waitingDraftSectionIds = inject(NodeDraftStorage).waitingSectionIds();

  /**
   * Whether this section, or one of its subsections at any depth, holds the waiting reading: it
   * opens on its own, since its node editor (which reopens the dialog) only exists while open.
   */
  private readonly holdsWaitingDraft = computed(() => {
    const waiting = this.waitingDraftSectionIds;
    if (waiting.length === 0) return false;
    const pending = [this.section().id];
    while (pending.length > 0) {
      const id = pending.pop()!;
      if (waiting.includes(id)) return true;
      pending.push(...this.subsectionsByParent()(id).map(child => child.id));
    }
    return false;
  });

  /** HTML or plain text body for the expanded section body. */
  readonly sectionContent = computed(() => sectionBodyContent(this.section()));

  /** Design the professor picked for the unit; the student sees the same one. */
  readonly displayStyle = computed(() => this.section().settings.presentation.displayStyle);

  /** Chosen color; null when the professor removed it (the default), so it stays neutral. */
  readonly accentColor = computed(() => {
    const color = this.section().settings.presentation.accentColor?.trim();
    return !color ||
      color.toLowerCase() === DEFAULT_SECTION_SETTINGS.presentation.accentColor.toLowerCase()
      ? null
      : color;
  });

  /** Starts as the professor configured it, the same for the professor and the students. */
  readonly sectionExpanded = linkedSignal({
    source: () => ({
      id: this.section().id,
      defaultExpanded:
        !this.section().settings.presentation.collapsible ||
        !this.section().settings.presentation.collapsedByDefault ||
        this.holdsWaitingDraft(),
      manual: this.userOverrides()[this.section().id],
    }),
    computation: source => {
      if (source.manual !== undefined) {
        return source.manual;
      }
      return source.defaultExpanded;
    },
  });

  isLocked(section: SectionResponse): boolean {
    return section.accessState === 'LOCKED';
  }

  private readonly store = inject(RoadmapStore, { optional: true });

  /** Number of active activities of a unit, shown in its summary row. */
  activityCount(section: SectionResponse): number {
    return section.activeActivityCount ?? 0;
  }

  /** What a student reads on the right of the row. */
  readonly studentStatus = computed<{ label: string; tone: 'success' | 'info' | 'neutral' } | null>(
    () => {
      this.i18n.lang();
      const section = this.section();
      if (section.isCompleted) {
        return { label: this.i18n.t('courses.studentOverview.sectionDone'), tone: 'success' };
      }
      if (this.isLocked(section)) return { label: this.lockedMessage(section), tone: 'neutral' };
      return this.notCurrentForStudent()
        ? null
        : { label: this.i18n.t('courses.studentOverview.sectionCurrent'), tone: 'info' };
    },
  );

  /** Descriptive stats list for the section (subsections, resources, challenges). */
  readonly statsList = computed<readonly string[]>(() => {
    this.i18n.lang();
    const stats: string[] = [];

    const subsectionsCount = this.subsections().length;
    if (subsectionsCount > 0) {
      stats.push(
        this.i18n.t(
          subsectionsCount === 1
            ? 'courses.sectionCard.subsectionsOne'
            : 'courses.sectionCard.subsectionsMany',
          { count: subsectionsCount },
        ),
      );
    }

    const unit = this.store?.unitOfCourseSection(this.section().title, this.section().id);
    // Published resources of Courses, the ones the section lists; null while they load.
    const readyResources = resourceCountOf(this.resourceCounts(), this.section().id);
    if (unit) {
      const theoryNodes = unit.activities.filter(a => a.type === 'theory');
      const linkedContentIds = new Set(theoryNodes.map(n => n.contentId).filter(Boolean));
      const materials = this.store?.materialChoicesOf(unit.id);
      const unlinkedMaterials =
        materials?.status === 'ready'
          ? materials.materials.filter(m => !linkedContentIds.has(m.contentId))
          : [];
      const resourcesCount = readyResources ?? theoryNodes.length + unlinkedMaterials.length;

      const challengesCount = unit.activities.filter(
        a =>
          a.type === 'theoretical-challenge' ||
          a.type === 'practical-challenge' ||
          a.type === 'boss',
      ).length;

      if (resourcesCount > 0) {
        stats.push(
          this.i18n.t(
            resourcesCount === 1
              ? 'courses.sectionCard.resourcesOne'
              : 'courses.sectionCard.resourcesMany',
            { count: resourcesCount },
          ),
        );
      }

      if (challengesCount > 0) {
        stats.push(
          this.i18n.t(
            challengesCount === 1
              ? 'courses.sectionCard.challengesOne'
              : 'courses.sectionCard.challengesMany',
            { count: challengesCount },
          ),
        );
      }
    } else if (readyResources) {
      // The backend activity count only holds Courses quizzes, which no screen lists any more.
      stats.push(
        this.i18n.t(
          readyResources === 1
            ? 'courses.sectionCard.resourcesOne'
            : 'courses.sectionCard.resourcesMany',
          { count: readyResources },
        ),
      );
    }

    return stats;
  });

  isCompletionPending(section: SectionResponse): boolean {
    return this.completingSectionId() === section.id;
  }

  canToggleCompletion(section: SectionResponse): boolean {
    return (
      !this.roadmapOnly() &&
      this.studentView() &&
      !this.isLocked(section) &&
      section.isCompletionPrerequisite === true &&
      this.completionEligibleSectionIds().has(section.id)
    );
  }

  completionLabel(section: SectionResponse): string {
    return this.i18n.t(
      section.isCompleted
        ? 'courses.sectionCard.completion.completed'
        : 'courses.sectionCard.completion.mark',
    );
  }

  completionDescription(section: SectionResponse): string {
    return this.isCompletionPending(section)
      ? this.i18n.t('courses.sectionCard.completion.updating')
      : '';
  }

  onSummaryPointerDown(event: PointerEvent): void {
    if (event.button !== 0) return;
    this.pointerDownX = event.clientX;
    this.pointerDownY = event.clientY;
    this.pointerDownTime = Date.now();
    this.wasDragged = false;
  }

  onSummaryPointerMove(event: PointerEvent): void {
    if (this.pointerDownTime > 0) {
      const dx = Math.abs(event.clientX - this.pointerDownX);
      const dy = Math.abs(event.clientY - this.pointerDownY);
      if (dx > 4 || dy > 4) {
        this.wasDragged = true;
      }
    }
  }

  onSummaryPointerUp(): void {
    // CDK emits pointerup before the browser's synthesized click. Keep the movement
    // flag until that click is handled, then clear the gesture state there.
    this.pointerDownTime = 0;
  }

  onSummaryClick(event: MouseEvent): void {
    const moved = this.wasDragged;
    const dragging = this.isDragging();

    this.pointerDownTime = 0;
    this.wasDragged = false;
    if (moved || dragging) {
      event.preventDefault();
      event.stopPropagation();
    }
  }

  setSectionExpanded(value: boolean | Event): void {
    const open =
      typeof value === 'boolean' ? value : (value.currentTarget as HTMLDetailsElement).open;
    const next = this.section().settings.presentation.collapsible ? open : true;
    this.userOverrides.update(map => ({ ...map, [this.section().id]: next }));
    this.sectionExpanded.set(next);
  }

  private readonly i18n = inject(I18nPort);

  restrictionsOf(section: SectionResponse): readonly string[] {
    return this.restrictions()[section.id] ?? [];
  }

  lockedMessage(section: SectionResponse): string {
    const prerequisites = this.blockedBy()[section.id] ?? section.blockedBy ?? [];
    if (prerequisites.length > 0) {
      return this.i18n.t('courses.sectionCard.lockedPrerequisites', {
        titles: prerequisites.map(prerequisite => prerequisite.title).join(', '),
      });
    }

    return this.restrictionsOf(section)[0] ?? this.i18n.t('courses.sectionCard.lockedUnavailable');
  }

  visibilityConfig(section: SectionResponse): VisibilityConfig {
    return visibilityConfig(section.isVisible);
  }

  contentActionItems(canAddSubsection: boolean): GenericMenuItem[] {
    this.i18n.lang();
    // The guided assistant is offered here: its floating button was removed (E-12).
    return buildContentActionItems(canAddSubsection, key => this.i18n.t(key), true);
  }

  /**
   * An entry of "+ Add content": a challenge or a resource opens the roadmap editor of the
   * section, right here; the rest is handled by the page.
   */
  onContentAction(
    section: SectionResponse,
    item: GenericMenuItem,
    resources: SectionResourcesContainerComponent,
  ): void {
    if (item.id === 'add-challenge') {
      resources.addChallenge();
      return;
    }
    // A resource opens the node dialog on a new reading; outside the roadmap, its resources page.
    if (item.id === 'add-resource') {
      if (resources.addContent() || this.roadmapOnly()) return;
    }
    // A unit of its own roadmap has no Courses section: the repository is the course's.
    if (item.id === 'add-repository' && this.roadmapOnly() && !section.linkedCourseSectionId) {
      resources.addRepository();
      return;
    }
    this.action.emit({ section, item });
  }

  /**
   * An entry of the section menu. Every entry is the page's business; the card only keeps the
   * resource shortcuts that need the roadmap editor of the section, and the unit rules, which the
   * roadmap of the section opens (the page has no case for them).
   */
  onSectionAction(section: SectionResponse, item: GenericMenuItem): void {
    if (item.id === 'unit-rules') {
      this.openUnitRules();
      return;
    }
    this.action.emit({ section, item });
  }

  /**
   * The rules open from the resources container, which only exists while the section is open and
   * drawn: a collapsed card opens first and asks once the container is there.
   */
  private openUnitRules(): void {
    const ask = (): void => this.resources()?.openUnitRules();
    if (this.resources()) {
      ask();
      return;
    }
    this.sectionExpanded.set(true);
    afterNextRender(ask, { injector: this.injector });
  }

  sectionActionItems(section: SectionResponse): GenericMenuItem[] {
    this.i18n.lang();
    const disabled = this.mutatingId() === section.id;
    if (this.roadmapOnly()) {
      return [
        { id: 'edit', label: this.i18n.t('courses.sectionCard.menu.edit'), disabled },
        { id: 'unit-rules', label: this.i18n.t('courses.sectionCard.menu.unitRules'), disabled },
        {
          id: 'visibility',
          label: this.i18n.t(
            section.isVisible ? 'courses.sectionCard.menu.hide' : 'courses.sectionCard.menu.show',
          ),
          disabled,
        },
        {
          id: 'delete',
          label: this.i18n.t('courses.sectionCard.menu.delete'),
          disabled,
          danger: true,
        },
      ];
    }
    return [
      { id: 'view', label: this.i18n.t('courses.sectionCard.menu.view'), disabled },
      { id: 'settings', label: this.i18n.t('courses.sectionCard.menu.settings'), disabled },
      {
        id: 'visibility',
        label: this.i18n.t(
          section.isVisible ? 'courses.sectionCard.menu.hide' : 'courses.sectionCard.menu.show',
        ),
        disabled,
      },
      {
        id: 'delete',
        label: this.i18n.t('courses.sectionCard.menu.delete'),
        disabled,
        danger: true,
      },
    ];
  }
}
