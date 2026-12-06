import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  inject,
  input,
  signal,
} from '@angular/core';
import { rxResource } from '@angular/core/rxjs-interop';
import { FormsModule } from '@angular/forms';
import { Router } from '@angular/router';
import { EditorComponent, TINYMCE_SCRIPT_SRC } from '@tinymce/tinymce-angular';
import { finalize } from 'rxjs';

import {
  GenericButton,
  GenericCallout,
  GenericCard,
  GenericConfirmModal,
  GenericFileModal,
  GenericIcon,
  GenericInput,
  GenericSegmented,
  GenericSegmentedOption,
  GenericSpinner,
  GenericTitle,
  ThemeService,
} from '@2026-p4-fe/ui';

import { FormSkeletonComponent } from '../../../../core/ui/form-skeleton/form-skeleton.component';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { ToastService } from '../../../../core/services/toast.service';
import { safeReturnUrl } from '../../../../core/utils/safe-return-url';
import { LeaveConfirmable } from '../../../../core/guards/unsaved-changes.guard';
import { BackLinkComponent } from '../../../../shared/ui/back-link/back-link.component';
import { MonacoEditorComponent } from '../../../challenges/practical-challenges/ui/monaco/monaco-editor.component';
import { CohortContextFacade } from '../../data-access/cohort-context.facade';
import { CONTENT_TITLE_MAX_LENGTH } from '../../data-access/course-content.models';
import { CourseContentService } from '../../data-access/course-content.service';
import {
  CourseHtmlPageService,
  HtmlPageReplaceError,
} from '../../data-access/course-html-page.service';
import {
  HTML_PAGE_MAX_BYTES,
  HtmlPageRemovals,
  htmlPageBytes,
  htmlPageFragment,
  isHtmlPage,
  removalCount,
  sanitizeHtmlPage,
} from '../../data-access/html-page';
import {
  courseCodeMessage,
  errorStatus,
  userErrorMessage,
} from '../../data-access/http-error.utils';
import { SectionsService } from '../../data-access/sections.service';

/**
 * Height of the visual editor: 65% of the window, between 360 and 720 px, the same `clamp()` the
 * stylesheet gives the code editor. TinyMCE only takes a fixed height.
 */
function workspaceHeightPx(): number {
  return Math.min(720, Math.max(360, Math.round(window.innerHeight * 0.65)));
}

/**
 * "Código HTML" of a section: the professor writes or loads an HTML page with the same editor as
 * the section description (with its source code view), sees it as the students will while typing,
 * and saves it as an extra of the section, never a roadmap node. With `contentId` it edits a saved
 * page: its code comes already loaded, and saving replaces it with the new version in the same
 * section. Without `sectionId` the page belongs to the course itself, as the materials of a unit
 * that exists only in its roadmap. No JavaScript: see `html-page.ts`.
 */
