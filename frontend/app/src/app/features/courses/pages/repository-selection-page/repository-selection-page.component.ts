import { NgTemplateOutlet } from '@angular/common';
import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  ElementRef,
  inject,
  Injector,
  afterNextRender,
  input,
  output,
  signal,
  untracked,
} from '@angular/core';
import { Router } from '@angular/router';

import { Observable, finalize } from 'rxjs';

import {
  GenericButton,
  GenericCallout,
  GenericCard,
  GenericConfirmModal,
  GenericInput,
  GenericTabItem,
  GenericTabs,
} from '@2026-p4-fe/ui';

import { FormSkeletonComponent } from '../../../../core/ui/form-skeleton/form-skeleton.component';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { PageComponent } from '../../../../core/layout/page/page.component';
import { ToastService } from '../../../../core/services/toast.service';
import { HelpHintComponent } from '../../../../core/ui/help-hint/help-hint.component';
import type { HelpTopic } from '../../../../core/ui/help-hint/help-hint.models';
import { safeReturnUrl } from '../../../../core/utils/safe-return-url';
import { scrollPageToTop } from '../../../../core/utils/scroll-to-top';
import { LeaveConfirmable } from '../../../../core/guards/unsaved-changes.guard';
import { CohortContextFacade } from '../../data-access/cohort-context.facade';
import { cohortDisplayName } from '../../data-access/cohort-settings.models';
import {
  CONTENT_TITLE_MAX_LENGTH,
  CONTENT_URL_MAX_LENGTH,
  CourseContent,
  formatFileSize,
  isPrivateRepository,
  validateGithubRepositoryUrl,
  validateGithubToken,
} from '../../data-access/course-content.models';
import { CourseContentService } from '../../data-access/course-content.service';
import { courseCodeMessage, errorCode, errorStatus } from '../../data-access/http-error.utils';
import {
  RepositoryPreview,
  RepositorySelectionRules,
  allFiles,
  filesSelectedBy,
  repositoryTree,
  rulesFor,
  sameSelection,
  selectedEntries,
  selectionSummary,
} from '../../data-access/repository-selection.models';
import { SectionsService } from '../../data-access/sections.service';
import { RepositoryTreePickerComponent } from '../../ui/repository-tree-picker/repository-tree-picker.component';
import { withSubsections } from '../../../roadmap/data-access/roadmap/roadmap.models';
import { RoadmapStore } from '../../../roadmap/data-access/roadmap/roadmap.store';

/** Backend codes that mean the repository is private (or its token is missing or wrong). */
const PRIVATE_REPOSITORY_CODES: readonly string[] = [
  'COURSE_REPOSITORY_NOT_FOUND',
  'COURSE_REPOSITORY_TOKEN_REQUIRED',
  'COURSE_REPOSITORY_TOKEN_REJECTED',
];

type BoardTab = 'chosen' | 'student';

/** Marks, in the pending exit, that the way out is closing the drawer, not a route. */
const EMBEDDED_EXIT = '#embedded';

/**
 * "Repositorio de GitHub" of a section: the professor points to a repository, sees its whole tree,
 * checks what students may see and publishes only that. With `contentId` it changes what a
 * published repository shows, at the commit it is pinned to. Nothing is created or changed until
 * the professor confirms; the token of a private repository lives only in this page. Without
 * `sectionId` the repository belongs to the course itself, as the materials of a unit that exists
 * only in its roadmap.
 */
