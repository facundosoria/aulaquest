import {
  afterNextRender,
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  ElementRef,
  inject,
  Injector,
  input,
  signal,
  untracked,
  viewChild,
  ViewEncapsulation,
} from '@angular/core';
import { Router } from '@angular/router';

import {
  GenericButton,
  GenericButtonStyle,
  GenericCallout,
  GenericCard,
  GenericConfirmModal,
} from '@2026-p4-fe/ui';

import { FormSkeletonComponent } from '../../../../core/ui/form-skeleton/form-skeleton.component';
import { FormStepsSkeletonComponent } from '../../../../core/ui/form-skeleton/form-steps-skeleton.component';
import { I18nPort, TPipe } from '../../../../core/i18n';
import type { LeaveConfirmable } from '../../../../core/guards/unsaved-changes.guard';
import { PageComponent } from '../../../../core/layout/page/page.component';
import { ToastService } from '../../../../core/services/toast.service';
import { PermissionsService } from '../../../../core/services/permissions.service';
import { safeReturnUrl } from '../../../../core/utils/safe-return-url';
import { scrollPageToTop } from '../../../../core/utils/scroll-to-top';
import { RoadmapStore } from '../../../roadmap/data-access/roadmap/roadmap.store';
import {
  withSubsections,
  type RuleNode,
  type Section,
} from '../../../roadmap/data-access/roadmap/roadmap.models';
import type { Biome } from '../../../roadmap/data-access/roadmap/biomes';
import {
  prerequisiteOptionsOf,
  type PrerequisiteSection,
} from '../../../roadmap/domain/prerequisite-options';
import { ruleGroup, ruleLeaf } from '../../../roadmap/domain/rule-tree';
import { CohortContextFacade } from '../../data-access/cohort-context.facade';
import {
  courseCodeMessage,
  errorStatus,
  userErrorMessage,
} from '../../data-access/http-error.utils';
import { type CreateSectionRequest } from '../../data-access/section.models';
import { SectionsService } from '../../data-access/sections.service';
import {
  SectionFormModalComponent,
  type SectionFormValue,
} from '../../ui/section-form-modal/section-form-modal.component';
import { StickyActionsDirective } from '../../../../core/ui/sticky-actions/sticky-actions.directive';

/** Biome a unit has when none was chosen. */
const DEFAULT_BIOME: Biome = 'Forest';

/** Translated message per status; the backend text is never shown, it can carry technical ids. */
function requestErrorMessage(error: unknown, fallback: string, i18n: I18nPort): string {
  const specific = courseCodeMessage(error, i18n);
  if (specific) return specific;
  const status = errorStatus(error);
  if (status === 403) return i18n.t('courses.sectionErrors.forbidden');
  if (status === 404) return i18n.t('courses.sectionErrors.notFound');
  if (status === 409) return i18n.t('courses.sectionErrors.conflict');
  if (status === 428) return i18n.t('courses.sectionErrors.missingVersion');
  return userErrorMessage(error, i18n, i18n.t(fallback));
}

/** The same options with the given sections marked as blocked, at any depth. */
function blockContainers(
  sections: readonly PrerequisiteSection[],
  blocked: ReadonlySet<string>,
): readonly PrerequisiteSection[] {
  return sections.map(section => ({
    ...section,
    element: blocked.has(section.element.id)
      ? { ...section.element, blocked: true }
      : section.element,
    sections: blockContainers(section.sections, blocked),
  }));
}

/**
 * «Añadir a la sección → Subsección» as a page, like the challenge, content and repository pages:
 * the form the side sheet had (title, description, visibility and the prerequisites) is hosted
 * inline, its two tabs drawn as the steps beside the title. It creates the subsection with the same
 * two paths the course page used (the Courses section plus its roadmap unit, or only the roadmap
 * unit of a secondary roadmap) and goes back to the course.
 */
