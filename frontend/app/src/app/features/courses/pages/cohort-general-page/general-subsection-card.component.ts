import {
  ChangeDetectionStrategy,
  Component,
  afterNextRender,
  computed,
  forwardRef,
  inject,
  Injector,
  input,
  linkedSignal,
  output,
  viewChild,
} from '@angular/core';

import {
  GenericBadge,
  GenericDisclosure,
  GenericDropdown,
  GenericIcon,
  GenericMenuItem,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import { VisionColorPipe } from '../../../../core/a11y/vision-color.pipe';
import {
  DEFAULT_SECTION_SETTINGS,
  SectionBlockedBy,
  SectionResponse,
  VisibilityConfig,
  visibilityConfig,
} from '../../data-access/section.models';
import { contentActionItems as buildContentActionItems } from '../../ui/section-content-actions/section-content-actions';
import { RichContentComponent } from '../../ui/rich-content/rich-content.component';
import { SectionMarkdownComponent } from '../../ui/section-markdown/section-markdown.component';
import { RoadmapStore } from '../../../roadmap/data-access/roadmap/roadmap.store';
import { resourceCountOf } from '../../data-access/section-resource-counts';
import { SectionCardAction } from './general-section-card.component';
import { SectionResourcesContainerComponent } from './section-resources-container.component';
import { sectionBodyContent } from './section-body-content';

/**
 * Recursive presentational component for a subsection at any depth (from level 2 up to 5).
 * It honours the same settings as a section: design, accent color, body format, collapsing and
 * what the header shows.
 * Emits action events upwards to the parent card and page.
 */
@Component({
  selector: 'app-general-subsection-card',
  standalone: true,
  imports: [
    GenericBadge,
    GenericDisclosure,
    GenericDropdown,
    GenericIcon,
    RichContentComponent,
    SectionMarkdownComponent,
    SectionResourcesContainerComponent,
    TPipe,
    VisionColorPipe,
    forwardRef(() => GeneralSubsectionCardComponent),
  ],
  templateUrl: './general-subsection-card.component.html',
  styleUrl: './general-subsection-card.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class GeneralSubsectionCardComponent {
  private readonly i18n = inject(I18nPort);
  private readonly store = inject(RoadmapStore, { optional: true });

  readonly subsection = input.required<SectionResponse>();
  readonly depth = input<number>(2);
  readonly roadmapOnly = input(false);
  readonly subsectionsByParent = input<(parentId: string) => readonly SectionResponse[]>(() => []);
  readonly canWrite = input(false);
  readonly studentView = input(false);
  readonly completingSectionId = input<string | null>(null);
  readonly blockedBy = input<ReadonlyMap<string, readonly SectionBlockedBy[]>>(new Map());
  readonly completionEligibleSectionIds = input<ReadonlySet<string>>(new Set());
  readonly restrictions = input<Record<string, readonly string[]>>({});
  readonly mutatingId = input<string | null>(null);
  /** Published resources per section id, read once by the page; null while they load. */
  readonly resourceCounts = input<ReadonlyMap<string, number> | null>(null);

  readonly action = output<SectionCardAction>();
  readonly completionRequested = output<SectionResponse>();
  private readonly resourcesContainer = viewChild(SectionResourcesContainerComponent);
  private readonly injector = inject(Injector);

  readonly presentation = computed(() => this.subsection().settings.presentation);
  /** Chosen color; null when the professor removed it (the default), so nothing is painted. */
  readonly accentColor = computed(() => {
    const color = this.presentation().accentColor?.trim();
    return !color ||
      color.toLowerCase() === DEFAULT_SECTION_SETTINGS.presentation.accentColor.toLowerCase()
      ? null
      : color;
  });
  readonly contentFormat = computed(() => this.subsection().settings.content.format.toUpperCase());
  readonly bodyContent = computed(() => sectionBodyContent(this.subsection()));

  /** Open unless it can be collapsed and starts collapsed. */
  private readonly expandedByDefault = computed(
    () => !this.presentation().collapsible || !this.presentation().collapsedByDefault,
  );
  /** Kept across reloads of the same data; only a changed setting resets the choice. */
  readonly expanded = linkedSignal(() => this.expandedByDefault());

  toggleExpanded(): void {
    this.expanded.update(open => !open);
  }

  setExpanded(open: boolean): void {
    this.expanded.set(open);
  }

  readonly childSubsections = computed(() => this.subsectionsByParent()(this.subsection().id));
  readonly canAddSubsection = computed(() => this.depth() < 5 && this.canWrite());

  /** Descriptive stats list for the subsection (child subsections, resources, challenges). */
  readonly statsList = computed<readonly string[]>(() => {
    this.i18n.lang();
    const stats: string[] = [];

    const subsectionsCount = this.childSubsections().length;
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

    const unit = this.store?.unitOfCourseSection(this.subsection().title, this.subsection().id);
    // Published resources of Courses, the ones the section lists; null while they load.
    const readyResources = resourceCountOf(this.resourceCounts(), this.subsection().id);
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

  isLocked(section: SectionResponse): boolean {
    if (!this.studentView()) return false;
    return (
      section.accessState === 'LOCKED' ||
      (this.blockedBy().get(section.id)?.length ?? 0) > 0 ||
      (section.blockedBy?.length ?? 0) > 0
    );
  }

  canToggleCompletion(section: SectionResponse): boolean {
    if (!this.studentView() || this.isLocked(section)) return false;
    return this.completionEligibleSectionIds().has(section.id);
  }

  isCompletionPending(section: SectionResponse): boolean {
    return this.completingSectionId() === section.id;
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

  restrictionsOf(section: SectionResponse): readonly string[] {
    return this.restrictions()[section.id] ?? [];
  }

  lockedMessage(section: SectionResponse): string {
    const prerequisites = this.blockedBy().get(section.id) ?? section.blockedBy ?? [];
    if (prerequisites.length > 0) {
      return this.i18n.t('courses.sectionCard.lockedPrerequisites', {
        titles: prerequisites.map(p => p.title).join(', '),
      });
    }
    return this.restrictionsOf(section)[0] ?? this.i18n.t('courses.sectionCard.lockedUnavailable');
  }

  visibilityConfig(section: SectionResponse): VisibilityConfig {
    return visibilityConfig(section.isVisible);
  }

  /**
   * The Courses sync turns a subsection into a zone of the roadmap (HU-58): it offers challenges
   * once that zone is there, the same as a section with its unit.
   */
  contentActionItems(canAddSubsection: boolean, hasUnit = true): GenericMenuItem[] {
    this.i18n.lang();
    return buildContentActionItems(canAddSubsection, key => this.i18n.t(key), hasUnit);
  }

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

  onSectionAction(section: SectionResponse, item: GenericMenuItem): void {
    if (item.id === 'unit-rules') {
      this.openUnitRules();
      return;
    }
    this.action.emit({ section, item });
  }

  /**
   * The rules open from the resources container, which only exists while the subsection is open
   * and drawn: a collapsed one opens first and asks once the container is there.
   */
  private openUnitRules(): void {
    const ask = (): void => this.resourcesContainer()?.openUnitRules();
    if (this.resourcesContainer()) {
      ask();
      return;
    }
    this.expanded.set(true);
    afterNextRender(ask, { injector: this.injector });
  }
}
