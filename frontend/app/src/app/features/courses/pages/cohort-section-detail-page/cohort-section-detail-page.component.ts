import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  inject,
  input,
  signal,
  viewChildren,
} from '@angular/core';
import { Title } from '@angular/platform-browser';
import { ActivatedRoute, Router } from '@angular/router';

import { finalize } from 'rxjs';

import {
  GenericBadge,
  GenericButton,
  GenericCallout,
  GenericDisclosure,
  GenericDropdown,
  GenericIcon,
  GenericMenuItem,
  GenericPageLoading,
} from '@2026-p4-fe/ui';

import { BreadcrumbService } from '../../../../core/layout/breadcrumb/breadcrumb.service';
import { PageComponent } from '../../../../core/layout/page/page.component';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { CohortContextFacade } from '../../data-access/cohort-context.facade';
import { errorStatus, userErrorMessage } from '../../data-access/http-error.utils';
import {
  CreateSectionRequest,
  SectionResponse,
  visibilityConfig,
} from '../../data-access/section.models';
import { SectionsService } from '../../data-access/sections.service';
import { RichContentComponent } from '../../ui/rich-content/rich-content.component';
import { SectionMarkdownComponent } from '../../ui/section-markdown/section-markdown.component';
import { SectionResourcesContainerComponent } from '../cohort-general-page/section-resources-container.component';
import { RepositorySelectionDrawerComponent } from '../repository-selection-page/repository-selection-drawer.component';
import { contentActionItems as buildContentActionItems } from '../../ui/section-content-actions/section-content-actions';
import {
  SectionFormModalComponent,
  SectionFormValue,
} from '../../ui/section-form-modal/section-form-modal.component';

/**
 * Container page showing the detail and materials of a single cohort section.
 *
 * Consumes GET /course-sections/{id} and sections list to render:
 * - Section header, title, badges, order, and rich content
 * - Subsections and activities / resources
 * - Navigation back to course general view and cross-jump to 3D Roadmap
 */