@Component({
  selector: 'app-section-html-page-editor-page',
  standalone: true,
  imports: [
    FormSkeletonComponent,
    BackLinkComponent,
    EditorComponent,
    FormsModule,
    GenericButton,
    GenericCallout,
    GenericCard,
    GenericConfirmModal,
    GenericFileModal,
    GenericIcon,
    GenericInput,
    GenericSegmented,
    GenericSpinner,
    GenericTitle,
    MonacoEditorComponent,
    TPipe,
  ],
  providers: [{ provide: TINYMCE_SCRIPT_SRC, useValue: '/tinymce/tinymce.min.js' }],
  templateUrl: './section-html-page-editor-page.component.html',
  styleUrl: './section-html-page-editor-page.component.css',
  host: { '(window:beforeunload)': 'onBeforeUnload($event)' },
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class SectionHtmlPageEditorPageComponent implements LeaveConfirmable {
  private readonly sectionsService = inject(SectionsService);
  private readonly pages = inject(CourseHtmlPageService);
  private readonly contents = inject(CourseContentService);
  private readonly facade = inject(CohortContextFacade);
  private readonly router = inject(Router);
  private readonly i18n = inject(I18nPort);
  private readonly toast = inject(ToastService);
  private readonly theme = inject(ThemeService);

  readonly sectionId = input<string>();
  readonly cohortId = input<string>();
  /** The saved page to edit; absent for a new one. */
  readonly contentId = input<string>();
  /** The page the professor came from, to go back to it. */
  readonly returnUrl = input<string>();

  protected readonly titleMaxLength = CONTENT_TITLE_MAX_LENGTH;
  protected readonly maxKb = Math.round(HTML_PAGE_MAX_BYTES / 1024);
  /** Largest file the picker takes: a full document shrinks once its head is dropped. */
  protected readonly pickerMaxMb = Math.ceil((HTML_PAGE_MAX_BYTES * 2) / (1024 * 1024));
  protected readonly maxSizeHint = (mb: number): string =>
    this.i18n.t('courses.htmlPage.picker.maxSize', { mb });
  protected readonly rejectionMessage = (name: string, mb: number): string =>
    this.i18n.t('courses.htmlPage.picker.rejectionMessage', { name, mb });

  readonly resource = this.sectionsService.getSectionById(() => this.sectionId());
  readonly section = computed(() => (this.resource.hasValue() ? this.resource.value() : undefined));
  /** Course the page is saved in: its section's, or the route's when it has no section. */
  private readonly courseCohortId = computed(() =>
    this.sectionId() ? this.section()?.courseCohortId : this.cohortId(),
  );
  readonly canWrite = this.facade.canWrite;
  readonly backUrl = computed(() => safeReturnUrl(this.returnUrl() ?? null));
  readonly editing = computed(() => !!this.contentId());

  /** The materials where the page lives, only to find the title of the page being edited. */
  private readonly sectionContents = this.contents.listContents(
    () => (this.editing() ? this.courseCohortId() : undefined),
    () => this.section()?.id,
    undefined,
    { quiet: true },
  );
  private readonly editedContent = computed(() => {
    const id = this.contentId();
    const items = this.sectionContents.hasValue() ? (this.sectionContents.value() ?? []) : [];
    const match = items.find(item => item.id === id);
    return match && isHtmlPage(match) ? match : null;
  });
  /** The saved code of the page being edited. */
  private readonly savedSource = rxResource({
    params: () => (this.editedContent() ? this.contentId() : undefined),
    stream: ({ params }) => this.pages.source(params),
  });
  /** Title and code as they were saved, once loaded: the base of an edit. */
  private readonly original = signal<{ title: string; html: string } | null>(null);
  readonly loadingPage = computed(
    () => this.editing() && this.original() === null && !this.pageFailed(),
  );
  readonly pageFailed = computed(
    () =>
      this.editing() &&
      (this.sectionContents.status() === 'error' ||
        this.savedSource.status() === 'error' ||
        (this.sectionContents.hasValue() && !this.editedContent())),
  );
  /** Where the page goes: its section, above the title (the course layout already names the course). */
  readonly context = computed(() => (this.section()?.title ?? '').trim());
  /** The back link: the same place Cancel goes to, as a route without its query. */
  readonly backLink = computed(() => this.exitUrl().split(/[?#]/)[0]);

  readonly title = signal('');
  /**
   * How the page is written: as code, where pasted HTML is taken as HTML (the default, since a
   * pasted page is the usual case), or with the visual editor.
   */
  readonly mode = signal<'code' | 'visual'>('code');
  readonly modeOptions = computed<GenericSegmentedOption[]>(() => {
    this.i18n.lang();
    return [
      { value: 'code', label: this.i18n.t('courses.htmlPage.modeCode') },
      { value: 'visual', label: this.i18n.t('courses.htmlPage.modeVisual') },
    ];
  });
  protected readonly monacoTheme = computed(() =>
    this.theme.theme() === 'dark' ? 'vs-dark' : 'vs',
  );
  /** What the editor holds: the body of the page, as HTML. */
  readonly html = signal('');
  readonly saving = signal(false);
  readonly saveError = signal('');
  /** The title error shows once the professor tried to save. */
  readonly triedToSave = signal(false);
  readonly fileError = signal('');
  /** Whether the kit's file picker is open. */
  readonly filePickerOpen = signal(false);

  readonly titleError = computed(() => {
    if (!this.triedToSave()) return '';
    const title = this.title().trim();
    if (!title) return this.i18n.t('courses.htmlPage.titleRequired');
    return title.length > CONTENT_TITLE_MAX_LENGTH
      ? this.i18n.t('courses.htmlPage.titleTooLong', { max: CONTENT_TITLE_MAX_LENGTH })
      : '';
  });

  private readonly sanitized = computed(() => sanitizeHtmlPage(this.html()));
  readonly removed = computed<HtmlPageRemovals>(() => this.sanitized().removed);
  readonly hasRemovals = computed(() => removalCount(this.removed()) > 0);
  readonly isEmpty = computed(() => !this.sanitized().html.replace(/<[^>]*>|&nbsp;|\s/g, ''));
  readonly tooLarge = computed(() => htmlPageBytes(this.sanitized().html) > HTML_PAGE_MAX_BYTES);
  readonly sizeKb = computed(() =>
    Math.max(1, Math.ceil(htmlPageBytes(this.sanitized().html) / 1024)),
  );

  readonly canSave = computed(
    () =>
      this.canWrite() &&
      !!this.courseCohortId() &&
      !this.saving() &&
      !this.isEmpty() &&
      !this.tooLarge() &&
      (!this.editing() || this.original() !== null),
  );

  /**
   * Editor events that hand its HTML over. Besides typing, pasting (`ExecCommand`), the «Código
   * fuente» dialog (`SetContent`) and every new undo step, so the form follows all of them.
   */
  protected readonly modelEvents = 'change input undo redo keyup ExecCommand SetContent AddUndo';

  readonly editorConfig: Record<string, unknown> = {
    base_url: '/tinymce',
    suffix: '.min',
    skin: 'oxide-dark',
    content_css: 'default',
    height: workspaceHeightPx(),
    min_height: 360,
    menubar: 'edit view insert format tools table help',
    plugins: [
      'advlist',
      'anchor',
      'autolink',
      'charmap',
      'code',
      'codesample',
      'directionality',
      'fullscreen',
      'help',
      'image',
      'insertdatetime',
      'link',
      'lists',
      'media',
      'nonbreaking',
      'searchreplace',
      'table',
      'visualblocks',
      'visualchars',
      'wordcount',
    ],
    toolbar:
      'undo redo | code | blocks fontsize | bold italic underline strikethrough | ' +
      'forecolor backcolor | alignleft aligncenter alignright alignjustify | ' +
      'bullist numlist outdent indent | link image table codesample charmap hr | ' +
      'removeformat fullscreen help',
    toolbar_mode: 'sliding',
    browser_spellcheck: true,
    link_default_target: '_blank',
    paste_data_images: true,
    promotion: false,
    branding: false,
    // Keep the page as written: style blocks, classes and inline styles survive the editor.
    valid_children: '+body[style]',
    extended_valid_elements: 'style[type|media]',
    convert_urls: false,
    entity_encoding: 'raw',
    // The editor never runs or keeps anything that the page could not run either.
    invalid_elements: 'script,noscript,iframe,frame,frameset,object,embed,applet,base',
  };

  private readonly isLeaveConfirmationOpen = signal(false);
  readonly leaveConfirmationOpen = this.isLeaveConfirmationOpen.asReadonly();
  private pendingLeaveUrl: string | null = null;
  private leaveAllowed = false;
  /** A new page holds work once something is written; an edit, once it differs from the saved one. */
  readonly hasUnsavedChanges = computed(() => {
    const original = this.original();
    if (!this.editing()) return !!this.title().trim() || !this.isEmpty();
    if (!original) return false;
    return (
      this.title().trim() !== original.title.trim() ||
      collapse(this.sanitized().html) !== collapse(sanitizeHtmlPage(original.html).html)
    );
  });

  constructor() {
    // The saved page fills the form once, as soon as its code arrives.
    effect(() => {
      const content = this.editedContent();
      if (!content || !this.savedSource.hasValue() || this.original() !== null) return;
      const html = this.savedSource.value();
      this.original.set({ title: content.title, html });
      this.title.set(content.title);
      this.html.set(html);
    });
  }

  setMode(value: string): void {
    if (value === 'code' || value === 'visual') this.mode.set(value);
  }

  setHtml(value: string): void {
    this.html.set(value ?? '');
  }

  /** Loads an .html file into the editor; the title comes from the file when there is none. */
  /** A file was chosen in the picker: it closes and the page is read from that file. */
  pickFile(files: File[]): void {
    if (!files.length) return;
    this.filePickerOpen.set(false);
    void this.loadFile(files[0]);
  }

  async loadFile(file: File | undefined): Promise<void> {
    this.fileError.set('');
    if (!file) return;
    if (!/\.html?$/i.test(file.name)) {
      this.fileError.set(this.i18n.t('courses.htmlPage.fileType'));
      return;
    }
    if (file.size > HTML_PAGE_MAX_BYTES * 2) {
      this.fileError.set(this.i18n.t('courses.htmlPage.tooLarge', { max: this.maxKb }));
      return;
    }
    const text = await file.text();
    this.html.set(htmlPageFragment(text));
    if (!this.title().trim()) {
      const named = new DOMParser().parseFromString(text, 'text/html').title.trim();
      this.title.set(
        (named || file.name.replace(/\.html?$/i, '')).slice(0, CONTENT_TITLE_MAX_LENGTH),
      );
    }
  }

  save(): void {
    this.triedToSave.set(true);
    const cohortId = this.courseCohortId();
    const sectionId = this.sectionId();
    if (!cohortId || !this.canSave() || this.titleError()) return;
    this.saving.set(true);
    this.saveError.set('');
    const title = this.title().trim();
    const previous = this.editing() ? this.contentId() : undefined;
    const done = (previousRemoved: boolean): void => {
      this.toast.success(
        this.i18n.t(previous ? 'courses.htmlPage.updated' : 'courses.htmlPage.saved'),
      );
      if (!previousRemoved) {
        this.toast.warning(this.i18n.t('courses.htmlPage.previousNotRemoved'));
      }
      this.leaveAllowed = true;
      void this.router.navigateByUrl(this.exitUrl());
    };
    const fail = (error: unknown): void => this.saveError.set(this.saveErrorMessage(error));
    if (previous) {
      this.pages
        .replace(cohortId, sectionId, previous, title, this.html())
        .pipe(finalize(() => this.saving.set(false)))
        .subscribe({ next: result => done(result.previousRemoved), error: fail });
      return;
    }
    this.pages
      .publish(cohortId, sectionId, title, this.html())
      .pipe(finalize(() => this.saving.set(false)))
      .subscribe({ next: () => done(true), error: fail });
  }

  /** Why the page was not saved, in the professor's words, and what a failed undo left behind. */
  private saveErrorMessage(error: unknown): string {
    if (error instanceof HtmlPageReplaceError) {
      const reason = this.saveErrorMessage(error.failure);
      if (!error.nodesRestored) {
        return `${reason} ${this.i18n.t('courses.htmlPage.errors.nodesNotRestored')}`;
      }
      if (!error.newVersionRemoved) {
        return `${reason} ${this.i18n.t('courses.htmlPage.errors.newVersionNotRemoved')}`;
      }
      return reason;
    }
    // Picked by code and status only: the backend detail is English and never shown.
    const specific = courseCodeMessage(error, this.i18n);
    if (specific) return specific;
    const status = errorStatus(error);
    if (status === 403) return this.i18n.t('courses.htmlPage.errors.forbidden');
    if (status === 415) return this.i18n.t('courses.htmlPage.errors.typeNotAllowed');
    if (status === 400) return this.i18n.t('courses.htmlPage.errors.rejected');
    return userErrorMessage(error, this.i18n, this.i18n.t('courses.htmlPage.errors.generic'));
  }

  cancel(): void {
    void this.router.navigateByUrl(this.exitUrl());
  }

  /** Reads the page being edited again after a failed load. */
  reloadPage(): void {
    this.sectionContents.reload();
    this.savedSource.reload();
  }

  /** Back to where the professor came from, or to the course content. */
  private exitUrl(): string {
    const back = this.backUrl();
    if (back) return back;
    const cohortId = this.courseCohortId() ?? this.facade.cohort()?.id;
    return cohortId ? `/courses/${cohortId}/general` : '/courses';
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
}

/** HTML with its whitespace collapsed, so reformatting alone is not a change. */
function collapse(html: string): string {
  return html.replace(/\s+/g, ' ').trim();
}
