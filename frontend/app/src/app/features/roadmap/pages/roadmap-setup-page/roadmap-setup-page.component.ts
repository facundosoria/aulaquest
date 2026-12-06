import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  inject,
  signal,
} from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { firstValueFrom } from 'rxjs';

import {
  GenericButton,
  GenericButtonStyle,
  GenericCallout,
  GenericCheckbox,
  GenericConfirmModal,
  GenericEmptyState,
  GenericInput,
  GenericSegmented,
  GenericSpinner,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import { ErrorStateComponent } from '../../../../core/ui/error-state/error-state.component';
import { CohortGroupsService } from '../../../courses/data-access/cohort-groups.service';
import { CourseRoadmapsService } from '../../data-access/course-roadmaps/course-roadmaps.service';
import {
  type CourseRoadmap,
  ROADMAP_NAME_MAX_LENGTH,
  roadmapErrorKey,
} from '../../data-access/course-roadmaps/course-roadmaps.models';
import {
  groupUncoveredMessage,
  managementErrorKey,
} from '../../data-access/course-roadmaps/course-roadmaps-error-message';
import { RoadmapApiError } from '../../data-access/roadmap-http/http-roadmap.adapter';

interface Draft {
  name: string;
  all: boolean;
  groupIds: string[];
  created?: CourseRoadmap;
  assigned?: boolean;
}

@Component({
  selector: 'app-roadmap-setup-page',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    RouterLink,
    GenericButton,
    GenericButtonStyle,
    GenericCallout,
    GenericCheckbox,
    GenericConfirmModal,
    GenericEmptyState,
    GenericInput,
    GenericSegmented,
    GenericSpinner,
    ErrorStateComponent,
    TPipe,
  ],
  templateUrl: './roadmap-setup-page.component.html',
  styleUrl: './roadmap-setup-page.component.css',
})
export class RoadmapSetupPageComponent {
  private readonly route = inject(ActivatedRoute);
  private readonly router = inject(Router);
  private readonly service = inject(CourseRoadmapsService);
  private readonly groupService = inject(CohortGroupsService);
  private readonly i18n = inject(I18nPort);
  private readonly courseRoute = this.route.parent ?? this.route;
  readonly courseId = toSignal(this.courseRoute.paramMap, {
    initialValue: this.courseRoute.snapshot.paramMap,
  });
  readonly id = computed(() => this.courseId().get('id') ?? '');
  readonly list = this.service.listResource(this.id, { quiet: true });
  readonly settings = this.service.settingsResource(this.id, { quiet: true });
  readonly groups = this.groupService.listGroups(() => this.id(), { quiet: true });
  readonly mode = signal('shared');
  readonly drafts = signal<Draft[]>([{ name: '', all: true, groupIds: [] }]);
  readonly confirmOpen = signal(false);
  readonly saving = signal(false);
  readonly failure = signal(false);
  readonly failureMessage = signal('');
  readonly initialized = signal(false);
  private readonly multipleAllowedAfterSave = signal(false);
  private readonly multipleRejected = signal(false);
  readonly existing = computed(() => (this.list.hasValue() ? this.list.value() : []));
  readonly groupList = computed(() => (this.groups.hasValue() ? this.groups.value() : []));
  /** A failed first read is an error with a retry, never an endless spinner. */
  readonly loadFailed = computed(
    () => !!this.list.error() || !!this.groups.error() || !!this.settings.error(),
  );
  /** Policy must be known before the page can offer any mutation. */
  readonly ready = computed(
    () =>
      this.list.hasValue() &&
      this.groups.hasValue() &&
      this.settings.hasValue() &&
      !this.loadFailed() &&
      !this.list.isLoading() &&
      !this.groups.isLoading() &&
      !this.settings.isLoading(),
  );
  /** New drafts cannot bypass an existing course's multiplicity policy. */
  readonly canAdd = computed(
    () =>
      this.ready() &&
      !this.multipleRejected() &&
      (this.existing().length === 0 ||
        this.multipleAllowedAfterSave() ||
        (this.settings.hasValue() && this.settings.value().multipleRoadmapsAllowed)),
  );
  /** Already-created drafts may finish assignment without creating another roadmap. */
  readonly creationBlocked = computed(
    () =>
      this.multipleRejected() ||
      (this.existing().length > 0 &&
        this.settings.hasValue() &&
        !this.settings.value().multipleRoadmapsAllowed &&
        !this.multipleAllowedAfterSave() &&
        this.drafts().some(draft => !draft.created)),
  );

  /** Retries only the reads that failed. */
  retryLoad(): void {
    if (this.list.error()) this.list.reload();
    if (this.groups.error()) this.groups.reload();
    if (this.settings.error()) this.settings.reload();
  }
  readonly uncovered = computed(() =>
    this.groupList().filter(
      group =>
        !this.existing().some(
          roadmap => roadmap.visibleToAll !== false || roadmap.groupIds?.includes(group.id),
        ) && !this.drafts().some(draft => draft.all || draft.groupIds.includes(group.id)),
    ),
  );

  constructor() {
    // New courses start with one shared roadmap; the commission mode seeds one draft per group.
    this.mode.set(this.existing().length ? 'add' : 'shared');
    effect(() => {
      if (!this.ready() || this.creationBlocked()) this.confirmOpen.set(false);
    });
  }