@Component({
  selector: 'app-cohort-section-detail-page',
  standalone: true,
  imports: [
    GenericBadge,
    GenericButton,
    GenericCallout,
    GenericDisclosure,
    GenericDropdown,
    GenericIcon,
    GenericPageLoading,
    PageComponent,
    RepositorySelectionDrawerComponent,
    RichContentComponent,
    SectionFormModalComponent,
    SectionMarkdownComponent,
    SectionResourcesContainerComponent,
    TPipe,
  ],
  template: `
    <!-- app-page draws the back link to the General crumb and the h1 with the section title. -->
    <app-page [title]="pageTitle()">
      @if (section()) {
        <div actions>
          <generic-button
            variant="primary"
            size="sm"
            [attr.aria-label]="'courses.sectionDetail.roadmapAria' | t"
            (click)="openInRoadmap()"
          >
            <span class="btn-content">
              <generic-icon name="star" [size]="14" />
              <span>{{ 'courses.sectionDetail.roadmap' | t }}</span>
            </span>
          </generic-button>
        </div>
      }
      <div class="detail-page">
        <generic-page-loading
          [title]="'courses.sectionDetail.loading' | t"
          [level]="2"
          [loading]="isLoading()"
        />

        <main class="detail-body" aria-live="polite">
          @if (isLoading()) {
            <!-- The page loading above keeps its live region mounted and shows the state. -->
          } @else if (error()) {
            <generic-callout tone="danger" [title]="'courses.sectionDetail.errorTitle' | t">
              <p>{{ 'courses.sectionDetail.errorBody' | t }}</p>
              <div class="retry-action">
                <generic-button variant="ghost" size="sm" (click)="reload()">
                  {{ 'common.actions.retry' | t }}
                </generic-button>
              </div>
            </generic-callout>
          } @else if (section(); as current) {
            <article class="section-detail">
              @if (!isStudent()) {
                <header class="detail-header">
                  <generic-badge
                    [tone]="visibility().tone"
                    appearance="soft"
                    size="sm"
                    [attr.aria-label]="visibility().ariaLabel | t"
                  >
                    <span class="badge-content">
                      <generic-icon [name]="visibility().icon" [size]="14" />
                      <span>{{ visibility().label | t }}</span>
                    </span>
                  </generic-badge>
                </header>
              }

              @if (markdownBody(); as markdown) {
                <app-section-markdown
                  class="section-description"
                  [markdown]="markdown"
                  [topHeadingLevel]="2"
                />
              } @else {
                <app-rich-content
                  class="section-description"
                  [html]="
                    current.description ||
                    current.settings.content.html ||
                    ('courses.sectionCard.noDescription' | t)
                  "
                />
              }
              @if (canWrite() || current.accessState !== 'LOCKED') {
                <app-section-resources-container
                  [courseCohortId]="current.courseCohortId"
                  [courseSectionId]="current.id"
                  [editNodes]="canWrite()"
                  [sectionTitle]="current.title"
                />
              } @else {
                <p class="locked-message">
                  {{ 'courses.sectionDetail.lockedContentBody' | t }}
                </p>
              }
              @if (subsections().length > 0) {
                <section class="subsections" aria-labelledby="subsections-title">
                  <h2 id="subsections-title">{{ 'courses.sectionCard.subsections' | t }}</h2>
                  <div class="subsection-list">
                    @for (subsection of subsections(); track subsection.id) {
                      <generic-disclosure
                        class="subsection-card"
                        [title]="subsection.title"
                        [open]="isSubsectionOpen(subsection.id)"
                        (openChange)="setSubsectionOpen(subsection.id, $event)"
                      >
                        @if (subsection.description) {
                          <app-rich-content
                            class="subsection-description"
                            [html]="subsection.description"
                          />
                        }
                        @if (canWrite() || subsection.accessState !== 'LOCKED') {
                          <app-section-resources-container
                            [courseCohortId]="subsection.courseCohortId"
                            [courseSectionId]="subsection.id"
                            [editNodes]="canWrite()"
                            [sectionTitle]="subsection.title"
                          />
                        } @else {
                          <p class="locked-message">
                            {{ 'courses.sectionDetail.lockedContentBody' | t }}
                          </p>
                        }
                        @if (canWrite()) {
                          <generic-dropdown
                            [label]="'courses.sectionDetail.addResource' | t"
                            [items]="contentActionItems(false)"
                            (itemSelect)="handleContentAction(subsection, $event)"
                          />
                        }
                      </generic-disclosure>
                    }
                  </div>
                </section>
              }
              @if (canWrite()) {
                <div class="content-actions">
                  <generic-dropdown
                    [label]="'courses.contentActions.add' | t"
                    [items]="contentActionItems(currentDepth() < 5)"
                    (itemSelect)="handleContentAction(current, $event)"
                  />
                </div>
              }
            </article>
          } @else {
            <generic-callout tone="warning" [title]="'courses.sectionDetail.unavailableTitle' | t">
              <p>{{ 'courses.sectionDetail.unavailableBody' | t }}</p>
            </generic-callout>
          }
        </main>
      </div>
    </app-page>
    @if (repositorySection(); as target) {
      <!-- «Repositorio de GitHub» opens as a side sheet over the section, not as another page. -->
      <app-repository-selection-drawer
        [sectionId]="target.id"
        (finished)="onRepositoryFinished()"
      />
    }
    @if (isCreateSubsectionOpen()) {
      <app-section-form-modal
        mode="create"
        entityKind="subsection"
        [submitting]="isCreatingSubsection()"
        [requestError]="subsectionCreateError()"
        (submitted)="createSubsection($event)"
        (cancelled)="closeCreateSubsection()"
      />
    }
  `,
  styles: `
    :host {
      display: block;
    }

    .detail-page {
      display: grid;
      gap: 1.25rem;
    }

    .btn-content {
      display: inline-flex;
      align-items: center;
      gap: 0.4rem;
    }

    .detail-body {
      min-height: 12rem;
    }

    .retry-action {
      margin-top: 0.75rem;
    }

    .section-detail {
      display: grid;
      gap: 1.25rem;
      padding: 1.5rem;
      background: var(--bg-surface);
      border: 1px solid var(--border-subtle);
      border-radius: 12px;
    }

    .detail-header {
      display: flex;
      justify-content: flex-end;
    }

    .badge-content {
      display: inline-flex;
      align-items: center;
      gap: 0.35rem;
    }

    .subsections {
      display: grid;
      gap: 0.75rem;
      padding-top: 1rem;
      border-top: 1px solid var(--border-subtle);
    }

    .subsections h2 {
      margin: 0;
      font-size: 1rem;
    }

    .section-description,
    .subsection-description {
      color: var(--text-primary);
      line-height: 1.6;
    }

    .locked-message {
      margin: 0;
      color: var(--tpi-text-secondary);
    }

    .section-description {
      padding: 0.5rem 0 1rem;
      border-bottom: 1px solid var(--border-subtle);
    }

    .subsection-list {
      display: grid;
      gap: 1rem;
    }

    .content-actions {
      display: flex;
      justify-content: center;
      padding-top: 0.25rem;
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CohortSectionDetailPageComponent {
  private readonly service = inject(SectionsService);
  private readonly facade = inject(CohortContextFacade);
  private readonly router = inject(Router);
  private readonly i18n = inject(I18nPort);

  /** Section identifier bound from the route parameter `:sectionId`. */
  readonly sectionId = input<string>();
  readonly canWrite = this.facade.canWrite;
  /** Students only reach visible sections, so the visibility badge is staff-only. */
  readonly isStudent = this.facade.isStudent;

  private readonly resource = this.service.getSectionById(() =>
    this.facade.canWrite() ? this.sectionId() : undefined,
  );
  private readonly sectionsResource = this.service.listCohortSections(
    () => this.facade.cohort()?.id ?? this.section()?.courseCohortId,
    () => 0,
    () => 50,
  );

  readonly section = computed(() => {
    if (this.resource.error()) return undefined;
    if (this.facade.canWrite()) return this.resource.value();
    // `value()` throws while the resource is in error; the page shows the error callout instead.
    const page = this.sectionsResource.hasValue() ? this.sectionsResource.value() : undefined;
    return (page?.content ?? []).find(item => item.id === this.sectionId());
  });
  /** The `h1` of the page: the section title, or a generic name while it loads or fails. */
  readonly pageTitle = computed(() => {
    this.i18n.lang();
    return this.section()?.title ?? this.i18n.t('courses.sectionDetail.breadcrumbSection');
  });
  /**
   * The section text when it is shown from `settings.content` and was written in Markdown, so it is
   * rendered as Markdown here too and not as literal `#` and `**`. A section with a summary keeps
   * showing the summary first, as before.
   */
  readonly markdownBody = computed(() => {
    const current = this.section();
    if (!current || current.description) return '';
    const { format, html } = current.settings.content;
    return format?.toUpperCase() === 'MARKDOWN' ? html : '';
  });
  readonly isLoading = computed(() =>
    this.facade.canWrite() ? this.resource.isLoading() : this.sectionsResource.isLoading(),
  );
  readonly error = computed(() =>
    this.facade.canWrite() ? this.resource.error() : this.sectionsResource.error(),
  );
  readonly visibility = computed(() => visibilityConfig(this.section()?.isVisible ?? false));
  readonly subsections = computed<readonly SectionResponse[]>(() => {
    const parentId = this.section()?.id;
    if (!parentId || this.sectionsResource.error()) return [];
    return (this.sectionsResource.value()?.content ?? [])
      .filter(section => section.parentSectionId === parentId)
      .sort((left, right) => left.orderIndex - right.orderIndex);
  });
  readonly currentDepth = computed(() => {
    const s = this.section();
    if (!s) return 1;
    let depth = 1;
    let current: SectionResponse | undefined = s;
    const all = this.sectionsResource.hasValue()
      ? (this.sectionsResource.value()?.content ?? [])
      : [];
    const byId = new Map(all.map(item => [item.id, item]));
    while (current?.parentSectionId) {
      depth++;
      current = byId.get(current.parentSectionId);
      if (!current || depth > 10) break;
    }
    return depth;
  });
  readonly isCreateSubsectionOpen = signal(false);
  readonly isCreatingSubsection = signal(false);
  readonly subsectionCreateError = signal('');
  readonly expandedSubsections = signal<ReadonlySet<string>>(new Set());

  constructor() {
    const route = inject(ActivatedRoute);
    const title = inject(Title);
    effect(() => {
      title.setTitle(this.pageTitle());
    });
    inject(BreadcrumbService).bindPageCrumbs(() => {
      this.i18n.lang();
      const cohortId =
        this.facade.cohort()?.id ??
        this.section()?.courseCohortId ??
        route.parent?.snapshot.paramMap.get('cohortId') ??
        undefined;
      return [
        {
          label: this.i18n.t('courses.nav.general'),
          path: cohortId ? `/courses/${cohortId}/general` : '/courses',
        },
        { label: this.section()?.title ?? this.i18n.t('courses.sectionDetail.breadcrumbSection') },
      ];
    });

    effect(() => {
      // The interceptor rethrows the answer as an `ApiError`: read the status with `errorStatus`.
      const status = errorStatus(this.resource.error());
      if (status === 403 || status === 404) {
        this.sectionsResource.reload();
      }
    });
  }

  isSubsectionOpen(subsectionId: string): boolean {
    return this.expandedSubsections().has(subsectionId);
  }

  setSubsectionOpen(subsectionId: string, open: boolean): void {
    const expanded = new Set(this.expandedSubsections());
    if (open) {
      expanded.add(subsectionId);
    } else {
      expanded.delete(subsectionId);
    }
    this.expandedSubsections.set(expanded);
  }

  contentActionItems(canAddSubsection: boolean): GenericMenuItem[] {
    this.i18n.lang();
    return buildContentActionItems(canAddSubsection, key => this.i18n.t(key));
  }

  handleContentAction(section: SectionResponse, item: GenericMenuItem): void {
    if (item.id === 'add-resource') {
      this.openResourceUpload(section);
      return;
    }
    if (item.id === 'add-repository') {
      this.openRepositoryBoard(section);
      return;
    }
    if (item.id === 'add-subsection' && this.currentDepth() < 5) {
      this.openCreateSubsection();
    }
  }

  openCreateSubsection(): void {
    if (!this.canWrite() || !this.section() || this.currentDepth() >= 5) return;
    this.subsectionCreateError.set('');
    this.isCreateSubsectionOpen.set(true);
  }

  closeCreateSubsection(): void {
    if (!this.isCreatingSubsection()) this.isCreateSubsectionOpen.set(false);
  }

  createSubsection(value: SectionFormValue): void {
    const parent = this.section();
    if (!parent || this.isCreatingSubsection()) return;
    const payload: CreateSectionRequest = {
      title: value.title,
      description: value.description,
      isVisible: value.isVisible,
      parentSectionId: parent.id,
    };
    this.isCreatingSubsection.set(true);
    this.subsectionCreateError.set('');
    this.service
      .createSection(parent.courseCohortId, payload)
      .pipe(finalize(() => this.isCreatingSubsection.set(false)))
      .subscribe({
        next: () => {
          this.isCreateSubsectionOpen.set(false);
          this.sectionsResource.reload();
        },
        error: (error: unknown) =>
          this.subsectionCreateError.set(
            userErrorMessage(
              error,
              this.i18n,
              this.i18n.t('courses.sectionDetail.createSubsectionError'),
            ),
          ),
      });
  }

  /** Opens the resource assistant over this page, in the unit of the selected section. */
  openResourceUpload(section: SectionResponse): void {
    this.resourceContainers()
      .find(container => container.courseSectionId() === section.id)
      ?.addContent();
  }

  /** Section or subsection whose repository side sheet is open; null when it is closed. */
  readonly repositorySection = signal<SectionResponse | null>(null);
  private readonly resourceContainers = viewChildren(SectionResourcesContainerComponent);

  /** «Repositorio de GitHub»: chooses what students see of a repository in a side sheet. */
  openRepositoryBoard(section: SectionResponse): void {
    this.repositorySection.set(section);
  }

  /** The side sheet published, saved or was discarded: close it and show what changed. */
  onRepositoryFinished(): void {
    this.repositorySection.set(null);
    this.reload();
    for (const container of this.resourceContainers()) container.contentsResource.reload();
  }

  openInRoadmap(): void {
    const sec = this.section();
    const cohortId = this.facade.cohort()?.id ?? sec?.courseCohortId;
    if (cohortId && sec) {
      const rawRoadmap: unknown = this.router.parseUrl(this.router.url).queryParams['roadmap'];
      const roadmapId = typeof rawRoadmap === 'string' && rawRoadmap ? rawRoadmap : undefined;
      const queryParams = roadmapId ? { roadmap: roadmapId } : undefined;
      void this.router.navigate(['/roadmap/play', cohortId, sec.id], { queryParams });
    }
  }

  /** Reloads whatever failed: staff read the section itself, students the list it comes from. */
  reload(): void {
    if (this.facade.canWrite()) this.resource.reload();
    else this.sectionsResource.reload();
  }

  goToCourses(): void {
    void this.router.navigate(['/courses']);
  }
}