@Component({
  selector: 'app-repository-selection-page',
  standalone: true,
  imports: [
    FormSkeletonComponent,
    GenericButton,
    GenericCallout,
    GenericCard,
    GenericConfirmModal,
    GenericInput,
    GenericTabs,
    HelpHintComponent,
    NgTemplateOutlet,
    PageComponent,
    RepositoryTreePickerComponent,
    TPipe,
  ],
  templateUrl: './repository-selection-page.component.html',
  styleUrl: './repository-selection-page.component.css',
  host: {
    '(window:beforeunload)': 'onBeforeUnload($event)',
    '[class.embedded]': 'embedded()',
    // As a page it takes the whole window, like the challenge and content pages.
    '[attr.data-hide-course-header]': 'embedded() ? null : ""',
    '[attr.data-hide-course-nav]': 'embedded() ? null : ""',
  },
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class RepositorySelectionPageComponent implements LeaveConfirmable {
  private readonly sectionsService = inject(SectionsService);
  private readonly contents = inject(CourseContentService);
  private readonly facade = inject(CohortContextFacade);
  private readonly router = inject(Router);
  private readonly i18n = inject(I18nPort);
  private readonly toast = inject(ToastService);
  private readonly injector = inject(Injector);
  /**
   * The roadmap of the course, when the host provides one: a repository published here always gets
   * its reading node, so it never stays in the section as a loose resource. The store is
   * app-wide but needs the roadmap providers of the route, so it is looked up and may be absent.
   */
  private roadmapStore(): RoadmapStore | null {
    try {
      return this.injector.get(RoadmapStore);
    } catch {
      return null;
    }
  }
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);

  readonly sectionId = input<string>();
  readonly cohortId = input<string>();
  /** Optional secondary roadmap id when opened from a non-primary roadmap. */
  readonly roadmapId = input<string>();
  /** Optional roadmap unit id to attach the published repository's reading node to. */
  readonly nodeUnitId = input<string>();
  /** The published repository to change; absent to publish a new one. */
  readonly contentId = input<string>();
  /** The page the professor came from, to go back to it. */
  readonly returnUrl = input<string>();
  /** Shown inside a drawer of the course page: it closes itself instead of navigating away. */
  readonly embedded = input(false);
  /** Shown inside a node editor tab: its host owns navigation and the save action. */
  readonly inline = input(false);
  /** The panel is done (published, saved or discarded): the host closes the drawer. */
  readonly finished = output<void>();
  /** The inline host can continue to the next tab after the repository selection is saved. */
  readonly saved = output<void>();
  /** The inline host can discard its pending follow-up when this save cannot complete. */
  readonly saveFailed = output<void>();

  /** Help button beside the page title: what the page does and that nothing changes until confirmed. */
  protected readonly helpTopic: HelpTopic = {
    id: 'repositorySelection',
    titleKey: 'courses.repositorySelection.title',
    stepKeys: ['courses.repositorySelection.helpStep1', 'courses.repositorySelection.helpStep2'],
  };
  /** Help button beside the repository link: an example of the link and which commit is published. */
  protected readonly urlHelpTopic: HelpTopic = {
    id: 'repositoryUrl',
    titleKey: 'courses.repositorySelection.urlLabel',
    stepKeys: ['courses.repositorySelection.urlHint'],
  };
  protected readonly titleMaxLength = CONTENT_TITLE_MAX_LENGTH;
  readonly titleHint = computed(() => `${this.title().length} / ${this.titleMaxLength}`);

  readonly resource = this.sectionsService.getSectionById(() => this.sectionId());
  readonly section = computed(() => (this.resource.hasValue() ? this.resource.value() : undefined));
  /** Course the repository is published in: its section's, or the route's when it has no section. */
  private readonly courseCohortId = computed(() =>
    this.sectionId() ? this.section()?.courseCohortId : this.cohortId(),
  );
  readonly canWrite = this.facade.canWriteContentRepository;
  readonly editing = computed(() => !!this.contentId());

  /** The materials where the repository lives, only to find the one being changed. */
  private readonly sectionContents = this.contents.listContents(
    () => (this.editing() ? this.courseCohortId() : undefined),
    () => this.section()?.id,
    undefined,
    { quiet: true },
  );
  /** The repository being changed could not be looked up: the form cannot be shown. */
  readonly editedLoadFailed = computed(() => this.editing() && !!this.sectionContents.error());
  readonly edited = computed<CourseContent | null>(() => {
    const items = this.sectionContents.hasValue() ? (this.sectionContents.value() ?? []) : [];
    const match = items.find(item => item.id === this.contentId());
    return match?.type === 'GITHUB_REPO' ? match : null;
  });
  readonly loadingEdited = computed(
    () => this.editing() && this.sectionContents.isLoading() && !this.edited(),
  );
  readonly editedMissing = computed(
    () => this.editing() && this.sectionContents.hasValue() && !this.edited(),
  );

  private readonly courseName = computed(() => {
    this.i18n.lang();
    const cohort = this.facade.cohort();
    return cohort ? cohortDisplayName(cohort) : '';
  });
  /** Where the repository goes: «Course · Section», above the title. */
  readonly context = computed(() =>
    [this.courseName(), this.section()?.title ?? ''].filter(part => !!part.trim()).join(' · '),
  );
  /** The way back as an address with its query and its fragment, so the course opens where it was. */
  readonly backLink = computed(() => this.router.parseUrl(this.exitUrl()));
  /** The `h1`: publishing a repository, or changing what a published one shows. */
  readonly pageTitle = computed(() => {
    this.i18n.lang();
    return this.i18n.t(
      this.editing()
        ? 'courses.repositorySelection.editTitle'
        : 'courses.repositorySelection.title',
    );
  });

  // ---- 1. The repository.
  readonly title = signal('');
  readonly url = signal('');
  /** Token of a private repository; never stored, and cleared once the page is done. */
  readonly token = signal('');
  readonly triedToLoad = signal(false);
  /** A published private repository needs the token again; a new one may need it. */
  readonly needsToken = computed(() => {
    const edited = this.edited();
    return edited ? isPrivateRepository(edited) : false;
  });
  /**
   * A new repository is tried without a token first. The token field appears only once the
   * backend says the repository is private: GitHub answers «not found» for a private repository
   * read without a token, or asks for / rejects the token.
   */
  readonly requiresToken = signal(false);
  /** The token field, its hint and the link to create one are shown only for a private repository. */
  readonly showsToken = computed(() => this.needsToken() || this.requiresToken());
  readonly urlError = computed(() => {
    if (this.editing() || !this.triedToLoad()) return '';
    const key = validateGithubRepositoryUrl(this.url());
    return key ? this.i18n.t(key, { maxLength: CONTENT_URL_MAX_LENGTH }) : '';
  });
  readonly tokenError = computed(() => {
    if (!this.triedToLoad() || !this.showsToken()) return '';
    const value = this.token().trim();
    if (this.needsToken() && !value) {
      return this.i18n.t('courses.repositorySelection.tokenRequired');
    }
    const key = validateGithubToken(value);
    return key ? this.i18n.t(key) : '';
  });

  // ---- 2. The tree and what is chosen of it.
  readonly preview = signal<RepositoryPreview | null>(null);
  readonly loadingPreview = signal(false);
  readonly previewError = signal('');
  /** Rules the published repository has, once read. */
  private readonly savedRules = signal<RepositorySelectionRules | null>(null);
  readonly selected = signal<ReadonlySet<string>>(new Set());
  /** What was chosen when the tree arrived, to tell when the professor changed something. */
  private readonly initialSelected = signal<ReadonlySet<string>>(new Set());
  readonly tree = computed(() => repositoryTree(this.preview()?.entries ?? []));
  readonly studentTree = computed(() =>
    repositoryTree(selectedEntries(this.preview()?.entries ?? [], this.selected())),
  );
  readonly summary = computed(() =>
    selectionSummary(this.preview()?.entries ?? [], this.selected()),
  );
  readonly rules = computed(() => rulesFor(this.tree(), this.selected()));
  readonly repositoryName = computed(() => {
    const repository = this.preview()?.repository ?? this.edited()?.repository;
    return repository ? `${repository.owner}/${repository.name}` : '';
  });

  readonly activeTab = signal<BoardTab>('chosen');
  readonly tabs = computed<GenericTabItem[]>(() => {
    this.i18n.lang();
    return [
      { id: 'chosen', label: this.i18n.t('courses.repositorySelection.chosenTab') },
      { id: 'student', label: this.i18n.t('courses.repositorySelection.studentTab') },
    ];
  });

  // ---- 3. Publishing.
  readonly saving = signal(false);
  readonly saveError = signal('');
  private readonly triedToSave = signal(false);
  readonly titleError = computed(() => {
    if (this.editing() || !this.triedToSave()) return '';
    const trimmed = this.title().trim();
    if (!trimmed) return this.i18n.t('courses.repositorySelection.titleRequired');
    if (trimmed.length > this.titleMaxLength) {
      return this.i18n.t('courses.sectionForm.errors.titleLength', { max: this.titleMaxLength });
    }
    return '';
  });
  readonly canSave = computed(
    () =>
      !!this.preview() &&
      this.summary().files > 0 &&
      !this.saving() &&
      (this.editing() ? !this.sameAsSaved() : true),
  );
  private readonly sameAsSaved = computed(() =>
    sameSelection(this.selected(), this.initialSelected()),
  );

  private readonly isLeaveConfirmationOpen = signal(false);
  readonly leaveConfirmationOpen = this.isLeaveConfirmationOpen.asReadonly();
  private pendingLeaveUrl: string | null = null;
  private leaveAllowed = false;
  /** Work is held once something is typed or chosen and not yet published. */
  readonly hasUnsavedChanges = computed(() => {
    if (this.editing()) return !!this.preview() && !this.sameAsSaved();
    return !!this.preview() || !!this.title().trim() || !!this.url().trim();
  });

  constructor() {
    // As a page it has its own roadmap store: open the course so the node can be created.
    effect(() => {
      const cohortId = this.courseCohortId();
      const roadmapId = this.roadmapId();
      if (cohortId && !this.embedded()) {
        untracked(() => {
          const store = this.roadmapStore();
          if (!store) return;
          if (roadmapId) store.open(cohortId, roadmapId);
          else store.ensureOpen(cohortId);
        });
      }
    });
    // The shell scrolls inside, so a page opened from a long one would keep its scroll: the page
    // starts at its top, and again once it has loaded and grown.
    effect(() => {
      this.resource.isLoading();
      if (this.embedded()) return;
      untracked(() =>
        afterNextRender(() => scrollPageToTop(this.host.nativeElement), {
          injector: this.injector,
        }),
      );
    });
    // A published public repository shows its tree as soon as it is found.
    effect(() => {
      const edited = this.edited();
      if (!edited || this.preview() || this.loadingPreview() || this.previewError()) return;
      if (!isPrivateRepository(edited)) this.loadPreview();
    });
  }

  /** Reads the whole tree of the repository: the published commit when changing one. */
  loadPreview(): void {
    this.triedToLoad.set(true);
    const cohortId = this.courseCohortId();
    const externalUrl = this.editing() ? this.edited()?.externalUrl : this.url().trim();
    if (!cohortId || !externalUrl || this.urlError() || this.tokenError()) return;
    const token = (this.showsToken() ? this.token().trim() : '') || undefined;
    this.loadingPreview.set(true);
    this.previewError.set('');
    const requestedUrl = this.url();
    this.contents
      .previewRepository(cohortId, externalUrl, token)
      .pipe(finalize(() => this.loadingPreview.set(false)))
      .subscribe({
        next: preview => {
          // An answer for a link the professor already changed is not this repository's tree.
          if (this.url() !== requestedUrl) return;
          this.showPreview(preview);
        },
        error: (error: unknown) => {
          if (this.url() !== requestedUrl) return;
          this.previewError.set(
            this.errorMessage(error, 'courses.repositorySelection.previewError'),
          );
          this.revealTokenIfPrivate(error);
        },
      });
  }

  /**
   * Another link is another repository: the tree, what was chosen and the error of the previous
   * one go away, so a public repository read before never stays on screen for a private one. The
   * token goes too: it was for the other repository, and the field hides again until the new one
   * says it is private.
   */
  changeUrl(value: string): void {
    if (value === this.url()) return;
    this.url.set(value);
    if (this.editing()) return;
    this.preview.set(null);
    this.selected.set(new Set());
    this.initialSelected.set(new Set());
    this.previewError.set('');
    this.requiresToken.set(false);
    this.token.set('');
  }

  selectAll(): void {
    this.selected.set(new Set(allFiles(this.preview()?.entries ?? [])));
  }

  selectNone(): void {
    this.selected.set(new Set());
  }

  selectTab(id: string): void {
    if (id === 'chosen' || id === 'student') this.activeTab.set(id);
  }

  /** The size of what is chosen, in the same units as the files. */
  readonly chosenSize = computed(() => formatFileSize(this.summary().bytes));

  save(): void {
    this.triedToSave.set(true);
    const cohortId = this.courseCohortId();
    if (!cohortId || !this.canSave() || this.titleError()) {
      this.saveFailed.emit();
      return;
    }
    this.saving.set(true);
    this.saveError.set('');
    // Only a repository that asked for it gets the token, as in the preview: a public one never.
    const token = (this.showsToken() ? this.token().trim() : '') || undefined;
    const rules = this.rules();
    const contentId = this.contentId();
    const request: Observable<CourseContent> = contentId
      ? this.contents.updateRepositorySelection(contentId, rules, token)
      : this.contents.publish(
          cohortId,
          {
            type: 'GITHUB_REPO',
            title: this.title().trim(),
            url: this.url().trim(),
            ...(token ? { repositoryToken: token } : {}),
            includePaths: rules.includePaths,
          },
          this.sectionId(),
        );
    request.pipe(finalize(() => this.saving.set(false))).subscribe({
      next: published => {
        this.token.set('');
        this.toast.success(
          this.i18n.t(
            contentId
              ? 'courses.repositorySelection.updated'
              : 'courses.repositorySelection.published',
          ),
        );
        if (this.inline()) {
          this.savedRules.set(rules);
          this.initialSelected.set(new Set(this.selected()));
          this.saved.emit();
          return;
        }
        const finish = (): void => {
          this.leaveAllowed = true;
          this.exit();
        };
        if (contentId) finish();
        else this.createReadingNode(published, finish);
      },
      error: (error: unknown) => {
        this.saveError.set(this.errorMessage(error, 'courses.repositorySelection.saveError'));
        this.saveFailed.emit();
      },
    });
  }

  cancel(): void {
    this.requestClose();
  }

  /**
   * A repository of a section is a reading of its unit: the node is created right after it is
   * published, linked to it. Without a roadmap open (or a unit for the section) there is nothing to
   * link, and the repository is only published, as before.
   */
  private createReadingNode(content: CourseContent, done: () => void): void {
    const store = this.roadmapStore();
    const sectionId = this.sectionId();
    const explicitUnitId = this.nodeUnitId();
    if (!store || (!sectionId && !explicitUnitId)) {
      done();
      return;
    }
    // A unit or a zone: the roadmap keeps a subsection inside its unit.
    const unitOfSection = (): string | undefined =>
      sectionId
        ? withSubsections(store.sections()).find(section => section.courseSectionId === sectionId)
            ?.id
        : undefined;
    const create = (unitId: string): void =>
      store.addActivityAfterPrevious(
        unitId,
        { name: content.title, type: 'theory', isMandatory: true, contentId: content.id },
        () => done(),
        () => {
          this.toast.error(this.i18n.t('courses.repositorySelection.nodeNotCreated'));
          done();
        },
      );
    const unitId = explicitUnitId ?? unitOfSection();
    if (unitId) {
      create(unitId);
      return;
    }
    // A section created a moment ago has no unit yet: Courses is synced once to bring it in.
    store.syncSections({
      quiet: true,
      includeSecondary: true,
      onOk: () => {
        const synced = unitOfSection();
        if (synced) create(synced);
        else done();
      },
      onError: () => done(),
    });
  }

  /** Looks the repository being changed up again after a failed read. */
  reloadEdited(): void {
    this.sectionContents.reload();
  }

  /**
   * Leaves the panel. A drawer asks first when there is unsaved work (the route guard does it for
   * the page); either way it ends by going back to where the professor came from.
   */
  requestClose(): void {
    if (this.embedded() && !this.leaveAllowed && this.hasUnsavedChanges()) {
      this.pendingLeaveUrl = EMBEDDED_EXIT;
      this.isLeaveConfirmationOpen.set(true);
      return;
    }
    this.exit();
  }

  /** The panel is done: close the drawer, or navigate back when it is a page. */
  private exit(): void {
    if (this.embedded()) {
      this.finished.emit();
      return;
    }
    void this.router.navigateByUrl(this.exitUrl());
  }

  /** Holds a navigation back while the page has unsaved work and asks first. */
  canLeave(targetUrl: string): boolean {
    if (this.leaveAllowed || !this.hasUnsavedChanges()) return true;
    this.pendingLeaveUrl = targetUrl;
    this.isLeaveConfirmationOpen.set(true);
    return false;
  }

  confirmLeave(): void {
    const target = this.pendingLeaveUrl;
    this.pendingLeaveUrl = null;
    this.isLeaveConfirmationOpen.set(false);
    if (target === null) return;
    this.leaveAllowed = true;
    if (target === EMBEDDED_EXIT) {
      this.finished.emit();
      return;
    }
    void this.router.navigateByUrl(target).then(navigated => {
      if (!navigated) this.leaveAllowed = false;
    });
  }

  cancelLeave(): void {
    this.pendingLeaveUrl = null;
    this.isLeaveConfirmationOpen.set(false);
  }

  /** Asks the browser to confirm closing or reloading the tab with unsaved work. */
  onBeforeUnload(event: BeforeUnloadEvent): void {
    if (!this.leaveAllowed && this.hasUnsavedChanges()) event.preventDefault();
  }

  /** Shows the token field when the failure means «private» and moves focus to it. */
  private revealTokenIfPrivate(error: unknown): void {
    const code = errorCode(error);
    if (code === null || !PRIVATE_REPOSITORY_CODES.includes(code)) return;
    const wasHidden = !this.showsToken();
    this.requiresToken.set(true);
    if (!wasHidden) return;
    afterNextRender(
      () =>
        this.host.nativeElement.querySelector<HTMLInputElement>('input[type="password"]')?.focus(),
      { injector: this.injector },
    );
  }

  /** A new repository starts with everything chosen; a published one with what it publishes. */
  private showPreview(preview: RepositoryPreview): void {
    const contentId = this.contentId();
    if (!contentId) {
      this.applyPreview(preview, new Set(allFiles(preview.entries)));
      return;
    }
    const saved = this.savedRules();
    if (saved) {
      this.applyPreview(preview, filesSelectedBy(preview.entries, saved));
      return;
    }
    this.loadingPreview.set(true);
    this.contents
      .repositorySelection(contentId)
      .pipe(finalize(() => this.loadingPreview.set(false)))
      .subscribe({
        next: rules => {
          this.savedRules.set(rules);
          this.applyPreview(preview, filesSelectedBy(preview.entries, rules));
        },
        error: (error: unknown) =>
          this.previewError.set(
            this.errorMessage(error, 'courses.repositorySelection.previewError'),
          ),
      });
  }

  private applyPreview(preview: RepositoryPreview, selected: Set<string>): void {
    this.preview.set(preview);
    this.selected.set(selected);
    this.initialSelected.set(new Set(selected));
  }

  /**
   * The text of the backend code, or this screen's own text: never the backend detail. A 5xx
   * without a course code comes from the gateway: the link and the token are not to blame.
   */
  private errorMessage(error: unknown, fallbackKey: string): string {
    const known = courseCodeMessage(error, this.i18n);
    if (known) return known;
    if (errorStatus(error) >= 500) {
      return this.i18n.t('courses.repositorySelection.serviceUnavailable');
    }
    return this.i18n.t(fallbackKey);
  }

  /** Back to where the professor came from, or to the course content. */
  private exitUrl(): string {
    const back = safeReturnUrl(this.returnUrl() ?? null);
    if (back) return back;
    const cohortId = this.courseCohortId() ?? this.facade.cohort()?.id;
    return cohortId ? `/courses/${cohortId}/general` : '/courses';
  }
}
