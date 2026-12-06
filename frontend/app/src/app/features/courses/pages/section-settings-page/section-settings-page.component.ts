import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  input,
  linkedSignal,
  signal,
  viewChild,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { NavigationEnd, NavigationError, Router } from '@angular/router';

import { concatMap, finalize, Observable, of } from 'rxjs';

import {
  GenericButton,
  GenericCallout,
  GenericConfirmModal,
  GenericIcon,
  GenericMenuItem,
  GenericSpinner,
} from '@2026-p4-fe/ui';

import { BreadcrumbService } from '../../../../core/layout/breadcrumb/breadcrumb.service';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { ToastService } from '../../../../core/services/toast.service';
import { ErrorStateComponent } from '../../../../core/ui/error-state/error-state.component';
import { safeReturnUrl } from '../../../../core/utils/safe-return-url';
import { HelpHintComponent } from '../../../../core/ui/help-hint/help-hint.component';
import { CohortContextFacade } from '../../data-access/cohort-context.facade';
import { CohortGroupsService } from '../../data-access/cohort-groups.service';
import { CourseContentService } from '../../data-access/course-content.service';
import {
  CONTENT_URL_MAX_LENGTH,
  validateExternalUrl,
} from '../../data-access/course-content.models';
import { cohortDisplayName } from '../../data-access/cohort-settings.models';
import {
  CourseSectionItem,
  EMPTY_SECTION_RESTRICTIONS,
  SectionRestrictionConfiguration,
} from '../../data-access/course-section.models';
import {
  courseCodeMessage,
  errorStatus,
  userErrorMessage,
} from '../../data-access/http-error.utils';
import { SectionRestrictionsService } from '../../data-access/section-restrictions.service';
import { SectionResponse } from '../../data-access/section.models';
import { SectionsService } from '../../data-access/sections.service';
import { SectionRestrictionEditorComponent } from '../../ui/section-restriction-editor/section-restriction-editor.component';
import {
  SectionEditorValue,
  SectionSettingsEditorComponent,
} from '../../ui/section-settings-editor/section-settings-editor.component';
import { ExternalContentFormValue } from '../../ui/section-resources-editor/section-resources-editor.component';
import { COURSES_HELP_TOPICS } from '../../help-topics';

/** Translated message per status; the backend text is never shown, it can carry technical ids. */
function settingsErrorMessage(error: unknown, i18n: I18nPort): string {
  const specific = courseCodeMessage(error, i18n);
  if (specific) return specific;
  const status = errorStatus(error);
  if (status === 403) return i18n.t('courses.sectionErrors.forbidden');
  if (status === 404) return i18n.t('courses.sectionErrors.notFound');
  if (status === 409) return i18n.t('courses.sectionSettings.errors.conflict');
  if (status === 428) return i18n.t('courses.sectionErrors.missingVersion');
  return userErrorMessage(error, i18n, i18n.t('courses.sectionSettings.errors.generic'));
}

function contentErrorMessage(error: unknown, i18n: I18nPort): string {
  const specific = courseCodeMessage(error, i18n);
  if (specific) return specific;
  const status = errorStatus(error);
  if (status === 403) return i18n.t('courses.sectionSettings.errors.contentForbidden');
  if (status === 400) return i18n.t('courses.sectionSettings.errors.contentInvalid');
  return userErrorMessage(error, i18n, i18n.t('courses.sectionSettings.errors.contentGeneric'));
}

