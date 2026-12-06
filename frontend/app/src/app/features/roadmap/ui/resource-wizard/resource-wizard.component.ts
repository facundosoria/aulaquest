import {
  CdkDrag,
  CdkDragHandle,
  CdkDragPlaceholder,
  CdkDropList,
  type CdkDragDrop,
} from '@angular/cdk/drag-drop';
import { NgTemplateOutlet } from '@angular/common';
import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  ElementRef,
  Injector,
  computed,
  effect,
  inject,
  input,
  output,
  signal,
  untracked,
  viewChild,
} from '@angular/core';
import { DomSanitizer, type SafeHtml, type SafeResourceUrl } from '@angular/platform-browser';

import {
  GenericButton,
  GenericButtonStyle,
  GenericCallout,
  GenericCheckbox,
  GenericConfirmModal,
  GenericDateField,
  GenericDropdown,
  GenericFileModal,
  GenericIcon,
  GenericInput,
  GenericSearchField,
  GenericSegmented,
  GenericTextarea,
  type GenericIconName,
  type GenericMenuItem,
  type GenericSegmentedOption,
} from '@2026-p4-fe/ui';

import { focusFirstInvalid } from '../../../../core/forms/focus-first-invalid';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { RichHtmlSanitizer } from '../../../../core/ui/html-sanitize/html-sanitize';
import {
  CONTENT_FILE_ACCEPT,
  MAX_CONTENT_FILE_MB,
} from '../../../courses/data-access/course-content.models';
import type { TeacherIndexingNotice } from '../../../courses/data-access/course-content-indexing';
import { renderHtmlPage } from '../../../courses/data-access/html-page';
import { interactiveHtmlDocument } from '../../../courses/data-access/interactive-html';
import { HtmlPageFrameComponent } from '../../../courses/ui/html-page-frame/html-page-frame.component';
import { ContentIndexingNoticeComponent } from '../content-indexing-notice/content-indexing-notice.component';
import {
  MAX_BATCH_RESOURCES,
  ResourceBatchState,
  type BatchEntry,
  type BatchItemSubmission,
  type MissingPart,
  type ResourceUploadPort,
  type UploadStatus,
} from './resource-wizard.batch';
import { type ResourceEditSeed } from './resource-wizard.edit';
import { ResourceWizardStepsComponent } from './resource-wizard-steps.component';
import { type TextView, effectiveTextView, watchWideWindow } from './resource-wizard.text-view';
import {
  RESOURCE_KINDS,
  ResourceWizardState,
  availabilityLabel,
  dayText,
  formatFileSize,
  importFormatOf,
  isYouTubeNoCookieEmbed,
  requirementLabel,
  textPreviewHtml,
  textSourceOf,
  type AvailabilityDraft,
  type AvailabilityKind,
  type ContentIssue,
  type RequirementDraft,
  type RequirementGroup,
  type RequirementKind,
  type ResourceDraft,
  type ResourceKind,
  type ServerFieldError,
  type TextFormat,
  type WizardPanelRow,
  type WizardStep,
  RESOURCE_DESCRIPTION_MAX_LENGTH,
  RESOURCE_TITLE_MAX_LENGTH,
  RESOURCE_TITLE_MIN_LENGTH,
  RESOURCE_URL_MAX_LENGTH,
} from './resource-wizard.state';

const TEXT_IMPORT_ACCEPT = '.md,.markdown,.html,.htm';

const KIND_ICON: Record<ResourceKind, GenericIconName> = {
  file: 'pdf',
  link: 'link',
  video: 'video',
  text: 'book',
};

const STEP_KEYS = [
  'resourceWizard.steps.content',
  'resourceWizard.steps.availability',
  'resourceWizard.steps.requirements',
] as const;

interface RadioChoice<T extends string> {
  readonly value: T;
  readonly title: string;
  readonly description: string;
}

interface KindChoice {
  readonly value: ResourceKind;
  readonly title: string;
  readonly icon: GenericIconName;
}

/** How one resource of the list reads: the tone of its state and its text. */
interface ItemStatus {
  readonly tone: 'ok' | 'bad' | 'miss' | 'up' | 'err';
  readonly text: string;
}

/**
 * Wizard that adds a batch of resources (up to eight) to a unit: a fixed-height screen with a list
 * on the left, the editor of the resource on the right and a three-step stepper. The steps are
 * common to the batch; the availability and the requirement belong to each resource, and going
 * forward checks all of them. The parent gives it the unit (its rows and the resources a
 * requirement can pick), the upload port of the files, and listens to `submitted`; it reports
 * back through `busy`, `errorMessage` and `itemErrors`.
 */
