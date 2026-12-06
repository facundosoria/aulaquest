import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  ElementRef,
  inject,
  input,
  signal,
  untracked,
  viewChild,
  ViewEncapsulation,
} from '@angular/core';
import { Router } from '@angular/router';

import { GenericCallout, GenericConfirmModal } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../core/i18n';
import type { LeaveConfirmable } from '../../../../core/guards/unsaved-changes.guard';
import { PageComponent } from '../../../../core/layout/page/page.component';
import { FormSkeletonComponent } from '../../../../core/ui/form-skeleton/form-skeleton.component';
import { elementFitHeight } from '../../../../core/ui/window-fit/window-fit';
import { PermissionsService } from '../../../../core/services/permissions.service';
import { safeReturnUrl } from '../../../../core/utils/safe-return-url';
import { CohortContextFacade } from '../../../courses/data-access/cohort-context.facade';
import { withSubsections } from '../../data-access/roadmap/roadmap.models';
import { RoadmapStore } from '../../data-access/roadmap/roadmap.store';
import { ResourceWizardHandoffService } from '../../ui/resource-wizard/resource-wizard-handoff.service';
import { ResourceWizardHostComponent } from '../../ui/resource-wizard/resource-wizard-host.component';
import { ResourceWizardStepsComponent } from '../../ui/resource-wizard/resource-wizard-steps.component';
import type { ResourceEditTarget } from '../../ui/resource-wizard/resource-wizard.edit';
import type { WizardPanelRow } from '../../ui/resource-wizard/resource-wizard.state';

/**
 * «Añadir a la sección → Actividad o recurso» as a page, like the ones for a challenge or a reading:
 * it keeps the shell (the rail, the breadcrumb, the way back to the course) and holds the wizard
 * that adds one or many resources to a unit. It comes back to the section the teacher was in.
 */