/** Routed container for the complete section settings experience. */
@Component({
  selector: 'app-section-settings-page',
  standalone: true,
  imports: [
    GenericButton,
    GenericCallout,
    GenericConfirmModal,
    GenericIcon,
    GenericSpinner,
    ErrorStateComponent,
    HelpHintComponent,
    SectionRestrictionEditorComponent,
    SectionSettingsEditorComponent,
    TPipe,
  ],
  template: `
    <section class="settings-page">
      <header class="page-header">
        <div>
          <span class="eyebrow">{{ courseName() }}</span>
          <h1>{{ 'courses.sectionSettings.title' | t }}</h1>
          @if (section(); as current) {
            <p>{{ current.title }}</p>
          }
        </div>
      </header>

      @if (nodeReturnUrl()) {
        <!-- The teacher came to upload the resource of a new reading: the way back to it. -->
        <generic-callout tone="info" [title]="'courses.sectionSettings.nodeDraftTitle' | t">
          <p>{{ 'courses.sectionSettings.nodeDraftBody' | t }}</p>
          <div class="callout-actions">
            <generic-button variant="primary" size="sm" (click)="backToNode()">
              {{ 'courses.sectionSettings.nodeDraftBack' | t }}
            </generic-button>
          </div>
        </generic-callout>
      }

      <main aria-live="polite">
        @if (resource.isLoading()) {
          <div class="state-container" aria-busy="true">
            <generic-spinner [label]="'courses.sectionSettings.loading' | t" />
          </div>
        } @else if (resource.error()) {
          <app-error-state
            [title]="'courses.sectionSettings.loadErrorTitle' | t"
            [description]="sectionLoadError()"
            [retryLabel]="'common.actions.retry' | t"
            (retry)="resource.reload()"
          >
            <generic-button stateAction variant="ghost" size="sm" (click)="goBack()">
              {{ 'courses.sectionSettings.backShort' | t }}
            </generic-button>
          </app-error-state>
        } @else if (section(); as current) {
          @if (canWrite()) {
            <app-section-settings-editor
              [section]="current"
              [saving]="isSaving()"
              [requestError]="saveError()"
              (saved)="save($event)"
              (cancelled)="goBack()"
              (addContent)="handleAddContent($event)"
            />
          } @else {
            <generic-callout tone="info" [title]="'courses.sectionSettings.readOnlyTitle' | t">
              <p>{{ 'courses.sectionSettings.readOnlyBody' | t }}</p>
            </generic-callout>
          }
        }
      </main>

      @if (section()) {
        <footer class="restrictions-footer">
          <div>
            <div class="title-row">
              <h2>{{ 'courses.sectionSettings.restrictionsTitle' | t }}</h2>
              <app-help-hint [topic]="help.restrictions" />
            </div>
            <p>{{ 'courses.sectionSettings.restrictionsBody' | t }}</p>
          </div>
          @if (canWrite()) {
            <generic-button variant="primary" size="sm" (click)="openRestrictions()">
              <generic-icon name="lock" [size]="14" />
              {{ 'courses.sectionSettings.addRestriction' | t }}
            </generic-button>
          }
        </footer>
      }

      @if (isRestrictionsOpen()) {
        @if (restrictionResource.isLoading()) {
          <div class="restriction-loading" aria-live="polite">
            <generic-spinner
              size="sm"
              [label]="'courses.sectionSettings.loadingRestrictions' | t"
            />
          </div>
        } @else if (restrictionResource.error()) {
          <generic-callout
            tone="danger"
            [title]="'courses.sectionSettings.restrictionsLoadErrorTitle' | t"
          >
            <p>{{ restrictionLoadError() }}</p>
            <div class="callout-actions">
              <generic-button variant="ghost" size="sm" (click)="restrictionResource.reload()">
                {{ 'common.actions.retry' | t }}
              </generic-button>
              <generic-button variant="ghost" size="sm" (click)="closeRestrictions()">
                {{ 'courses.common.close' | t }}
              </generic-button>
            </div>
          </generic-callout>
        } @else if (section(); as current) {
          <app-section-restriction-editor
            [sectionTitle]="current.title"
            [configuration]="currentRestrictions()"
            [availableGroups]="availableCohortGroups()"
            [groupsLoading]="groupListResource.isLoading()"
            [groupsError]="groupListError()"
            [availableSections]="availablePrerequisiteSections()"
            [sectionsLoading]="sectionListResource.isLoading()"
            [sectionsError]="sectionListError()"
            [readOnly]="!canWrite()"
            [saving]="isSavingRestrictions()"
            [requestError]="restrictionSaveError()"
            (saved)="saveRestrictions($event)"
            (cancelled)="closeRestrictions()"
          />
        }
      }

      <generic-confirm-modal
        [open]="contentToDelete() !== null"
        [title]="'courses.resources.confirmDelete.title' | t"
        [message]="'courses.resources.confirmDelete.body' | t: { title: contentToDeleteTitle() }"
        [confirmLabel]="'courses.resources.confirmDelete.confirm' | t"
        [cancelLabel]="'courses.common.cancel' | t"
        [destructive]="true"
        (confirmed)="confirmDeleteContent()"
        (cancelled)="contentToDelete.set(null)"
      />

      <!-- Leaving with changes not saved drops them: asked before any navigation (guard). -->
      <generic-confirm-modal
        destructive
        [(open)]="confirmingLeave"
        [title]="'courses.sectionSettings.leave.title' | t"
        [message]="'courses.sectionSettings.leave.message' | t"
        [confirmLabel]="'courses.sectionSettings.leave.confirm' | t"
        [cancelLabel]="'courses.sectionSettings.leave.stay' | t"
        (confirmed)="answerLeave(true)"
        (cancelled)="answerLeave(false)"
      />
    </section>
  `,
  styles: `
    .title-row {
      display: flex;
      flex-shrink: 0;
      align-items: center;
      gap: var(--space-1);
      min-width: 0;
    }

    :host {
      display: block;
    }
    .settings-page {
      display: grid;
      gap: 1.25rem;
    }
    .page-header {
      display: flex;
      align-items: flex-end;
      justify-content: space-between;
      gap: 1rem;
      padding-bottom: 1rem;
      border-bottom: 1px solid var(--tpi-border);
    }
    .page-header h1 {
      margin: 0.25rem 0;
      color: var(--tpi-text);
      font-family: var(--font-retro);
      font-size: clamp(1.35rem, 3vw, 2rem);
    }
    .page-header p,
    generic-callout p {
      margin: 0;
      color: var(--tpi-text-secondary);
    }
    .eyebrow {
      color: var(--tpi-primary);
      font-size: 0.75rem;
      font-weight: 700;
      letter-spacing: 0.08em;
      text-transform: uppercase;
    }
    .state-container {
      display: grid;
      min-height: 18rem;
      place-items: center;
    }
    .restriction-loading {
      display: grid;
      padding: 2rem;
      place-items: center;
    }
    .callout-actions {
      display: flex;
      gap: 0.5rem;
      margin-top: 0.75rem;
    }
    .restrictions-footer {
      display: flex;
      align-items: center;
      justify-content: space-between;
      gap: 1rem;
      padding: 1rem 1.25rem;
      border: 1px solid var(--tpi-border);
      border-radius: 8px;
      background: var(--tpi-surface);
    }
    .restrictions-footer h2 {
      margin: 0;
      color: var(--tpi-text);
      font-size: 1rem;
    }
    .restrictions-footer p {
      margin: 0.35rem 0 0;
      color: var(--tpi-text-secondary);
      font-size: 0.82rem;
    }
    @media (max-width: 640px) {
      .page-header {
        align-items: flex-start;
        flex-direction: column;
      }
      .restrictions-footer {
        align-items: flex-start;
        flex-direction: column;
      }
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class SectionSettingsPageComponent {
  protected readonly help = COURSES_HELP_TOPICS;
  private readonly sectionsService = inject(SectionsService);
  private readonly contentService = inject(CourseContentService);
  private readonly restrictionService = inject(SectionRestrictionsService);
  private readonly cohortGroupsService = inject(CohortGroupsService);
  private readonly facade = inject(CohortContextFacade);
  private readonly router = inject(Router);
  private readonly i18n = inject(I18nPort);
  private readonly toast = inject(ToastService);

  readonly sectionId = input<string>();
  readonly tab = input<string>();
  /** Where the node dialog waits, when the teacher came from it to upload a resource. */
  readonly returnUrl = input<string>();
  /** The way back to the new reading, only for a local path. */
  readonly nodeReturnUrl = computed(() => safeReturnUrl(this.returnUrl() ?? null));
  readonly initialTab = computed<'settings' | 'resources'>(() =>
    this.tab() === 'resources' ? 'resources' : 'settings',
  );
  readonly resource = this.sectionsService.getSectionById(() => this.sectionId());
  /** The loaded section; `value()` throws while the resource is in error. */
  readonly section = computed(() => (this.resource.hasValue() ? this.resource.value() : undefined));
  /** Why the section could not be loaded: a refusal or a missing section reads differently. */
  readonly sectionLoadError = computed(() => {
    this.i18n.lang();
    const status = errorStatus(this.resource.error());
    if (status === 403) return this.i18n.t('courses.sectionErrors.forbidden');
    if (status === 404) return this.i18n.t('courses.sectionErrors.notFound');
    return this.i18n.t('courses.sectionSettings.loadErrorBody');
  });
  readonly isResourcesTabActive = linkedSignal(() => this.initialTab() === 'resources');
  readonly contentResource = this.contentService.listSectionContents(
    () => (this.isResourcesTabActive() ? this.section()?.courseCohortId : undefined),
    () => (this.isResourcesTabActive() ? this.sectionId() : undefined),
  );
  readonly sectionContents = computed(() => {
    if (this.contentResource.error()) return [];
    return this.contentResource.value() ?? [];
  });
  /** Resource the professor asked to delete, waiting for the confirmation. */
  readonly contentToDelete = signal<string | null>(null);
  readonly contentToDeleteTitle = computed(
    () =>
      this.sectionContents().find(content => content.id === this.contentToDelete())?.title ?? '',
  );
  readonly canWrite = computed(
    () => this.facade.canWriteCourseContent() && this.facade.canWriteSectionSettings(),
  );
  readonly courseName = computed(() => {
    this.i18n.lang();
    const cohort = this.facade.cohort();
    return cohort
      ? cohortDisplayName(cohort)
      : this.i18n.t('courses.sectionSettings.courseFallback');
  });
  constructor() {
    // A leave that was allowed but ended with the page still open must ask again next time.
    this.router.events.pipe(takeUntilDestroyed()).subscribe(event => {
      if (event instanceof NavigationEnd || event instanceof NavigationError) {
        this.leaveAllowed = false;
      }
    });
    inject(BreadcrumbService).bindPageCrumbs(() => {
      this.i18n.lang();
      const cohortId = this.facade.cohort()?.id ?? this.section()?.courseCohortId;
      const sectionId = this.sectionId();
      return [
        {
          label: this.i18n.t('courses.nav.general'),
          path: cohortId ? `/courses/${cohortId}/general` : '/courses',
        },
        {
          label: this.section()?.title ?? this.i18n.t('courses.sectionDetail.breadcrumbSection'),
          path: cohortId && sectionId ? `/courses/${cohortId}/sections/${sectionId}` : undefined,
        },
        { label: this.i18n.t('courses.sectionSettings.breadcrumbSettings') },
      ];
    });
  }
  readonly isSaving = signal(false);
  readonly saveError = signal('');
  readonly isPublishingContent = signal(false);
  readonly contentRequestError = signal('');
  readonly contentFeedback = computed(() => {
    const mutationError = this.contentRequestError();
    if (mutationError) return mutationError;
    const loadError = this.contentResource.error();
    if (!loadError) return '';
    if (errorStatus(loadError) === 404) {
      return '';
    }
    return this.i18n.t('courses.sectionSettings.contentLoadError');
  });
  readonly isRestrictionsOpen = signal(false);
  readonly isSavingRestrictions = signal(false);
  readonly restrictionSaveError = signal('');
  readonly emptyRestrictions = EMPTY_SECTION_RESTRICTIONS;
  /** Last configuration confirmed by the restrictions API for this section. */
  readonly persistedRestrictions = signal<SectionRestrictionConfiguration | null>(null);
  readonly restrictionResource = this.restrictionService.restrictions(() =>
    this.isRestrictionsOpen() ? this.sectionId() : undefined,
  );
  readonly currentRestrictions = computed<SectionRestrictionConfiguration>(
    () =>
      this.persistedRestrictions() ??
      (this.restrictionResource.hasValue() ? this.restrictionResource.value() : undefined) ??
      this.emptyRestrictions,
  );
  readonly sectionListResource = this.restrictionService.listSections(() =>
    this.isRestrictionsOpen() ? this.section()?.courseCohortId : undefined,
  );
  readonly groupListResource = this.cohortGroupsService.listGroups(
    () => (this.isRestrictionsOpen() ? this.section()?.courseCohortId : undefined),
    { quiet: true },
  );
  readonly availableCohortGroups = computed(() =>
    this.groupListResource.hasValue() ? (this.groupListResource.value() ?? []) : [],
  );
  readonly groupListError = computed(() => {
    this.i18n.lang();
    const error = this.groupListResource.error();
    return error ? this.i18n.t('courses.sectionSettings.groupsLoadError') : '';
  });
  readonly availablePrerequisiteSections = computed<readonly CourseSectionItem[]>(() => {
    const currentSectionId = this.sectionId();
    const currentSection = this.section();
    const parentId = currentSection?.parentSectionId ?? currentSectionId;
    const page = this.sectionListResource.hasValue() ? this.sectionListResource.value() : undefined;
    return (page?.content ?? []).filter(
      candidate =>
        candidate.isActive &&
        candidate.id !== currentSectionId &&
        candidate.parentSectionId === parentId &&
        (currentSection?.parentSectionId == null ||
          candidate.orderIndex < (currentSection?.orderIndex ?? Number.MAX_SAFE_INTEGER)),
    );
  });
  readonly sectionListError = computed(() => {
    this.i18n.lang();
    const error = this.sectionListResource.error();
    return error ? this.i18n.t('courses.sectionSettings.sectionsLoadError') : '';
  });

  readonly restrictionLoadError = computed(() => {
    this.i18n.lang();
    // The interceptor rethrows the answer as an `ApiError`: the message is picked by its code
    // and status. Only a request that got no answer at all blames the connection.
    const error = this.restrictionResource.error();
    return errorStatus(error) === 0
      ? this.i18n.t('courses.sectionSettings.restrictionsServiceError')
      : settingsErrorMessage(error, this.i18n);
  });

  /** The form, to know whether it holds changes not saved yet. */
  private readonly editor = viewChild(SectionSettingsEditorComponent);
  /** Whether the leave confirmation is open, holding a navigation back until it is answered. */
  readonly confirmingLeave = signal(false);
  private resolveLeave: ((leave: boolean) => void) | null = null;
  /** Saved, or the professor confirmed leaving: the navigation out asks nothing (again). */
  private leaveAllowed = false;

  /**
   * Route guard (`unsavedChangesGuard`): leaving with changes not saved asks first, whatever starts
   * the navigation (the sidebar, a breadcrumb, Back). The router waits for the answer.
   *
   * Once the professor confirms, the leave goes on without asking again: a link to `/courses/…`
   * is redirected to its organization URL, which is a second navigation through this guard.
   * A navigation that ends with the page still open (cancelled elsewhere) asks again next time.
   */
  canLeave(): boolean | Promise<boolean> {
    if (this.leaveAllowed || !this.editor()?.hasChanges()) return true;
    this.resolveLeave?.(false);
    this.confirmingLeave.set(true);
    return new Promise(resolve => (this.resolveLeave = resolve));
  }

  /** Answers the leave confirmation: `true` goes on with the navigation, `false` stays. */
  answerLeave(leave: boolean): void {
    this.confirmingLeave.set(false);
    this.leaveAllowed = leave;
    this.resolveLeave?.(leave);
    this.resolveLeave = null;
  }

  save(value: SectionEditorValue): void {
    const section = this.section();
    if (!section || !this.canWrite() || this.isSaving()) return;

    this.isSaving.set(true);
    this.saveError.set('');
    const coreChanged =
      value.title !== section.title ||
      value.description !== (section.description ?? '') ||
      value.isVisible !== section.isVisible;
    const section$: Observable<SectionResponse> = coreChanged
      ? this.sectionsService.updateSection(section.id, {
          title: value.title,
          description: value.description,
          isVisible: value.isVisible,
        })
      : of(section);

    section$
      .pipe(
        concatMap(updatedSection =>
          this.sectionsService.replaceSectionSettings(
            section.id,
            updatedSection.settings.revision,
            value.settings,
          ),
        ),
        finalize(() => this.isSaving.set(false)),
      )
      .subscribe({
        next: () => {
          this.sectionsService.invalidateListingCache();
          // Saved: the changes are kept, so going back asks nothing.
          this.leaveAllowed = true;
          this.goBack();
        },
        error: (error: unknown) => this.saveError.set(settingsErrorMessage(error, this.i18n)),
      });
  }

  handleAddContent(item: GenericMenuItem): void {
    const section = this.section();
    const cohortId = this.facade.cohort()?.id ?? section?.courseCohortId;
    if (!cohortId) return;
    if (item.id === 'add-resource' && section) {
      void this.router.navigate(
        ['/courses', cohortId, 'general', 'sections', section.id, 'content', 'new'],
        { queryParams: { returnUrl: `/courses/${cohortId}/general` } },
      );
      return;
    }
    void this.router.navigate(['/courses', cohortId, 'general'], {
      queryParams: { sectionId: section?.id, action: item.id },
    });
  }

  /** «Código HTML»: writes an HTML page for this section, coming back here once saved. */
  openHtmlPageEditor(): void {
    const section = this.section();
    if (!section) return;
    void this.router.navigate(
      ['/courses', section.courseCohortId, 'general', 'sections', section.id, 'html-page'],
      { queryParams: { returnUrl: this.router.url } },
    );
  }

  publishFile(file: File): void {
    const section = this.section();
    if (!section || !this.canWrite() || this.isPublishingContent()) return;
    this.isPublishingContent.set(true);
    this.contentRequestError.set('');
    this.contentService
      .publish(section.courseCohortId, { type: 'FILE', title: file.name, file }, section.id)
      .pipe(finalize(() => this.isPublishingContent.set(false)))
      .subscribe({
        next: () => {
          this.contentResource.reload();
          this.toast.success(this.i18n.t('courses.sectionSettings.filePublished'));
        },
        error: (error: unknown) =>
          this.contentRequestError.set(contentErrorMessage(error, this.i18n)),
      });
  }

  publishExternal(value: ExternalContentFormValue): void {
    const section = this.section();
    if (!section || !this.canWrite() || this.isPublishingContent()) return;
    const title = value.title.trim();
    const urlError = validateExternalUrl(value.externalUrl);
    if (!title) {
      this.contentRequestError.set(this.i18n.t('courses.sectionSettings.titleRequired'));
      return;
    }
    if (urlError) {
      this.contentRequestError.set(this.i18n.t(urlError, { maxLength: CONTENT_URL_MAX_LENGTH }));
      return;
    }
    this.isPublishingContent.set(true);
    this.contentRequestError.set('');
    this.contentService
      .publish(
        section.courseCohortId,
        { type: value.type, title, url: value.externalUrl },
        section.id,
      )
      .pipe(finalize(() => this.isPublishingContent.set(false)))
      .subscribe({
        next: () => {
          this.contentResource.reload();
          this.toast.success(this.i18n.t('courses.sectionSettings.resourcePublished'));
        },
        error: (error: unknown) =>
          this.contentRequestError.set(contentErrorMessage(error, this.i18n)),
      });
  }

  askDeleteContent(contentId: string): void {
    if (!this.canWrite() || this.isPublishingContent()) return;
    this.contentToDelete.set(contentId);
  }

  confirmDeleteContent(): void {
    const contentId = this.contentToDelete();
    this.contentToDelete.set(null);
    if (contentId) this.deleteContent(contentId);
  }

  deleteContent(contentId: string): void {
    if (!this.canWrite() || this.isPublishingContent()) return;
    this.isPublishingContent.set(true);
    this.contentRequestError.set('');
    // The resources tab says a failed delete itself (contentRequestError).
    this.contentService
      .deleteContent(contentId, { quiet: true })
      .pipe(finalize(() => this.isPublishingContent.set(false)))
      .subscribe({
        next: () => {
          this.contentResource.reload();
          this.toast.success(this.i18n.t('courses.sectionSettings.resourceDeleted'));
        },
        error: (error: unknown) =>
          this.contentRequestError.set(contentErrorMessage(error, this.i18n)),
      });
  }

  setResourcesTabActive(tab: 'settings' | 'resources'): void {
    this.isResourcesTabActive.set(tab === 'resources');
  }

  openRestrictions(): void {
    if (!this.canWrite()) return;
    this.restrictionSaveError.set('');
    this.isRestrictionsOpen.set(true);
  }

  closeRestrictions(): void {
    if (this.isSavingRestrictions()) return;
    this.isRestrictionsOpen.set(false);
    this.restrictionSaveError.set('');
  }

  saveRestrictions(configuration: SectionRestrictionConfiguration): void {
    const sectionId = this.sectionId();
    if (!sectionId || !this.canWrite() || this.isSavingRestrictions()) return;
    this.isSavingRestrictions.set(true);
    this.restrictionSaveError.set('');
    this.restrictionService
      .replaceRestrictions(sectionId, configuration)
      .pipe(finalize(() => this.isSavingRestrictions.set(false)))
      .subscribe({
        next: persistedConfiguration => {
          this.persistedRestrictions.set(persistedConfiguration);
          this.isRestrictionsOpen.set(false);
          this.toast.success(this.i18n.t('courses.sectionSettings.restrictionsSaved'));
        },
        error: (error: unknown) =>
          this.restrictionSaveError.set(settingsErrorMessage(error, this.i18n)),
      });
  }

  /** Back to the new reading the teacher left to upload its resource; it opens again there. */
  backToNode(): void {
    const url = this.nodeReturnUrl();
    if (url) void this.router.navigateByUrl(url);
    else this.goBack();
  }

  goBack(): void {
    if (this.nodeReturnUrl()) {
      this.backToNode();
      return;
    }
    const cohortId = this.facade.cohort()?.id ?? this.section()?.courseCohortId;
    void this.router.navigate(cohortId ? ['/courses', cohortId, 'general'] : ['/courses']);
  }

  goToCourses(): void {
    void this.router.navigate(['/courses']);
  }
}