@Component({
  selector: 'app-resource-wizard',
  imports: [
    CdkDrag,
    CdkDragHandle,
    CdkDragPlaceholder,
    CdkDropList,
    ContentIndexingNoticeComponent,
    GenericButton,
    GenericButtonStyle,
    GenericCallout,
    GenericCheckbox,
    GenericConfirmModal,
    GenericDateField,
    GenericDropdown,
    GenericFileModal,
    GenericIcon,
    GenericInput,
    GenericSearchField,
    GenericSegmented,
    GenericTextarea,
    HtmlPageFrameComponent,
    NgTemplateOutlet,
    ResourceWizardStepsComponent,
    TPipe,
  ],
  host: {
    class: 'resource-wizard',
  },
  templateUrl: './resource-wizard.component.html',
  styleUrls: [
    './resource-wizard.component.css',
    './resource-wizard.chrome.css',
    './resource-wizard.batch.css',
    './resource-wizard.list.css',
    './resource-wizard.form.css',
    './resource-wizard.editor.css',
    './resource-wizard.steps.css',
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ResourceWizardComponent {
  private readonly i18n = inject(I18nPort);
  private readonly sanitizer = inject(DomSanitizer);
  private readonly richHtml = inject(RichHtmlSanitizer);
  private readonly host = inject(ElementRef) as ElementRef<HTMLElement>;
  private readonly injector = inject(Injector);

  /** Name of the unit the resources go into: the panel and the final button name it. */
  readonly unitTitle = input('');
  /** Title of the resource the first new one follows in its unit; null when the unit has none. */
  readonly previousTitle = input<string | null>(null);
  /** The rows of the unit as the list shows them, before the new resources. */
  readonly panelRows = input<readonly WizardPanelRow[]>([]);
  /** The resources the requirement can pick, unit by unit. */
  readonly requirementGroups = input<readonly RequirementGroup[]>([]);
  /** The alta is in flight: the final button waits and nothing else can be sent. */
  readonly busy = input(false);
  /** Why the last alta failed; the final button stays so it can be tried again. */
  readonly errorMessage = input('');
  /** Why each resource of the batch failed in the last alta, by its id. */
  readonly itemErrors = input<Readonly<Record<number, string>>>({});
  /** Uploads the files as soon as they are picked; null keeps them until the alta. */
  readonly uploadPort = input<ResourceUploadPort | null>(null);
  /** «add» builds the resources of a unit; «edit» changes the one resource of `editSeed`. */
  readonly mode = input<'add' | 'edit'>('add');
  /** Shown as a page: the page draws the title and the way back, so the wizard leaves its own out. */
  readonly onPage = input(false);
  /** Edit mode: the resource as Courses holds it, with its node. Applied once, when it arrives. */
  readonly editSeed = input<ResourceEditSeed | null>(null);
  readonly allowInteractiveHtml = input(false);
  /** Edit mode: why the AI tutor could not use the material, shown on top of the fields. */
  readonly indexingNotice = input<TeacherIndexingNotice | null>(null);

  /** The wizard's output: the resources of the batch, all valid, each with its own settings. */
  readonly submitted = output<readonly BatchItemSubmission[]>();
  readonly cancelled = output<void>();
  /** Edit mode: «Eliminar recurso» was pressed; the parent asks and removes it. */
  readonly deleteRequested = output<void>();

  /** The resources of the alta. Public so the parent and the specs can read them. */
  readonly batch = new ResourceBatchState(
    () => this.uploadPort(),
    () => this.unitTitles(),
  );
  /** Titles already in the unit; in edit mode, without the resource being edited. */
  private readonly unitTitles = computed(() => {
    const editedKey = this.editSeed()?.rowKey ?? null;
    return this.panelRows()
      .filter(row => row.id !== editedKey)
      .map(row => row.title);
  });
  /** Resources targeted by the optional bulk-apply action in steps 2 and 3. */
  protected readonly bulkSelection = signal<readonly number[]>([]);
  protected readonly bulkTargetMode = signal<'all' | 'selected'>('selected');
  private readonly resultRows = viewChild<ElementRef<HTMLElement>>('resultRows');
  private readonly requirementPicker = viewChild<ElementRef<HTMLElement>>('requirementPicker');
  /** Key of the seed already applied, so a seed is not applied twice. */
  private seededFor: string | null = null;
  /** What the edit started from: leaving with nothing changed does not ask. */
  private editSnapshot = '';

  constructor() {
    effect(() => {
      const seed = this.editSeed();
      if (!seed || this.seededFor === seed.rowKey) return;
      untracked(() => {
        this.batch.seed(seed.draft, seed.availability, seed.requirement);
        this.seededFor = seed.rowKey;
        this.editSnapshot = snapshotOf(seed.draft, seed.availability, seed.requirement);
      });
    });
    effect(() => {
      this.newPanelRows();
      const rows = this.resultRows();
      if (rows)
        queueMicrotask(() => (rows.nativeElement.scrollTop = rows.nativeElement.scrollHeight));
    });
    effect(() => {
      const picker = this.requirementPicker();
      if (picker) {
        queueMicrotask(() => picker.nativeElement.scrollIntoView?.({ block: 'nearest' }));
      }
    });
  }

  protected readonly editing = computed(() => this.mode() === 'edit');
  protected readonly editOriginalTitle = computed(() => this.editSeed()?.originalTitle ?? '');
  /** The kind of the resource in words: edit mode does not let it change. */
  protected readonly editKindLabel = computed(() => {
    this.i18n.lang();
    const kind = this.state.draft().kind;
    return kind ? this.i18n.t(`resourceWizard.kinds.${kind}`) : '';
  });
  /** The title differs from the one in Courses: the map changes its name too, and it says so. */
  protected readonly renamed = computed(() => {
    const title = this.state.draft().title.trim();
    return this.editing() && title !== '' && title !== this.editOriginalTitle().trim();
  });

  /**
   * Edit mode: the unit as the panel shows it, with the resource being edited as it is written now
   * (`mine`). Its requirement reads the row before it, as the panel of the add mode does.
   */
  protected readonly editPanelRows = computed<(WizardPanelRow & { readonly mine: boolean })[]>(
    () => {
      this.i18n.lang();
      const rows = this.panelRows();
      const seed = this.editSeed();
      if (!seed) return rows.map(row => ({ ...row, mine: false }));
      const t = (key: string, params?: Record<string, string | number>): string =>
        this.i18n.t(key, params);
      const index = rows.findIndex(row => row.id === seed.rowKey);
      const previous = index > 0 ? rows[index - 1].title : null;
      const draft = this.state.draft();
      const live: WizardPanelRow = {
        id: seed.rowKey,
        title: draft.title.trim() || t('resourceWizard.panel.untitled'),
        icon: draft.kind ? KIND_ICON[draft.kind] : 'book',
        availability: availabilityLabel(this.state.availability(), t),
        requirement: requirementLabel(
          this.state.requirement(),
          previous ? { title: previous } : null,
          id => this.titleOfPicked(id),
          t,
        ),
      };
      return rows.map(row =>
        row.id === seed.rowKey ? { ...live, mine: true } : { ...row, mine: false },
      );
    },
  );
  protected readonly filePickerOpen = signal(false);
  protected readonly importPickerOpen = signal(false);
  /** Search of the «Recursos que elijo» list. */
  protected readonly requirementSearch = signal('');
  /** Step that continuing goes to, while the content of another kind waits for its confirmation. */
  protected readonly leftoverTarget = signal<WizardStep | null>(null);
  /** Resource that waits for its removal confirmation, when it has something written. */
  protected readonly removalTarget = signal<number | null>(null);
  /** On phones the list is a dropdown under the active resource; closed by default and after a pick. */
  protected readonly listOpen = signal(false);
  protected readonly maxResources = MAX_BATCH_RESOURCES;
  protected readonly descriptionMax = RESOURCE_DESCRIPTION_MAX_LENGTH;

  /** The resource in the editor. Its steps are the batch's; its settings are its own. */
  get state(): ResourceWizardState {
    return this.batch.state;
  }

  readonly steps = STEP_KEYS.map((key, index) => ({
    number: (index + 1) as WizardStep,
    key,
  }));
  protected readonly resourceFileAccept = CONTENT_FILE_ACCEPT;
  protected readonly textImportAccept = TEXT_IMPORT_ACCEPT;
  protected readonly resourceFileMaxMb = MAX_CONTENT_FILE_MB;

  /** The four kinds of resource, in one row: icon and name, as the boceto's type buttons. */
  protected readonly kindChoices = computed<KindChoice[]>(() => {
    this.i18n.lang();
    return RESOURCE_KINDS.map(kind => ({
      value: kind,
      title: this.i18n.t(`resourceWizard.kinds.${kind}`),
      icon: KIND_ICON[kind],
    }));
  });
  protected readonly kindValues: readonly string[] = RESOURCE_KINDS;
  /** The kind that takes the Tab stop: the picked one, or the first when none is picked. */
  protected readonly kindTabStop = computed<string>(
    () => this.state.draft().kind ?? RESOURCE_KINDS[0],
  );

  protected readonly formatOptions = computed<GenericSegmentedOption[]>(() => {
    this.i18n.lang();
    return [
      { value: 'markdown', label: this.i18n.t('resourceWizard.text.formatMarkdown') },
      { value: 'html', label: this.i18n.t('resourceWizard.text.formatHtml') },
      ...(this.allowInteractiveHtml()
        ? [{ value: 'interactive', label: this.i18n.t('courses.interactiveHtml.kind') }]
        : []),
    ];
  });

  /** Whether the window is wide enough for the source and the preview side by side. */
  private readonly wideWindow = watchWideWindow(inject(DestroyRef));
  /** The view the teacher picked; null until they pick one, so the width decides the default. */
  private readonly textViewChoice = signal<TextView | null>(null);
  /** The view in effect: side by side on wide windows by default, the source alone otherwise. */
  protected readonly textView = computed<TextView>(() =>
    effectiveTextView(this.textViewChoice(), this.wideWindow()),
  );
  protected readonly textViewOptions = computed<GenericSegmentedOption[]>(() => {
    this.i18n.lang();
    return [
      { value: 'code', label: this.i18n.t('resourceWizard.text.viewCode') },
      { value: 'preview', label: this.i18n.t('resourceWizard.text.viewPreview') },
      {
        value: 'split',
        label: this.i18n.t('resourceWizard.text.viewSplit'),
        disabled: !this.wideWindow(),
      },
    ];
  });

  /** The three ways a resource can be visible, worded as the boceto does. */
  protected readonly availabilityChoices = computed<RadioChoice<AvailabilityKind>[]>(() => {
    this.i18n.lang();
    return [
      {
        value: 'always',
        title: this.i18n.t('resourceWizard.availability.always'),
        description: this.i18n.t('resourceWizard.availability.alwaysHint'),
      },
      {
        value: 'from',
        title: this.i18n.t('resourceWizard.availability.from'),
        description: this.i18n.t('resourceWizard.availability.fromHint'),
      },
      {
        value: 'range',
        title: this.i18n.t('resourceWizard.availability.range'),
        description: this.i18n.t('resourceWizard.availability.rangeHint'),
      },
    ];
  });

  /** The three requirements, worded as the boceto does. */
  protected readonly requirementChoices = computed<RadioChoice<RequirementKind>[]>(() => {
    this.i18n.lang();
    return [
      {
        value: 'order',
        title: this.i18n.t('resourceWizard.requirements.order'),
        description: this.i18n.t('resourceWizard.requirements.orderHint'),
      },
      {
        value: 'none',
        title: this.i18n.t('resourceWizard.requirements.none'),
        description: this.i18n.t('resourceWizard.requirements.noneHint'),
      },
      {
        value: 'pick',
        title: this.i18n.t('resourceWizard.requirements.pick'),
        description: this.i18n.t('resourceWizard.requirements.pickHint'),
      },
    ];
  });

  /** The requirement groups filtered by the search, without the empty ones. */
  protected readonly visibleGroups = computed<RequirementGroup[]>(() => {
    const query = this.requirementSearch().trim().toLowerCase();
    return this.requirementGroups()
      .map(group => ({
        ...group,
        options: group.options.filter(
          option => !query || option.title.toLowerCase().includes(query),
        ),
      }))
      .filter(group => group.options.length > 0);
  });

  /** Only a youtube-nocookie embed reaches the trust call; anything else renders no frame. */
  protected readonly trustedEmbed = computed<SafeResourceUrl | null>(() => {
    const url = this.state.embedUrl();
    if (!url || !isYouTubeNoCookieEmbed(url)) return null;
    return this.sanitizer.bypassSecurityTrustResourceUrl(url);
  });

  /** The Markdown as the student sees it: sanitized before it reaches the page. */
  protected readonly textPreview = computed(() => {
    const draft = this.state.draft();
    return this.richHtml.trust(textPreviewHtml(textSourceOf(draft, 'markdown'), 'markdown'));
  });

  /**
   * The HTML as the student sees it: the same document and sandboxed frame the course uses
   * (`renderHtmlPage` and `HtmlPageFrameComponent`), styles included.
   */
  protected readonly htmlPreviewDocument = computed(() => {
    const draft = this.state.draft();
    return renderHtmlPage(
      textSourceOf(draft, 'html'),
      draft.title.trim() || this.i18n.t('resourceWizard.text.previewLabel'),
      this.i18n.lang(),
    );
  });
  protected readonly interactivePreviewDocument = computed<SafeHtml>(() =>
    this.sanitizer.bypassSecurityTrustHtml(
      interactiveHtmlDocument(this.state.draft().interactiveHtml ?? ''),
    ),
  );

  protected readonly keptText = computed(() => {
    this.i18n.lang();
    return listOf(
      this.state.leftoverKinds().map(kind => this.i18n.t(`resourceWizard.kinds.${kind}`)),
    );
  });

  protected readonly availabilityValues: readonly string[] = ['always', 'from', 'range'];
  protected readonly requirementValues: readonly string[] = ['order', 'none', 'pick'];

  protected readonly locale = computed(() => this.i18n.locale());

  /** What the dates say in words, under the date fields: the boceto's «Lo ven del … al …». */
  protected readonly availabilitySummary = computed(() => {
    this.i18n.lang();
    const availability = this.state.availability();
    const t = (key: string, params?: Record<string, string | number>): string =>
      this.i18n.t(key, params);
    if (availability.kind === 'always') return t('resourceWizard.availability.summary.always');
    if (availability.kind === 'from') {
      return availability.from
        ? t('resourceWizard.availability.summary.from', { date: dayText(availability.from) })
        : t('resourceWizard.availability.summary.fromEmpty');
    }
    if (!availability.from || !availability.to || availability.to < availability.from) {
      return t('resourceWizard.availability.summary.rangeEmpty');
    }
    const from = dayText(availability.from);
    const to = dayText(availability.to);
    const days = dayCount(availability.from, availability.to);
    return days === 1
      ? t('resourceWizard.availability.summary.rangeOne', { from, to })
      : t('resourceWizard.availability.summary.range', { from, to, days });
  });

  /**
   * The new resources as the panel shows them while they are being written, each one with its own
   * availability and requirement: what the alta will create. Each one follows the one before it in
   * the batch, and the first one follows the last resource of the unit.
   */
  protected readonly newPanelRows = computed<WizardPanelRow[]>(() => {
    this.i18n.lang();
    const t = (key: string, params?: Record<string, string | number>): string =>
      this.i18n.t(key, params);
    const untitled = t('resourceWizard.panel.untitled');
    const entries = this.batch.items();
    return entries.map((entry, index) => {
      const draft = entry.state.draft();
      const previous =
        index === 0
          ? this.previousTitle()
          : entries[index - 1].state.draft().title.trim() || untitled;
      return {
        id: String(entry.id),
        title: draft.title.trim() || untitled,
        icon: draft.kind ? KIND_ICON[draft.kind] : 'book',
        // Each resource keeps its own settings: the row never reads the one in the editor.
        availability: availabilityLabel(entry.state.availability(), t),
        requirement: requirementLabel(
          entry.state.requirement(),
          previous ? { title: previous } : null,
          id => this.titleOfPicked(id),
          t,
        ),
      };
    });
  });

  /** Upload of the file of the resource in the editor. */
  protected readonly activeUpload = computed<UploadStatus>(() => this.batch.active().upload());

  /** The scope note: whose settings these are. In a batch, each resource has its own. */
  protected readonly scopeText = computed(() => {
    this.i18n.lang();
    if (this.editing()) {
      return this.i18n.t('resourceWizard.edit.scope', { title: this.editOriginalTitle() });
    }
    const count = this.batch.count();
    return count === 1
      ? this.i18n.t('resourceWizard.scope.one')
      : this.i18n.t('resourceWizard.scope.many', { count });
  });

  protected fileSize(file: File): string {
    return formatFileSize(file.size);
  }

  /** Position of the resource in the editor, one-based: «Recurso 2 de 3». */
  protected activePosition(): number {
    return this.batch.items().findIndex(entry => entry.id === this.batch.active().id) + 1;
  }

  protected isFirstActive(): boolean {
    return this.activePosition() <= 1;
  }

  protected isLastActive(): boolean {
    return this.activePosition() >= this.batch.count();
  }

  /** Name of a resource on the list: its title, or «Sin título». */
  protected entryName(entry: BatchEntry): string {
    return entry.state.draft().title.trim() || this.i18n.t('resourceWizard.list.untitled');
  }

  /** Heading of the editor: the title, or «Nuevo recurso» while it is still empty. */
  protected headTitle(entry: BatchEntry): string {
    return entry.state.draft().title.trim() || this.i18n.t('resourceWizard.editor.untitled');
  }

  protected entryIcon(entry: BatchEntry): GenericIconName {
    const kind = entry.state.draft().kind;
    return kind ? KIND_ICON[kind] : 'book';
  }

  /**
   * The state of a resource on the list, in the boceto's order: an error from the last alta, what is
   * missing once the teacher tried to continue, the upload in progress, then ready.
   */
  protected entryStatus(entry: BatchEntry): ItemStatus {
    this.i18n.lang();
    if (this.itemErrors()[entry.id]) {
      return { tone: 'err', text: this.i18n.t('resourceWizard.batch.failed') };
    }
    const missing = this.batch.missingOf(entry);
    const upload = entry.upload();
    if (missing.length > 0 && this.state.contentErrorsShown()) {
      return { tone: 'bad', text: this.missingText(missing[0]) };
    }
    if (upload.kind === 'uploading') {
      return {
        tone: 'up',
        text: this.i18n.t('resourceWizard.batch.uploading', { percent: upload.percent }),
      };
    }
    if (missing.length === 0) {
      return { tone: 'ok', text: this.i18n.t('resourceWizard.batch.ready') };
    }
    return { tone: 'miss', text: this.missingText(missing[0]) };
  }

  private missingText(part: MissingPart): string {
    if (part === 'invalid') return this.i18n.t('resourceWizard.batch.invalid');
    if (part === 'duplicate') return this.i18n.t('resourceWizard.batch.duplicate');
    const what = this.i18n.t(`resourceWizard.batch.what.${part}`);
    return this.i18n.t('resourceWizard.batch.missing', { what });
  }

  protected addResource(): void {
    this.batch.add();
  }

  protected selectResource(id: number): void {
    this.batch.select(id);
    this.listOpen.set(false);
  }

  protected toggleList(): void {
    this.listOpen.update(open => !open);
  }

  /** The actions of a row, behind its menu: move up, move down and remove. */
  protected rowMenu(entry: BatchEntry): GenericMenuItem[] {
    this.i18n.lang();
    const index = this.batch.items().findIndex(item => item.id === entry.id);
    const last = this.batch.count() - 1;
    return [
      { id: 'up', label: this.i18n.t('resourceWizard.list.moveUp'), disabled: index <= 0 },
      { id: 'down', label: this.i18n.t('resourceWizard.list.moveDown'), disabled: index >= last },
      {
        id: 'remove',
        label: this.i18n.t('resourceWizard.list.remove', { name: this.entryName(entry) }),
        danger: true,
      },
    ];
  }

  /** Runs the action chosen in the menu of a row. */
  protected onRowAction(entry: BatchEntry, item: GenericMenuItem): void {
    if (item.id === 'up') this.announceMove(this.batch.shift(entry.id, -1));
    else if (item.id === 'down') this.announceMove(this.batch.shift(entry.id, 1));
    else this.requestRemove(entry);
  }

  /** What a screen reader hears after a resource changes place. */
  protected readonly moveAnnouncement = signal('');

  /** Drag and drop on the list: the resource goes where it was dropped. */
  protected dropResource(event: CdkDragDrop<readonly BatchEntry[]>): void {
    this.announceMove(this.batch.reorder(event.previousIndex, event.currentIndex));
  }

  private announceMove(position: number | null): void {
    if (position === null) return;
    this.moveAnnouncement.set(
      this.i18n.t('resourceWizard.list.moved', {
        position: position + 1,
        total: this.batch.count(),
      }),
    );
  }

  protected moveResource(delta: -1 | 1): void {
    this.batch.move(delta);
  }

  /** Each resource but the last one can be removed from the list. */
  protected canRemove(): boolean {
    return this.batch.count() > 1;
  }

  /** Resources the list shows as ready: the status of each one, as the list computes it. */
  protected readonly readyCount = computed(
    () => this.batch.items().filter(entry => this.entryStatus(entry).tone === 'ok').length,
  );

  /** The final button waits while a file of the batch still uploads. */
  protected uploadsPending(): boolean {
    return this.batch.pendingUploads() > 0;
  }

  /** Removes a resource; one with something written asks first. The last one stays. */
  protected requestRemove(entry: BatchEntry): void {
    if (this.batch.count() <= 1) return;
    if (hasWrittenIn(entry)) {
      this.removalTarget.set(entry.id);
      return;
    }
    this.batch.remove(entry.id);
  }

  protected confirmRemove(): void {
    const id = this.removalTarget();
    this.removalTarget.set(null);
    if (id !== null) this.batch.remove(id);
  }

  protected removalName(): string {
    const id = this.removalTarget();
    const entry = this.batch.items().find(item => item.id === id);
    return entry ? this.entryName(entry) : '';
  }

  /** The leftovers that continuing would drop, one line per resource, in words. */
  protected leftoverMessage(): string {
    this.i18n.lang();
    return this.batch
      .leftovers()
      .map(notice => {
        const title = notice.title || this.i18n.t('resourceWizard.list.untitled');
        const kinds = listOf(notice.kinds.map(kind => this.i18n.t(`resourceWizard.kinds.${kind}`)));
        return this.i18n.t('resourceWizard.leftovers.line', { title, kinds });
      })
      .join('\n');
  }

  protected setKind(value: string | undefined): void {
    if (value && (RESOURCE_KINDS as readonly string[]).includes(value)) {
      this.state.pickKind(value as ResourceKind);
    }
  }

  /** Reason of the content issue for one field, shown only after the first attempt to continue. */
  protected issueFor(field: ContentIssue['field']): ContentIssue['reason'] | null {
    if (!this.state.contentErrorsShown()) return null;
    return this.state.issues().find(issue => issue.field === field)?.reason ?? null;
  }

  /** Text under the title: what is missing or out of length, or the roadmap's refusal of it. */
  protected titleError(): string {
    this.i18n.lang();
    const reason = this.issueFor('title');
    if (reason === 'missing') return this.i18n.t('resourceWizard.errors.titleMissing');
    if (reason === 'duplicate') return this.i18n.t('resourceWizard.errors.titleDuplicate');
    if (reason === 'length') {
      return this.i18n.t('resourceWizard.errors.titleLength', {
        min: RESOURCE_TITLE_MIN_LENGTH,
        max: RESOURCE_TITLE_MAX_LENGTH,
      });
    }
    return this.serverErrorFor('title');
  }

  protected descriptionError(): string {
    this.i18n.lang();
    if (this.issueFor('description') === 'length') {
      return this.i18n.t('resourceWizard.errors.descriptionLength', {
        max: RESOURCE_DESCRIPTION_MAX_LENGTH,
      });
    }
    return this.serverErrorFor('description');
  }

  /** Text under the address of a link: the same reasons as the content step, then the roadmap's. */
  protected linkError(): string {
    this.i18n.lang();
    const reason = this.issueFor('link');
    if (reason === 'missing') return this.i18n.t('resourceWizard.errors.linkMissing');
    if (reason === 'invalid') return this.i18n.t('resourceWizard.errors.linkInvalid');
    if (reason === 'length') {
      return this.i18n.t('resourceWizard.errors.urlLength', { max: RESOURCE_URL_MAX_LENGTH });
    }
    return this.serverErrorFor('link');
  }

  protected videoError(): string {
    this.i18n.lang();
    const reason = this.issueFor('video');
    if (reason === 'missing') return this.i18n.t('resourceWizard.errors.videoMissing');
    if (reason === 'invalid') return this.i18n.t('resourceWizard.errors.videoInvalid');
    if (reason === 'length') {
      return this.i18n.t('resourceWizard.errors.urlLength', { max: RESOURCE_URL_MAX_LENGTH });
    }
    return this.serverErrorFor('video');
  }

  /** The roadmap's message for this field, when it refused this resource on the last try. */
  private serverErrorFor(field: ServerFieldError['field']): string {
    const error = this.state.serverError();
    return error?.field === field ? error.message : '';
  }

  /**
   * Opens a resource the roadmap refused: step 1 with that resource selected, its field marked in
   * red and focused. Called by the host after an alta that failed on a field.
   */
  showServerError(id: number, error: ServerFieldError): void {
    this.batch.showServerError(id, error);
    focusFirstInvalid(this.host.nativeElement, this.injector);
  }

  /**
   * An option picked on a row changes only that resource, which becomes the one in the editor. The
   * other checked resources keep their settings until «Aplicar a los seleccionados» copies this
   * one's, dates included: moving them at once would leave them with a kind and no dates.
   */
  protected pickRowAvailability(id: number, value: string): void {
    const kind = this.availabilityChoices().find(choice => choice.value === value)?.value;
    if (!kind) return;
    this.selectResource(id);
    this.state.setAvailability({ kind });
  }

  /** Same as `pickRowAvailability`, for the requirement. */
  protected pickRowRequirement(id: number, value: string): void {
    const kind = this.requirementChoices().find(choice => choice.value === value)?.value;
    if (!kind) return;
    this.selectResource(id);
    this.state.setRequirementKind(kind);
  }

  protected toggleBulkSelection(id: number, checked: boolean): void {
    // In «Todos» the checkboxes only show the scope; they never change the manual selection.
    if (this.bulkTargetMode() === 'all') return;
    this.bulkSelection.update(ids =>
      checked ? (ids.includes(id) ? ids : [...ids, id]) : ids.filter(item => item !== id),
    );
    this.bulkApplied.set(null);
  }

  protected applyAvailabilityToSelected(): void {
    const selected = this.bulkTargets();
    if (!selected.size) return;
    const current = this.state.availability();
    for (const entry of this.batch.items()) {
      if (selected.has(entry.id)) entry.state.availability.set({ ...current });
    }
    this.announceBulkApplied(2, selected.size);
  }

  protected applyRequirementToSelected(): void {
    const selected = this.bulkTargets();
    if (!selected.size) return;
    const current = this.state.requirement();
    for (const entry of this.batch.items()) {
      if (selected.has(entry.id))
        entry.state.requirement.set({ ...current, picked: [...current.picked] });
    }
    this.announceBulkApplied(3, selected.size);
  }

  /**
   * Changes only the scope of the bulk action. The manual selection is kept untouched, so going
   * back to «Seleccionados» restores exactly the resources the teacher had checked.
   */
  protected setBulkTargetMode(value: string): void {
    if (value !== 'all' && value !== 'selected') return;
    this.bulkTargetMode.set(value);
    this.bulkApplied.set(null);
  }

  /** Whether a row's checkbox shows as checked: in «Todos» every resource is reached. */
  protected isBulkTarget(id: number): boolean {
    return this.bulkTargetMode() === 'all' || this.bulkSelection().includes(id);
  }

  protected readonly bulkTargetOptions = computed<GenericSegmentedOption[]>(() => {
    this.i18n.lang();
    return [
      { value: 'selected', label: this.i18n.t('resourceWizard.bulk.selected') },
      { value: 'all', label: this.i18n.t('resourceWizard.bulk.all') },
    ];
  });

  /** The resource whose settings the bulk action copies: the one in the editor. */
  protected readonly bulkSourceText = computed(() => {
    this.i18n.lang();
    return this.i18n.t('resourceWizard.bulk.source', { name: this.entryName(this.batch.active()) });
  });

  /** Label of the apply button, with how many resources it reaches. */
  protected readonly bulkApplyLabel = computed(() => {
    this.i18n.lang();
    const count = this.bulkTargets().size;
    return this.bulkTargetMode() === 'all'
      ? this.i18n.t('resourceWizard.bulk.applyAll', { count })
      : this.i18n.t('resourceWizard.bulk.applySelected', { count });
  });

  /** Result of the last bulk action, announced next to its button on the step it was done. */
  protected readonly bulkApplied = signal<{ readonly step: 2 | 3; readonly text: string } | null>(
    null,
  );

  private announceBulkApplied(step: 2 | 3, count: number): void {
    this.bulkApplied.set({
      step,
      text: this.i18n.t('resourceWizard.bulk.applied', { count, total: this.batch.count() }),
    });
  }

  /** The resources the bulk action reaches; ids of removed resources are left out. */
  protected readonly bulkTargets = computed(() => {
    const present = this.batch.items().map(entry => entry.id);
    return new Set(
      this.bulkTargetMode() === 'all'
        ? present
        : this.bulkSelection().filter(id => present.includes(id)),
    );
  });

  /**
   * Arrows move between the options of a radio group and select the one reached, as the radio
   * pattern asks. The option is found by its value inside the group.
   */
  protected onRadioKeydown(event: KeyboardEvent, values: readonly string[], current: string): void {
    const direction = radioDirection(event.key);
    if (!direction) return;
    event.preventDefault();
    const index = values.indexOf(current);
    const next = values[(index + direction + values.length) % values.length];
    const group = (event.currentTarget as HTMLElement).closest('[role="radiogroup"]');
    const target = group?.querySelector<HTMLButtonElement>(`[data-value="${next}"]`);
    target?.focus();
    target?.click();
  }

  protected isPicked(id: string): boolean {
    return this.state.requirement().picked.includes(id);
  }

  protected togglePicked(id: string, picked: boolean): void {
    this.state.togglePicked(id, picked);
  }

  protected onRequirementSearch(value: string): void {
    this.requirementSearch.set(value);
  }

  /** The file goes to the resource in the editor, and its upload starts at once. */
  protected onResourceFilePicked(files: readonly File[]): void {
    const file = files[0];
    this.filePickerOpen.set(false);
    if (file) this.batch.attachFile(this.batch.active().id, file);
  }

  protected removeFile(): void {
    this.batch.removeFile(this.batch.active().id);
  }

  protected uploadPercent(): number {
    const upload = this.activeUpload();
    return upload.kind === 'uploading' ? upload.percent : 0;
  }

  /** The file in the editor, in words: «subiendo 35 %», «subido», or nothing when it was never uploaded. */
  protected fileStatus(): string {
    this.i18n.lang();
    // In edit mode a new file is sent when the changes are saved, not when it is picked.
    if (this.editing() && this.state.draft().file) {
      return this.i18n.t('resourceWizard.edit.replaceOnSave');
    }
    const upload = this.activeUpload();
    if (upload.kind === 'uploading') {
      return this.i18n.t('resourceWizard.file.uploading', { percent: upload.percent });
    }
    if (upload.kind === 'ready') return this.i18n.t('resourceWizard.file.uploaded');
    return '';
  }

  protected uploadFailure(): string {
    const upload = this.activeUpload();
    return upload.kind === 'failed' ? upload.reason : '';
  }

  protected onTextImportPicked(files: readonly File[]): void {
    this.importPickerOpen.set(false);
    const file = files[0];
    if (!file) return;
    const format = importFormatOf(file.name);
    if (!format) return;
    const destination: TextFormat =
      format === 'html' && this.state.draft().textFormat === 'interactive' ? 'interactive' : format;
    void file.text().then(text => {
      const result = this.state.replaceText(destination, text, 'import');
      if (result === 'applied') this.state.patch({ textFormat: destination });
    });
  }

  protected setFormat(value: string): void {
    if (
      value === 'markdown' ||
      value === 'html' ||
      (value === 'interactive' && this.allowInteractiveHtml())
    )
      this.state.patch({ textFormat: value });
  }

  /** Picks the view of the text editor; side by side only where the window allows it. */
  protected setTextView(value: string): void {
    if (value === 'code' || value === 'preview') this.textViewChoice.set(value);
    else if (value === 'split' && this.wideWindow()) this.textViewChoice.set('split');
  }

  protected convertToHtml(): void {
    this.state.convertToHtml();
  }

  protected confirmReplace(): void {
    const pending = this.state.pendingReplace();
    pending?.apply();
  }

  protected next(): void {
    this.goTo((this.state.step() + 1) as WizardStep);
  }

  protected back(): void {
    this.batch.back();
  }

  /**
   * Moves the stepper. Leaving the content step while another kind is kept asks first, as the boceto
   * does: the leftovers are dropped only when the teacher confirms.
   */
  goTo(step: WizardStep): void {
    if (step > this.state.step() && this.state.step() === 1 && this.batch.leftovers().length > 0) {
      this.leftoverTarget.set(step);
      return;
    }
    if (!this.batch.goTo(step)) {
      focusFirstInvalid(this.host.nativeElement, this.injector);
    }
  }

  protected confirmLeftovers(): void {
    const target = this.leftoverTarget();
    this.leftoverTarget.set(null);
    this.batch.discardLeftovers();
    if (target !== null) this.goTo(target);
  }

  protected cancelLeftovers(): void {
    this.leftoverTarget.set(null);
  }

  /** Drops resources that were added to the course: their content is in use, so nothing is deleted. */
  forget(ids: readonly number[]): void {
    this.batch.forget(ids);
  }

  /** Drops the uploads of the resources the alta will not use: the teacher left the wizard. */
  discardUploads(): void {
    this.batch.discardUploads();
  }

  /** Whether the wizard has something written, so leaving asks first. In edit mode, what changed. */
  hasWritten(): boolean {
    if (this.editing()) {
      return (
        snapshotOf(this.state.draft(), this.state.availability(), this.state.requirement()) !==
        this.editSnapshot
      );
    }
    return this.batch.hasWritten();
  }

  /** Edit mode: the teacher asks to delete the resource. The parent confirms and removes it. */
  protected deleteResource(): void {
    if (!this.busy()) this.deleteRequested.emit();
  }

  /** The final button: the batch when every step is valid; nothing while it is in flight or uploading. */
  protected finish(): void {
    if (this.busy() || this.batch.pendingUploads() > 0) return;
    const items = this.batch.submission();
    if (!items) {
      focusFirstInvalid(this.host.nativeElement, this.injector);
      return;
    }
    this.submitted.emit(items);
  }

  protected cancel(): void {
    this.cancelled.emit();
  }

  protected textValue(format: TextFormat): string {
    return textSourceOf(this.state.draft(), format);
  }

  protected onTextInput(value: string): void {
    const format = this.state.draft().textFormat;
    this.state.patch(
      format === 'markdown'
        ? { markdown: value }
        : format === 'interactive'
          ? { interactiveHtml: value }
          : { html: value },
    );
  }

  /** True when the other format also holds text, so the hint tells the teacher it is kept. */
  protected hasOtherFormatText(): boolean {
    const draft = this.state.draft();
    return (['markdown', 'html', 'interactive'] as const).some(
      format => format !== draft.textFormat && !!textSourceOf(draft, format).trim(),
    );
  }

  protected canConvert(): boolean {
    return this.state.draft().markdown.trim().length > 0;
  }

  /** Why the availability cannot go on, shown after the first attempt to leave the step. */
  protected availabilityError(): string {
    if (!this.state.availabilityErrorsShown()) return '';
    this.i18n.lang();
    const problem = this.state.availabilityProblem();
    if (problem === 'from-missing') {
      return this.i18n.t('resourceWizard.availability.errors.fromMissing');
    }
    if (problem === 'range-missing') {
      return this.i18n.t('resourceWizard.availability.errors.rangeMissing');
    }
    if (problem === 'range-order') {
      return this.i18n.t('resourceWizard.availability.errors.rangeOrder');
    }
    return '';
  }

  protected requirementError(): string {
    if (!this.state.requirementErrorsShown() || !this.state.requirementProblem()) return '';
    return this.i18n.t('resourceWizard.requirements.errors.pickEmpty');
  }

  /** Message next to the final button: a failed alta, the uploads still running, or what a step needs. */
  protected footMessage(): string {
    this.i18n.lang();
    if (this.errorMessage()) return this.errorMessage();
    if (this.state.step() === 3 && this.batch.pendingUploads() > 0) {
      return this.i18n.t('resourceWizard.batch.stillUploading');
    }
    if (this.state.step() === 1 && this.state.contentErrorsShown() && !this.state.contentValid()) {
      return this.i18n.t('resourceWizard.errors.stepContent');
    }
    if (this.state.step() === 2 && this.availabilityError()) {
      return this.i18n.t('resourceWizard.errors.stepAvailability');
    }
    if (this.state.step() === 3 && this.requirementError()) {
      return this.i18n.t('resourceWizard.errors.stepRequirements');
    }
    return '';
  }

  /** Count of the resources picked, in words. */
  protected pickedText(): string {
    this.i18n.lang();
    const count = this.state.requirement().picked.length;
    if (count === 0) return this.i18n.t('resourceWizard.requirements.noneChosen');
    return this.i18n.t('resourceWizard.requirements.chosen', { count });
  }

  /**
   * Label of the final button: it names the unit and the count, and says it waits while the alta runs
   * or while files still upload.
   */
  protected finishLabel(): string {
    this.i18n.lang();
    if (this.editing()) {
      return this.i18n.t(
        this.busy() ? 'resourceWizard.actions.saving' : 'resourceWizard.actions.save',
      );
    }
    if (this.busy()) return this.i18n.t('resourceWizard.actions.adding');
    const uploads = this.batch.pendingUploads();
    if (uploads === 1) return this.i18n.t('resourceWizard.actions.waitingOne');
    if (uploads > 1) return this.i18n.t('resourceWizard.actions.waitingMany', { count: uploads });
    const count = this.batch.count();
    if (count === 1) {
      return this.i18n.t('resourceWizard.actions.finishOne', { unit: this.unitTitle() });
    }
    return this.i18n.t('resourceWizard.actions.finishMany', { count, unit: this.unitTitle() });
  }

  protected stepOf(step: WizardStep): string {
    this.i18n.lang();
    return this.i18n.t('resourceWizard.stepOf', { step, total: 3 });
  }

  private titleOfPicked(id: string): string {
    for (const group of this.requirementGroups()) {
      const option = group.options.find(item => item.id === id);
      if (option) return option.title;
    }
    return id;
  }
}

/** What the edit compares to tell a change: the draft (a file by its name and size), the window and the requirement. */
function snapshotOf(
  draft: ResourceDraft,
  availability: AvailabilityDraft,
  requirement: RequirementDraft,
): string {
  const file = draft.file ? [draft.file.name, draft.file.size] : null;
  return JSON.stringify([{ ...draft, file }, availability, requirement]);
}

function hasWrittenIn(entry: BatchEntry): boolean {
  const draft = entry.state.draft();
  return !!(
    draft.kind !== null ||
    draft.title.trim() ||
    draft.description.trim() ||
    draft.file !== null ||
    draft.linkUrl.trim() ||
    draft.videoUrl.trim() ||
    draft.markdown.trim() ||
    draft.html.trim() ||
    draft.interactiveHtml?.trim()
  );
}

/** Days in a range of two `yyyy-mm-dd` days, both ends counted. */
function dayCount(from: string, to: string): number {
  const day = 864e5;
  return Math.round((Date.parse(to) - Date.parse(from)) / day) + 1;
}

/** «a», «a y b», «a, b y c»: the list in words, as the boceto joins it. */
function listOf(items: readonly string[]): string {
  if (items.length < 2) return items.join('');
  return `${items.slice(0, -1).join(', ')} y ${items[items.length - 1]}`;
}

function radioDirection(key: string): 1 | -1 | 0 {
  if (key === 'ArrowDown' || key === 'ArrowRight') return 1;
  if (key === 'ArrowUp' || key === 'ArrowLeft') return -1;
  return 0;
}