@Component({
  selector: 'app-resource-wizard-page',
  imports: [
    FormSkeletonComponent,
    GenericCallout,
    GenericConfirmModal,
    PageComponent,
    ResourceWizardHostComponent,
    ResourceWizardStepsComponent,
    TPipe,
  ],
  templateUrl: './resource-wizard-page.component.html',
  styleUrl: './resource-wizard-page.component.css',
  // The strip of steps sits in the header of app-page: its rules are scoped by the host tag.
  encapsulation: ViewEncapsulation.None,
  host: {
    '(window:beforeunload)': 'onBeforeUnload($event)',
    // One task in the whole window: the course header and tabs step aside and the page fits it.
    'data-hide-course-header': '',
    'data-hide-course-nav': '',
    'data-fit-viewport': '',
  },
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ResourceWizardPageComponent implements LeaveConfirmable {
  private readonly router = inject(Router);
  private readonly facade = inject(CohortContextFacade);
  private readonly permissions = inject(PermissionsService);
  readonly store = inject(RoadmapStore);
  /** What the section handed over when it sent the teacher here; taken once, at the start. */
  private readonly handoff = inject(ResourceWizardHandoffService).take();

  /** Route `:cohortId`. */
  readonly cohortId = input.required<string>();
  /** Route `:sectionId`: the Courses section; absent for a unit that exists only in its roadmap. */
  readonly sectionId = input<string>();
  /** Query `nodeUnitId`: the roadmap unit the resources go into. */
  readonly nodeUnitId = input<string>();
  readonly roadmapId = input<string>();
  readonly group = input<string>();
  /** Query `returnUrl`: the course page the teacher came from. */
  readonly returnUrl = input<string>();

  /**
   * The rows of the unit as its list shows them, sent along in the navigation so the panel «Así
   * queda» can draw them. Without them (the page opened by its address) the panel starts empty.
   */
  readonly unitRows: readonly WizardPanelRow[] = this.rowsFromNavigation();
  /** The resource to change, sent along in the navigation by «Editar»; null adds new ones. */
  readonly edit: ResourceEditTarget | null = this.editFromNavigation();

  private readonly wizard = viewChild(ResourceWizardHostComponent);
  /** The wizard inside the host, whose steps this page draws beside its title. */
  protected readonly wizardView = computed(() => this.wizard()?.wizard());
  /** The block that holds the wizard: it takes the height the window leaves under the page header. */
  private readonly body = viewChild<ElementRef<HTMLElement>>('body');
  protected readonly fitHeight = elementFitHeight(() => this.body());

  /** Where the teacher tried to go and was held: the confirmation to leave is open for it. */
  readonly pendingNavigation = signal<{ url: string } | null>(null);
  private leaveConfirmed = false;
  /** The unit is looked up in Courses once: a section that has none is not in the course. */
  private syncTried = false;

  /** The unit the resources go into: the one the page was sent with, or the one of the section. */
  readonly unit = computed(() => {
    const id = this.nodeUnitId();
    const byId = id ? this.store.sectionById(id) : undefined;
    if (byId) return byId;
    const courseSectionId = this.sectionId();
    return courseSectionId
      ? withSubsections(this.store.sections()).find(
          unit => unit.courseSectionId === courseSectionId,
        )
      : undefined;
  });
  readonly loading = computed(
    () =>
      (this.store.roadmapStatus() !== 'ready' && this.store.roadmapStatus() !== 'error') ||
      this.store.sectionSync().status === 'syncing',
  );
  readonly unitMissing = computed(() => !this.loading() && !this.unit());
  readonly canWrite = computed(
    () =>
      this.facade.canWrite() ||
      (this.permissions.can('editRoadmap') &&
        !!this.facade.cohort() &&
        !this.facade.isLoading() &&
        !this.facade.error() &&
        !this.facade.isArchived()),
  );
  /** Courses section the files and pages are published in; empty for a unit of its own roadmap. */
  readonly courseSectionId = computed(() => this.sectionId() ?? this.unit()?.courseSectionId ?? '');

  readonly exitUrl = computed(
    () => safeReturnUrl(this.returnUrl() ?? null) ?? `/courses/${this.cohortId()}/general`,
  );
  /** The way back as an address with its query and its fragment, so the course opens where it was. */
  readonly backLink = computed(() => this.router.parseUrl(this.exitUrl()));

  constructor() {
    // This route has its own store: open the course, then read what its unit needs.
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
    // A subsection created a moment ago has no unit yet: Courses is synced once to bring it in.
    effect(() => {
      if (this.store.roadmapStatus() !== 'ready' || this.unit() || this.syncTried) return;
      this.syncTried = true;
      untracked(() => this.store.syncSections({ quiet: true }));
    });
  }

  /** Every resource was added: back to the section, which reads its list again on arrival. */
  onFinished(): void {
    this.leaveTo(this.exitUrl());
  }

  /** The wizard closed without adding anything, or after discarding what it had put in Courses. */
  onClosed(): void {
    this.leaveTo(this.exitUrl());
  }

  /**
   * «Eliminar recurso» of the edit: the section is where the removal is confirmed (it also asks
   * about the nodes that require the resource), so the page goes back there asking for it.
   */
  onDeleteRequested(): void {
    const key = this.edit?.rowKey;
    this.leaveConfirmed = true;
    void this.router
      .navigateByUrl(this.exitUrl(), { state: key ? { removeRowKey: key } : undefined })
      .then(departed => {
        if (!departed) this.leaveConfirmed = false;
      });
  }

  /** Asked by the route guard: unsaved work holds the navigation and opens the confirmation. */
  canLeave(targetUrl: string): boolean {
    if (this.leaveConfirmed || !this.wizard()?.hasUnsavedWork()) return true;
    if (!this.pendingNavigation()) this.pendingNavigation.set({ url: targetUrl });
    return false;
  }

  /** The teacher confirmed: what the wizard put in Courses is removed, then the page leaves. */
  confirmLeave(): void {
    const pending = this.pendingNavigation();
    this.pendingNavigation.set(null);
    const wizard = this.wizard();
    if (!pending) return;
    if (!wizard) {
      this.leaveTo(pending.url);
      return;
    }
    wizard.discardWork().subscribe(() => this.leaveTo(pending.url));
  }

  cancelLeave(): void {
    this.pendingNavigation.set(null);
  }

  onBeforeUnload(event: BeforeUnloadEvent): void {
    if (this.leaveConfirmed || !this.wizard()?.hasUnsavedWork()) return;
    event.preventDefault();
    event.returnValue = '';
  }

  private leaveTo(url: string): void {
    this.leaveConfirmed = true;
    void this.router.navigateByUrl(url).then(departed => {
      if (!departed) this.leaveConfirmed = false;
    });
  }

  /** What the section sent in the navigation: it is also in the history, so a reload keeps it. */
  private navigationState(): { unitRows?: unknown; edit?: unknown } | null {
    const state: unknown = this.router.getCurrentNavigation()?.extras.state ?? history.state;
    return state as { unitRows?: unknown; edit?: unknown } | null;
  }

  /** The rows the section sent in the navigation state, or none. */
  private rowsFromNavigation(): readonly WizardPanelRow[] {
    if (this.handoff) return this.handoff.unitRows;
    const rows = this.navigationState()?.unitRows;
    return Array.isArray(rows) ? (rows as WizardPanelRow[]) : [];
  }

  /** The resource «Editar» sent to change, or null when the page adds new ones. */
  private editFromNavigation(): ResourceEditTarget | null {
    if (this.handoff) return this.handoff.edit;
    const edit = this.navigationState()?.edit;
    return edit && typeof edit === 'object' ? (edit as ResourceEditTarget) : null;
  }
}