  setMode(mode: string): void {
    if (!this.ready() || this.creationBlocked() || this.saving()) return;
    this.mode.set(mode);
    if (mode === 'groups' && !this.initialized() && this.groups.hasValue()) {
      this.drafts.set(
        this.groupList().map(group => ({
          name: `Roadmap ${group.name}`,
          all: false,
          groupIds: [group.id],
        })),
      );
      this.initialized.set(true);
    } else if (mode === 'shared' && !this.existing().length) {
      this.drafts.set([{ name: '', all: true, groupIds: [] }]);
    }
  }
  update(index: number, name: string): void {
    this.drafts.update(rows => rows.map((row, i) => (i === index ? { ...row, name } : row)));
    this.nameErrors.update(errors => errors.map((error, i) => (i === index ? '' : error)));
  }
  add(): void {
    if (!this.canAdd() || this.saving()) return;
    this.drafts.update(rows => [...rows, { name: '', all: false, groupIds: [] }]);
  }

  /** Same limit as the backend (and the roadmaps tab) for a roadmap name. */
  protected readonly nameMax = ROADMAP_NAME_MAX_LENGTH;
  /** Error of each draft's name, by position; empty when the name is fine. */
  readonly nameErrors = signal<readonly string[]>([]);

  /**
   * A draft added by mistake can be taken out while it is not created yet; one always stays, and
   * one already created on the backend is kept (the retry only finishes what is pending).
   */
  protected canRemove(draft: Draft): boolean {
    return this.drafts().length > 1 && !draft.created;
  }

  remove(index: number): void {
    if (!this.canRemove(this.drafts()[index])) return;
    this.drafts.update(rows => rows.filter((_, i) => i !== index));
    this.nameErrors.set([]);
  }

  /** Checks every name still to be created, like the backend does, before asking to confirm. */
  private validateNames(): boolean {
    const errors = this.drafts().map(draft => {
      if (draft.created) return '';
      const name = draft.name.trim();
      if (!name) return this.i18n.t('courseRoadmaps.errors.nameRequired');
      if (name.length > ROADMAP_NAME_MAX_LENGTH) {
        return this.i18n.t('courseRoadmaps.errors.nameTooLong', { max: ROADMAP_NAME_MAX_LENGTH });
      }
      return '';
    });
    this.nameErrors.set(errors);
    return errors.every(error => !error);
  }
  toggle(index: number, id: string, checked: boolean): void {
    this.drafts.update(rows =>
      rows.map((row, i) =>
        i !== index
          ? row
          : {
              ...row,
              all: false,
              groupIds: checked
                ? [...new Set([...row.groupIds, id])]
                : row.groupIds.filter(groupId => groupId !== id),
            },
      ),
    );
  }
  toggleAll(index: number, checked: boolean): void {
    this.drafts.update(rows =>
      rows.map((row, i) => (i === index ? { ...row, all: checked, groupIds: [] } : row)),
    );
  }
  askConfirm(): void {
    if (
      !this.ready() ||
      this.creationBlocked() ||
      this.saving() ||
      this.uncovered().length ||
      !this.validateNames()
    )
      return;
    this.confirmOpen.set(true);
  }
  async save(): Promise<void> {
    const courseId = this.id();
    if (
      this.saving() ||
      !courseId ||
      !this.ready() ||
      this.creationBlocked() ||
      this.uncovered().length ||
      !this.validateNames()
    )
      return;
    this.confirmOpen.set(false);
    this.saving.set(true);
    this.failure.set(false);
    this.failureMessage.set('');
    try {
      const rows = this.drafts();
      if (!this.existing().length && !rows[0]?.created)
        rows[0].created = await firstValueFrom(this.service.create(courseId, rows[0].name.trim()));
      if (
        rows.length > 1 &&
        this.settings.hasValue() &&
        !this.settings.value().multipleRoadmapsAllowed
      )
        if (!this.multipleAllowedAfterSave()) {
          await firstValueFrom(this.service.updateSettings(courseId, true));
          this.multipleAllowedAfterSave.set(true);
        }
      for (const row of rows) {
        row.created ??= await firstValueFrom(this.service.create(courseId, row.name.trim(), 'OWN'));
        if (!row.assigned && !(row.all && row.created.visibleToAll !== false)) {
          await firstValueFrom(
            this.service.assignGroups(row.created.roadmapId, row.all, row.groupIds),
          );
          row.assigned = true;
        } else if (row.all) row.assigned = true;
        this.drafts.set([...rows]);
      }
      await this.router.navigate(['/roadmap/teacher/course', courseId, 'roadmaps']);
    } catch (error: unknown) {
      if (
        error instanceof RoadmapApiError &&
        roadmapErrorKey(error.code) === 'courseRoadmaps.errors.multipleNotAllowed'
      ) {
        this.multipleRejected.set(true);
      }
      this.drafts.set([...this.drafts()]);
      this.failureMessage.set(
        (error instanceof RoadmapApiError
          ? groupUncoveredMessage(error.code, error.params, this.groupList(), (key, params) =>
              this.i18n.t(key, params),
            )
          : undefined) ??
          (error instanceof RoadmapApiError
            ? this.i18n.t(managementErrorKey(error.code, error.status))
            : ''),
      );
      this.failure.set(true);
    } finally {
      this.saving.set(false);
    }
  }
}