@Component({
  selector: 'app-subsection-create-page',
  imports: [
    FormSkeletonComponent,
    FormStepsSkeletonComponent,
    StickyActionsDirective,
    GenericButton,
    GenericButtonStyle,
    GenericCallout,
    GenericCard,
    GenericConfirmModal,
    PageComponent,
    SectionFormModalComponent,
    TPipe,
  ],
  templateUrl: './subsection-create-page.component.html',
  styleUrl: './subsection-create-page.component.css',
  // The step strip is projected into the page header: its rules are scoped by the host tag.
  encapsulation: ViewEncapsulation.None,
  host: {
    class: 'section-form-page',
    '(window:beforeunload)': 'onBeforeUnload($event)',
    'data-hide-course-header': '',
    'data-hide-course-nav': '',
  },
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class SubsectionCreatePageComponent implements LeaveConfirmable {
  private readonly router = inject(Router);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly injector = inject(Injector);
  private readonly i18n = inject(I18nPort);
  private readonly toast = inject(ToastService);
  private readonly sectionsService = inject(SectionsService);
  private readonly facade = inject(CohortContextFacade);
  readonly permissions = inject(PermissionsService);
  readonly store = inject(RoadmapStore);

  /** Route `:cohortId`. */
  readonly cohortId = input.required<string>();
  /** Route `:sectionId`: the section the subsection goes into (a roadmap unit in a secondary roadmap). */
  readonly sectionId = input<string>();
  readonly nodeUnitId = input<string>();
  readonly group = input<string>();
  readonly prerequisiteId = input<string>();
  readonly prerequisiteKind = input<'node' | 'section'>();
  /** Route data `kind`: `section` creates a top-level section with this same form. */
  readonly kind = input<'section' | 'subsection'>('subsection');
  readonly isSection = computed(() => this.kind() === 'section');
  readonly roadmapOnly = computed(() =>
    this.isSection()
      ? !!this.roadmapId()
      : !this.sectionId() || (!!this.roadmapId() && !this.nodeUnitId()),
  );
  readonly parentId = computed(() =>
    this.isSection() ? '' : (this.nodeUnitId() ?? this.sectionId() ?? ''),
  );
  /** Query `roadmapId`: the secondary roadmap the section belongs to; absent in the primary one. */
  readonly roadmapId = input<string>();
  /** Query `returnUrl`: the course page the teacher came from. */
  readonly returnUrl = input<string>();

  /** The form hosted by the page: it owns the fields, its tabs are this page's steps. */
  protected readonly form = viewChild(SectionFormModalComponent);

  readonly canWrite = computed(
    () =>
      this.facade.canWrite() ||
      (this.permissions.can('editRoadmap') &&
        !!this.facade.cohort() &&
        !this.facade.isLoading() &&
        !this.facade.error() &&
        !this.facade.isArchived()),
  );
  private readonly parentResource = this.sectionsService.getSectionById(() =>
    this.roadmapOnly() ? undefined : this.sectionId(),
  );

  readonly exitUrl = computed(
    () => safeReturnUrl(this.returnUrl() ?? null) ?? `/courses/${this.cohortId()}/general`,
  );
  /** The way back as an address with its query and its fragment, so the course opens where it was. */
  readonly backLink = computed(() => this.router.parseUrl(this.exitUrl()));

  /** Name of the section the subsection goes into, for the subtitle. */
  readonly parentName = computed(() =>
    this.roadmapOnly()
      ? (this.store.sectionById(this.parentId())?.name ?? '')
      : (this.parentResource.value()?.title ?? ''),
  );
  readonly loading = computed(
    () =>
      (this.store.roadmapStatus() !== 'ready' && this.store.roadmapStatus() !== 'error') ||
      (!this.roadmapOnly() && this.parentResource.isLoading()),
  );
  readonly parentMissing = computed(
    () => !this.isSection() && !this.loading() && !this.parentName(),
  );
  readonly createKey = computed(() =>
    this.isSection() ? 'courses.sectionForm.createSection' : 'courses.sectionForm.createSubsection',
  );
  /**
   * A section made from the roadmap map asks for what its unit shows there: the biome, and a name
   * the roadmap accepts (3 to 80). From the Courses views the form stays as it is.
   */
  readonly mapSection = computed(() => this.isSection() && this.isMapReturn());
  /** Subtitle under the title: the parent section, or what a new section does. */
  readonly subtitle = computed(() =>
    this.isSection() ? this.i18n.t('courses.sectionForm.subtitles.section') : this.parentName(),
  );

  /**
   * The section the subsection goes into and every one above it: a subsection cannot require a
   * section that contains it (it would not open without entering it), and the roadmap refuses it.
   */
  private readonly containerIds = computed(() => {
    const flat = withSubsections(this.store.sections());
    let id: string | undefined = this.roadmapOnly()
      ? this.parentId()
      : flat.find(unit => unit.courseSectionId === this.sectionId())?.id;
    const ids = new Set<string>();
    while (id && !ids.has(id)) {
      ids.add(id);
      id = flat.find(unit => unit.id === id)?.parentSectionId;
    }
    return ids;
  });

  private readonly offeredOptions = computed(() =>
    prerequisiteOptionsOf(this.store.sections(), this.store.connections(), ''),
  );

  /** Sections that can be required; the ones that contain the subsection are shown, never pickable. */
  readonly prerequisiteOptions = computed(() =>
    blockContainers(this.offeredOptions().sections, this.containerIds()),
  );

  /** What the picker offered as a single node (the rest are whole sections). */
  private readonly nodeIds = computed(
    () =>
      new Set(
        this.offeredOptions()
          .elements.filter(element => element.kind === 'node')
          .map(element => element.id),
      ),
  );

  readonly creating = signal(false);
  readonly errorMessage = signal('');
  readonly pendingNavigation = signal<{ url: string } | null>(null);
  /** The section already exists: it is never created twice, whatever happens afterwards. */
  private readonly created = signal(false);
  private leaveConfirmed = false;
  private prerequisitePrefilled = false;

  constructor() {
    effect(() => {
      const form = this.form();
      const id = this.prerequisiteId();
      if (form && id && !this.prerequisitePrefilled) {
        this.prerequisitePrefilled = true;
        untracked(() => form.prerequisiteIds.set([id]));
      }
    });
    // The shell scrolls inside, so a page opened from a long one would keep its scroll: the page
    // starts at its top, and again once it has loaded and grown.
    effect(() => {
      this.loading();
      untracked(() =>
        afterNextRender(() => scrollPageToTop(this.host.nativeElement), {
          injector: this.injector,
        }),
      );
    });
    // This route has its own store: open the course (and its secondary roadmap, if any).
    effect(() => {
      const cohortId = this.cohortId();
      const roadmapId = this.roadmapId();
      const group = this.group();
      untracked(() => {
        if (roadmapId) this.store.open(cohortId, roadmapId);
        else this.store.ensureOpen(cohortId);
        if (group) this.store.selectGroup(group);
      });
    });
  }

  /** Position of the step the form is on. */
  readonly activeIndex = computed(() => this.form()?.stepIndex() ?? 0);

  /**
   * Creates the subsection, then its prerequisites, then goes back to the course.
   *
   * The button stays disabled until the whole flow ends (the section, the roadmap sync and the
   * rule): releasing it when the request alone had finished let a second click create a second
   * section.
   */
  create(value: SectionFormValue): void {
    const cohortId = this.cohortId();
    if (!this.canWrite() || this.creating() || this.created()) return;
    this.creating.set(true);
    this.errorMessage.set('');
    const entity = this.i18n.t(
      this.isSection() ? 'courses.general.entity.section' : 'courses.general.entity.subsection',
    );

    if (this.roadmapOnly()) {
      // A secondary roadmap owns its units: the store creates it and shows the result itself.
      this.store.addSection(
        {
          name: value.title,
          description: value.description,
          xpThreshold: 0,
          ...(value.biome ? { biome: value.biome } : {}),
          ...(this.isSection() ? {} : { parentSectionId: this.parentId() }),
        },
        '__end',
        created => {
          this.created.set(true);
          this.savePrerequisites(created.id, value.prerequisiteIds, value.minXp, () =>
            this.leaveAfterCreate(created.id),
          );
        },
        () => this.creating.set(false),
      );
      return;
    }

    const payload: CreateSectionRequest = {
      title: value.title,
      description: value.description,
      isVisible: value.isVisible,
      ...(this.isSection() ? {} : { parentSectionId: this.sectionId()! }),
    };
    this.sectionsService.createSection(cohortId, payload).subscribe({
      next: section => {
        this.created.set(true);
        this.toast.success(
          this.i18n.t('courses.general.created', { entity, title: section.title }),
        );
        const ids = value.prerequisiteIds;
        const minXp = value.minXp;
        const hasRule = (ids?.length ?? 0) > 0 || minXp !== undefined;
        // A synced unit already has the default biome: only another one has to be saved.
        const biome = value.biome && value.biome !== DEFAULT_BIOME ? value.biome : undefined;
        const pending = hasRule || !!biome;
        if (!pending && !this.isMapReturn()) {
          this.leaveTo(this.exitUrl());
          return;
        }
        // The section belongs to the course first: the roadmap learns about it on this sync, and
        // only then can its biome and its rule be attached to its unit.
        this.store.syncSections({
          quiet: true,
          includeSecondary: true,
          onOk: () => {
            const unit = this.store.unitOfCourseSection(section.title, section.id);
            if (!unit) {
              if (pending) this.prerequisitesNotSaved(!!biome);
              else this.leaveTo(this.exitUrl());
              return;
            }
            this.saveBiome(unit, biome, () =>
              this.savePrerequisites(unit.id, ids, minXp, () => this.leaveAfterCreate(unit.id)),
            );
          },
          onError: () => {
            if (pending) this.prerequisitesNotSaved(!!biome);
            else this.leaveTo(this.exitUrl());
          },
        });
      },
      error: (error: unknown) => {
        // Nothing was created: the teacher can try again.
        this.creating.set(false);
        this.errorMessage.set(requestErrorMessage(error, 'courses.general.createError', this.i18n));
      },
    });
  }

  private isMapReturn(): boolean {
    return (
      this.router
        .parseUrl(this.exitUrl())
        .root.children['primary']?.segments.some(segment => segment.path === 'map') ?? false
    );
  }

  private leaveAfterCreate(unitId: string): void {
    const tree = this.router.parseUrl(this.exitUrl());
    if (this.isMapReturn()) tree.queryParams = { ...tree.queryParams, select: unitId };
    this.leaveTo(this.router.serializeUrl(tree));
  }

  /**
   * The subsection exists but its unit is not on the map yet, so its rule (and the biome, when
   * one was picked) could not be attached: say so and go back.
   */
  private prerequisitesNotSaved(withBiome = false): void {
    this.creating.set(false);
    this.toast.warning(
      this.i18n.t('courses.general.prerequisitesPendingTitle'),
      this.i18n.t(
        withBiome
          ? 'courses.general.mapFieldsPendingBody'
          : 'courses.general.prerequisitesPendingBody',
      ),
    );
    this.leaveTo(this.exitUrl());
  }

  /**
   * Courses has no biome: it belongs to the roadmap unit the sync just made. A refused save is
   * told by the store, and the rest of the flow still goes on.
   */
  private saveBiome(unit: Section, biome: Biome | undefined, done: () => void): void {
    if (!biome) {
      done();
      return;
    }
    this.store.editSection(
      unit.id,
      { name: unit.name, xpThreshold: unit.xpThreshold, biome },
      done,
      done,
    );
  }

  private savePrerequisites(
    unitId: string,
    prerequisiteIds: readonly string[] | undefined,
    minXp: number | undefined,
    done: () => void,
  ): void {
    const ids = prerequisiteIds ?? [];
    if (!ids.length && minXp === undefined) {
      done();
      return;
    }
    // A node of another section or a minimum XP cannot travel in the flat list of sections: save
    // the rule as a tree so typed leaves and minXp are preserved (same path as SectionEditPage).
    const nodes = this.nodeIds();
    const operands: RuleNode[] = ids.map(id =>
      nodes.has(id) ? { elementId: id, elementType: 'NODE' } : ruleLeaf(id),
    );
    const needsTree = minXp !== undefined || ids.some(id => nodes.has(id));
    const rule = needsTree ? ruleGroup('AND', operands, minXp) : undefined;
    // When the rule is refused the store already tells why: the page only goes back.
    this.store.saveUnitRules(
      unitId,
      { mode: 'AND', prerequisiteIds: [...ids], ...(rule ? { rule } : {}) },
      done,
      () => {
        this.creating.set(false);
        this.leaveTo(this.exitUrl());
      },
    );
  }

  /** Opens the step the teacher clicked in the strip beside the title. */
  goToStep(id: string): void {
    this.form()?.goToStep(id);
  }

  /** Cancel asks first when something was typed or picked. */
  cancel(): void {
    if (this.creating()) return;
    if (this.hasUnsavedWork()) {
      this.pendingNavigation.set({ url: this.exitUrl() });
      return;
    }
    this.leaveTo(this.exitUrl());
  }

  private hasUnsavedWork(): boolean {
    const form = this.form();
    if (!form || this.leaveConfirmed) return false;
    return (
      !!form.title().trim() ||
      !!form.description().trim() ||
      form.prerequisiteIds().length > 0 ||
      !!form.minXpText().trim() ||
      (form.showMapFields() && form.biome() !== DEFAULT_BIOME)
    );
  }

  private leaveTo(url: string): void {
    this.leaveConfirmed = true;
    void this.router.navigateByUrl(url).then(departed => {
      if (departed) return;
      this.leaveConfirmed = false;
      // The page stayed: the button comes back so the teacher can leave, but a section that
      // already exists is never created a second time.
      this.creating.set(false);
      if (this.created()) {
        this.toast.warning(this.i18n.t('courses.general.createdButNotReturned'));
      }
    });
  }

  /** Asked by the route guard: unsaved work holds the navigation and opens the confirmation. */
  canLeave(targetUrl: string): boolean {
    if (this.leaveConfirmed || !this.hasUnsavedWork()) return true;
    if (!this.pendingNavigation()) this.pendingNavigation.set({ url: targetUrl });
    return false;
  }

  confirmLeave(): void {
    const pending = this.pendingNavigation();
    this.pendingNavigation.set(null);
    if (pending) this.leaveTo(pending.url);
  }

  cancelLeave(): void {
    this.pendingNavigation.set(null);
  }

  onBeforeUnload(event: BeforeUnloadEvent): void {
    if (!this.hasUnsavedWork()) return;
    event.preventDefault();
    event.returnValue = '';
  }
}
