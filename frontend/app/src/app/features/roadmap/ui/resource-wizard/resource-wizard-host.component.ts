import {
  ChangeDetectionStrategy,
  Component,
  OnInit,
  computed,
  inject,
  input,
  output,
  signal,
  viewChild,
} from '@angular/core';
import { GenericButton, GenericCallout, GenericConfirmModal, GenericSpinner } from '@2026-p4-fe/ui';
import {
  Observable,
  catchError,
  concatMap,
  defaultIfEmpty,
  finalize,
  forkJoin,
  from,
  map,
  of,
  switchMap,
  tap,
  throwError,
  toArray,
  type Subscriber,
} from 'rxjs';

import { errorStatus, userErrorMessage } from '../../../../core/http/user-error-message';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { ApiError } from '../../../../core/models/problem-details.model';
import { cleanRichHtml } from '../../../../core/ui/html-sanitize/html-sanitize';
import { ToastService } from '../../../../core/services/toast.service';
import { PermissionsService } from '../../../../core/services/permissions.service';
import {
  CourseContent,
  UpdateCourseContentRequest,
} from '../../../courses/data-access/course-content.models';
import { CourseContentService } from '../../../courses/data-access/course-content.service';
import { CourseHtmlPageService } from '../../../courses/data-access/course-html-page.service';
import { htmlPageDocument, sanitizeHtmlPage } from '../../../courses/data-access/html-page';
import { interactiveHtmlDocument } from '../../../courses/data-access/interactive-html';
import {
  type EditableActivity,
  type NewActivity,
  type RuleGroup,
  type Section,
  isEditableActivity,
} from '../../data-access/roadmap/roadmap.models';
import { RoadmapStore } from '../../data-access/roadmap/roadmap.store';
import { canBePrerequisite } from '../../domain/prerequisite-policy';
import { editedNodeWith } from '../entity-editor-dialog/editor-mappers';
import {
  previousPrerequisiteOf,
  readingNodeFor,
  requirementGroupsOf,
  requirementRuleOf,
} from './resource-wizard.creation';
import type {
  BatchItemSubmission,
  ResourceUploadPort,
  UploadedFile,
} from './resource-wizard.batch';
import { ResourceWizardComponent } from './resource-wizard.component';
import {
  draftOfTarget,
  previousNodeIn,
  sameAvailability,
  sameRequirement,
  type ResourceEditSeed,
  type ResourceEditTarget,
} from './resource-wizard.edit';
import {
  RESOURCE_TITLE_MAX_LENGTH,
  RESOURCE_TITLE_MIN_LENGTH,
  availabilityWindow,
  resourceRowKey,
  textSourceOf,
  withFinalStop,
  withoutFinalStop,
  type ResourceDraft,
  type ServerFieldError,
  type WizardPanelRow,
} from './resource-wizard.state';
import { uploadResourceFile } from './resource-wizard.upload';

/** A resource already published by a try of the alta; a retry reuses it instead of publishing it again. */
interface PublishedResource {
  readonly key: string;
  readonly contentId: string;
  readonly resourceUrl: string | undefined;
}

/** The content of a resource is in Courses; the reading node of the unit failed. */
class NodeStageError extends Error {
  constructor(readonly original: unknown) {
    super('node stage failed');
  }
}

/** What happened to one resource of the batch in this try. */
interface ItemResult {
  readonly item: BatchItemSubmission;
  readonly failed: boolean;
  readonly error: unknown;
}

/**
 * The wizard of the resources of a unit, with what they need to exist. For each resource in order,
 * it puts the content in Courses (the same services the course editor uses; a file is already there
 * when the wizard uploaded it) and then creates its reading node at the end of the unit, with its
 * availability and its requirement. A failure does not stop the rest: the created resources leave
 * the list, and the failed ones stay with their message to be tried again.
 */
@Component({
  selector: 'app-resource-wizard-host',
  imports: [
    GenericButton,
    GenericCallout,
    GenericConfirmModal,
    GenericSpinner,
    ResourceWizardComponent,
    TPipe,
  ],
  templateUrl: './resource-wizard-host.component.html',
  styleUrl: './resource-wizard-host.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ResourceWizardHostComponent implements OnInit {
  private readonly store = inject(RoadmapStore);
  private readonly i18n = inject(I18nPort);
  private readonly toast = inject(ToastService);
  private readonly contents = inject(CourseContentService);
  private readonly htmlPages = inject(CourseHtmlPageService);
  private readonly permissions = inject(PermissionsService);
  protected readonly allowInteractiveHtml = computed(
    () => !!this.courseSectionId() && this.permissions.can('publishInteractiveHtml'),
  );

  /** Unit the resources go into. */
  readonly unitId = input.required<string>();
  /** Courses section the files and pages are published in; empty for a unit of its own roadmap. */
  readonly courseSectionId = input('');
  /** The rows of the unit as the list shows them, before the new resources. */
  readonly unitRows = input<readonly WizardPanelRow[]>([]);
  /** Edit mode: the resource to change, with its node. Null builds new resources instead. */
  readonly edit = input<ResourceEditTarget | null>(null);
  /** Shown inside a page, under the shell, and not as a layer over the whole window. */
  readonly onPage = input(false);

  /** Every resource was added (or the edit saved): the parent reloads its list and closes the wizard. */
  readonly finished = output<void>();
  /** Some resources were added and others failed: the parent reloads its list and the wizard stays. */
  readonly progressed = output<void>();
  /** The wizard is closed without adding anything. */
  readonly closed = output<void>();
  /** Edit mode: the teacher asks to delete the resource; the parent confirms and removes it. */
  readonly deleteRequested = output<void>();

  /** The wizard inside: a page draws its steps beside its own title. */
  readonly wizard = viewChild(ResourceWizardComponent);

  /** Edit mode: the draft the wizard opens with, once the text of a text resource is read. */
  protected readonly editSeed = signal<ResourceEditSeed | null>(null);
  protected readonly editLoadFailed = signal(false);
  /** The text of a text resource as Courses holds it: the save only sends it when it changed. */
  private editText = '';
  /** The resource as Courses holds it when the wizard opened: what the save compares to. */
  private loaded: ResourceEditTarget | null = null;
  /** The content revision and values read when the edit wizard opened. */
  private loadedContent: CourseContent | null = null;

  protected readonly unit = computed(() => this.store.sectionById(this.unitId()));
  protected readonly unitTitle = computed(() => this.unit()?.name ?? '');
  protected readonly previousTitle = computed(() => {
    const unit = this.unit();
    return unit ? (previousPrerequisiteOf(unit)?.name ?? null) : null;
  });
  protected readonly requirementGroups = computed(() => {
    this.i18n.lang();
    return requirementGroupsOf(
      this.store.sections(),
      this.unitId(),
      this.i18n.t('resourceWizard.requirements.laterUnit'),
    );
  });

  protected readonly busy = signal(false);
  protected readonly errorMessage = signal('');
  /** The reason each failed resource gave, by its id; the list marks them. */
  protected readonly itemErrors = signal<Record<number, string>>({});
  protected readonly leaveConfirmation = signal(false);

  /** Uploads of the wizard: they start on pick, in Courses, with the course the alta belongs to. */
  protected readonly uploadPort: ResourceUploadPort = {
    start: (file, title) => {
      const cohortId = this.store.courseCohortId();
      if (!cohortId)
        return throwError(() => new Error(this.i18n.t('resourceWizard.errors.courseNotLoaded')));
      return uploadResourceFile(
        this.contents,
        cohortId,
        this.courseSectionId() || undefined,
        file,
        title,
      );
    },
    discard: contentId => {
      const removal = this.deleteQuietly(contentId);
      if (this.leavingRemovals) this.leavingRemovals.push(removal);
      else removal.subscribe();
    },
    describe: error => this.contentReasonOf(error),
  };

  /** Content published by a try whose node failed, by resource id: the retry reuses it. */
  private readonly published = new Map<number, PublishedResource>();
  /** While leaving, the upload removals to wait for before the list is read again. */
  private leavingRemovals: Observable<void>[] | null = null;
  /**
   * Rows of content this wizard still holds for a retry. Courses lists it as a resource without
   * node, but it is the same resource the wizard shows in green: the panel must not show it twice.
   */
  private readonly heldRowKeys = signal<ReadonlySet<string>>(new Set());
  protected readonly panelRows = computed(() => {
    const held = this.heldRowKeys();
    return this.unitRows().filter(row => !held.has(row.id));
  });

  /**
   * Adds the resources of the batch, one by one and in order. Each one is created after the one
   * before it, so the requirement «seguir el orden» chains to the one just added.
   */
  protected onSubmitted(items: readonly BatchItemSubmission[]): void {
    if (this.busy()) return;
    if (this.edit()) {
      const [item] = items;
      if (item && this.loaded && this.loadedContent)
        this.saveEdit(this.loaded, this.loadedContent, item);
      return;
    }
    const cohortId = this.store.courseCohortId();
    const unit = this.unit();
    if (!cohortId || !unit) {
      this.errorMessage.set(this.i18n.t('resourceWizard.errors.courseNotLoaded'));
      return;
    }
    this.busy.set(true);
    this.errorMessage.set('');
    this.itemErrors.set({});
    const sectionId = this.courseSectionId() || undefined;
    const total = items.length;
    let created = 0;
    // A name another resource of the unit already uses is refused before anything is published.
    const duplicate = items.find(
      (item, index) =>
        items.findIndex(
          other => other.draft.title.trim().toLowerCase() === item.draft.title.trim().toLowerCase(),
        ) !== index || this.duplicateNameOf(unit, item),
    );
    if (duplicate) {
      this.busy.set(false);
      this.wizard()?.showServerError(duplicate.id, {
        field: 'title',
        message: this.i18n.t('resourceWizard.errors.duplicateName'),
      });
      return;
    }
    // A resource taken out of the batch after a failed try no longer needs what it published.
    const submitted = new Set(items.map(item => item.id));
    const removed = [...this.published.keys()].filter(id => !submitted.has(id));

    this.discardAll(removed)
      .pipe(
        switchMap(() => from(items)),
        concatMap(item =>
          this.addItem(unit.id, cohortId, sectionId, item).pipe(
            tap(() => {
              created++;
              const contentId = item.file?.contentId ?? this.published.get(item.id)?.contentId;
              this.published.delete(item.id);
              if (contentId) {
                this.heldRowKeys.update(keys => {
                  const next = new Set(keys);
                  next.delete(resourceRowKey(contentId));
                  return next;
                });
              }
              this.wizard()?.forget([item.id]);
            }),
            map((): ItemResult => ({ item, failed: false, error: undefined })),
            catchError((error: unknown) => of<ItemResult>({ item, failed: true, error })),
          ),
        ),
        toArray(),
        finalize(() => this.busy.set(false)),
      )
      .subscribe(results => this.settle(results, created, total));
  }

  /** Ends an alta: all added, or the failed ones named with their reason, to try again. */
  private settle(results: readonly ItemResult[], created: number, total: number): void {
    const failed = results.filter(result => result.failed);
    if (failed.length === 0) {
      this.published.clear();
      const unit = this.unitTitle();
      this.toast.show(
        'success',
        total === 1
          ? this.i18n.t('resourceWizard.added', { unit })
          : this.i18n.t('resourceWizard.addedMany', { count: total, unit }),
        undefined,
        3000,
      );
      this.finished.emit();
      return;
    }
    const messages: Record<number, string> = {};
    const lines: string[] = [];
    const fieldFailures: { id: number; field: ServerFieldError }[] = [];
    if (created > 0) {
      lines.push(this.i18n.t('resourceWizard.errors.partialDone', { created, total }));
    }
    for (const { item, error } of failed) {
      const message = this.messageOf(error);
      messages[item.id] = message;
      lines.push(
        `${this.i18n.t('resourceWizard.errors.itemFailed', { name: item.draft.title.trim() })} ${message}`,
      );
      if (error instanceof NodeStageError) {
        const field = this.serverFieldOf(error.original, item.draft);
        if (field) fieldFailures.push({ id: item.id, field });
      }
    }
    this.itemErrors.set(messages);
    this.errorMessage.set(lines.join(' '));
    if (created > 0) this.progressed.emit();
    // The first resource the roadmap refused on a field opens on step 1, with that field marked.
    const first = fieldFailures[0];
    if (first) this.wizard()?.showServerError(first.id, first.field);
  }

  /** What one failure says: the node failed (the content is there) or the content did not get in. */
  private messageOf(error: unknown): string {
    const nodeFailed = error instanceof NodeStageError;
    const cause = nodeFailed ? error.original : error;
    // A node failure comes from the roadmap; a content failure comes from Courses as an ApiError, whose
    // status lives in its problem: only the core helper reads that, the roadmap one would say «sin detalle».
    const reason = withoutFinalStop(
      nodeFailed
        ? this.store.failureMessage(cause, this.i18n.t('resourceWizard.errors.unknownReason'))
        : this.contentReasonOf(cause),
    );
    return this.i18n.t(
      nodeFailed ? 'resourceWizard.errors.nodeFailed' : 'resourceWizard.errors.contentFailed',
      { reason },
    );
  }

  /**
   * Why content did not get in. The PUT of the bytes to the file storage fails with a plain `Error`
   * («Upload failed with status 403», «Network error during upload»), which the core helper rightly
   * never shows as text: here it is told by its meaning instead of as «unexpected error».
   */
  private contentReasonOf(error: unknown): string {
    if (error instanceof Error && !(error instanceof ApiError)) {
      const refused = /^Upload failed with status (\d+)/.exec(error.message);
      if (refused)
        return this.i18n.t('resourceWizard.errors.storageRefused', { status: refused[1] });
      if (error.message === 'Network error during upload')
        return this.i18n.t('resourceWizard.errors.storageUnreachable');
    }
    return userErrorMessage(error, this.i18n);
  }

  /**
   * The field of the resource the roadmap named in its refusal, with the text to show there: the
   * title («name»), the description, or the address, which is the link or the video of the kind.
   * Null when the refusal names no field of the resource.
   */
  private serverFieldOf(cause: unknown, draft: ResourceDraft): ServerFieldError | null {
    // The roadmap refuses a name already used in the unit without a field error: it is the title.
    if (isDuplicateNodeName(cause)) {
      return { field: 'title', message: this.i18n.t('resourceWizard.errors.titleDuplicate') };
    }
    for (const name of fieldNamesOf(cause)) {
      if (name === 'name') {
        const fallback = this.i18n.t('resourceWizard.errors.titleLength', {
          min: RESOURCE_TITLE_MIN_LENGTH,
          max: RESOURCE_TITLE_MAX_LENGTH,
        });
        return {
          field: 'title',
          message: withFinalStop(this.store.failureMessage(cause, fallback)),
        };
      }
      if (name === 'description') {
        return { field: 'description', message: this.i18n.t('resourceWizard.errors.fieldRefused') };
      }
      const isAddress = name === 'resource_url' || name === 'resourceUrl';
      if (isAddress && (draft.kind === 'link' || draft.kind === 'video')) {
        return { field: draft.kind, message: this.i18n.t('resourceWizard.errors.fieldRefused') };
      }
    }
    return null;
  }

  /** Edit mode: reads the text of a text resource, then opens the wizard with what Courses holds. */
  ngOnInit(): void {
    const target = this.edit();
    if (!target) return;
    this.contents
      .getContent(target.contentId)
      .pipe(
        switchMap(content =>
          target.kind === 'text'
            ? (target.textFormat === 'interactive'
                ? this.htmlPages.sourceInteractive(target.contentId)
                : this.htmlPages.source(target.contentId)
              ).pipe(map(text => ({ content, text })))
            : of({ content, text: '' }),
        ),
      )
      .subscribe({
        next: ({ content, text }) => {
          // What Courses holds now: its title and description, and the text of a text resource.
          this.loadedContent = content;
          this.loaded = { ...target, title: content.title, description: content.description ?? '' };
          this.editText = text;
          this.editSeed.set(this.seedOf(this.loaded, text));
        },
        error: () => this.editLoadFailed.set(true),
      });
  }

  private seedOf(target: ResourceEditTarget, text: string): ResourceEditSeed {
    return {
      rowKey: target.rowKey,
      originalTitle: target.title,
      draft: draftOfTarget(target, text),
      availability: target.availability,
      requirement: target.requirement,
    };
  }

  /**
   * Edit mode: saves what changed, in order. The title and the description go first (with the
   * revision read when the wizard opened), then the content (a new file or address, a new text), then the node
   * (name, window and requirement). A step that failed stops the rest; the ones before it stay saved.
   */
  private saveEdit(
    target: ResourceEditTarget,
    base: CourseContent,
    item: BatchItemSubmission,
  ): void {
    const cohortId = this.store.courseCohortId();
    const unit = this.unit();
    if (!cohortId || !unit) {
      this.errorMessage.set(this.i18n.t('resourceWizard.errors.courseNotLoaded'));
      return;
    }
    this.busy.set(true);
    this.errorMessage.set('');
    const sectionId = this.courseSectionId() || undefined;
    let persisted = false;
    this.saveDetails(base, item)
      .pipe(
        tap(() => (persisted = true)),
        switchMap(() => this.saveContent(target, item, cohortId, sectionId)),
        tap(() => (persisted = true)),
        switchMap(contentId => this.saveNode(target, unit, item, contentId)),
        finalize(() => this.busy.set(false)),
      )
      .subscribe({
        complete: () => this.finished.emit(),
        error: (error: unknown) => {
          if (persisted) this.progressed.emit();
          const field = this.serverFieldOf(error, item.draft);
          const wizard = this.wizard();
          if (field && wizard) {
            // The refusal is told once, under its field: it goes away when the field changes,
            // while a copy in the footer would stay until the next save.
            this.errorMessage.set('');
            wizard.showServerError(wizard.batch.active().id, field);
            return;
          }
          this.errorMessage.set(this.editMessageOf(error));
        },
      });
  }

  /** The title and the description, when one of them changed. */
  private saveDetails(base: CourseContent, item: BatchItemSubmission): Observable<unknown> {
    const title = item.draft.title.trim();
    const description = item.draft.description.trim();
    const request: UpdateCourseContentRequest = {
      ...(title !== base.title.trim() ? { title } : {}),
      ...(description !== (base.description ?? '').trim() ? { description } : {}),
    };
    if (Object.keys(request).length === 0) return of(base);
    if (base.rowVersion === undefined) {
      return throwError(() => new Error('The content has no revision.'));
    }
    return this.contents.updateContent(base.id, request, base.rowVersion);
  }

  /**
   * The content itself, only when the teacher gave a new file, address or text. Emits the id the
   * resource has afterwards: a page changed in HTML is a new content, whose nodes the service moves.
   */
  private saveContent(
    target: ResourceEditTarget,
    item: BatchItemSubmission,
    cohortId: string,
    sectionId: string | undefined,
  ): Observable<string> {
    const draft = item.draft;
    const id = target.contentId;
    const same = (): Observable<string> => of(id);
    switch (target.kind) {
      case 'file':
        // A file replaces the previous version under the same id: its nodes keep it.
        return draft.file ? this.contents.replaceFile(id, draft.file).pipe(map(() => id)) : same();
      case 'link':
        return draft.linkUrl.trim() === target.url.trim()
          ? same()
          : this.contents.replaceExternal(id, draft.linkUrl.trim()).pipe(map(() => id));
      case 'video':
        return draft.videoUrl.trim() === target.url.trim()
          ? same()
          : this.contents.replaceExternal(id, draft.videoUrl.trim()).pipe(map(() => id));
      case 'text': {
        const source = textSourceOf(draft, draft.textFormat);
        if (draft.textFormat === target.textFormat && source === this.editText) return same();
        const title = draft.title.trim();
        if (draft.textFormat === 'interactive' || target.textFormat === 'interactive') {
          const interactive = draft.textFormat === 'interactive';
          const file = interactive
            ? new File([interactiveHtmlDocument(source)], `${title}.html`, { type: 'text/html' })
            : draft.textFormat === 'markdown'
              ? new File([source], `${title}.md`, { type: 'text/markdown' })
              : new File(
                  [htmlPageDocument(sanitizeHtmlPage(source).html, title)],
                  `${title}.html`,
                  { type: 'text/html' },
                );
          if (interactive !== (target.textFormat === 'interactive')) {
            return this.contents
              .republishAs(cohortId, sectionId, id, {
                type: interactive ? 'HTML_INTERACTIVE' : 'FILE',
                title,
                file,
              })
              .pipe(map(content => content.id));
          }
          return this.contents.replaceFile(id, file).pipe(map(() => id));
        }
        if (draft.textFormat === 'html') {
          return this.htmlPages
            .replace(cohortId, sectionId, id, title, cleanRichHtml(source))
            .pipe(map(replacement => replacement.content.id));
        }
        const file = new File([source], `${title}.md`, { type: 'text/markdown' });
        return this.contents.replaceFile(id, file).pipe(map(() => id));
      }
      default:
        return same();
    }
  }

  /**
   * The node of the resource, only when its name, its window or its requirement changed. The name
   * follows the title when they were the same, as the node was made from the title. A resource
   * without node gets one when the teacher sets its window or its requirement.
   */
  private saveNode(
    target: ResourceEditTarget,
    unit: Section,
    item: BatchItemSubmission,
    contentId: string,
  ): Observable<unknown> {
    const node = target.node;
    const title = item.draft.title.trim();
    const windowChanged = !sameAvailability(item.availability, target.availability);
    const requirementChanged = !sameRequirement(item.requirement, target.requirement);
    if (!node || !isEditableActivity(node)) {
      if (!windowChanged && !requirementChanged) return of(undefined);
      const resourceUrl =
        target.kind === 'link'
          ? item.draft.linkUrl.trim()
          : target.kind === 'video'
            ? item.draft.videoUrl.trim()
            : undefined;
      return this.addNode(unit.id, item, { key: '', contentId, resourceUrl });
    }
    const renamed = title !== target.title.trim() && node.name === target.title;
    if (!renamed && !windowChanged && !requirementChanged) return of(undefined);

    const window = availabilityWindow(item.availability);
    const dto: NewActivity = {
      ...editedNodeWith(node, { name: renamed ? title : node.name, isMandatory: node.isMandatory }),
      ...(windowChanged
        ? {
            availableFrom: window.availableFrom,
            availableUntil: window.availableUntil,
            replaceBoundaries: true,
          }
        : {}),
    };
    const previous = previousNodeIn(unit.activities, node.id, canBePrerequisite);
    const requirement = item.requirement;
    const ids =
      requirement.kind === 'pick'
        ? [...requirement.picked]
        : requirement.kind === 'order' && previous
          ? [previous.id]
          : [];
    const changes = requirementChanged ? { ruleIds: ids, ruleMode: 'AND' as const } : {};
    return new Observable<void>(subscriber => {
      this.store.saveNodeEdit(
        unit.id,
        node,
        dto,
        changes,
        () => {
          subscriber.next();
          subscriber.complete();
        },
        error => subscriber.error(error),
        { inlineError: true },
      );
    });
  }

  /** What a failed edit says: a revision that moved (someone saved first) or the reason of the failure. */
  private editMessageOf(error: unknown): string {
    // Also a 409, but it is the name, not a revision that moved.
    if (isDuplicateNodeName(error)) return this.i18n.t('resourceWizard.errors.titleDuplicate');
    if ([409, 412].includes(errorStatus(error)))
      return this.i18n.t('resourceWizard.errors.conflict');
    return this.store.failureMessage(error, this.i18n.t('resourceWizard.errors.unknownReason'));
  }

  /** Close: with something written, the teacher confirms first. */
  protected requestClose(): void {
    if (this.busy()) return;
    if (this.hasUnsavedWork()) {
      this.leaveConfirmation.set(true);
      return;
    }
    this.closed.emit();
  }

  /** Whether leaving would lose something: what was written, or content already published. */
  hasUnsavedWork(): boolean {
    return !!this.wizard()?.hasWritten() || this.published.size > 0;
  }

  /**
   * Removes what the wizard already put in Courses and will not use (uploaded files, content whose
   * node failed), and ends when all of it is gone. The list is read again if it was showing them.
   * @returns an observable that ends when the content is removed
   */
  discardWork(): Observable<void> {
    const removals: Observable<void>[] = [];
    this.leavingRemovals = removals;
    this.wizard()?.discardUploads();
    this.leavingRemovals = null;
    removals.push(this.discardAll([...this.published.keys()]));
    const listShowsThem = this.heldRowKeys().size > 0;
    this.busy.set(true);
    // The list is read after the removals: read before, it would still show what was discarded.
    return forkJoin(removals).pipe(
      tap(() => {
        if (listShowsThem) this.progressed.emit();
      }),
      map(() => undefined),
      finalize(() => this.busy.set(false)),
    );
  }

  protected confirmLeave(): void {
    this.leaveConfirmation.set(false);
    this.discardWork().subscribe(() => this.closed.emit());
  }

  /** One resource: its content (uploaded, or published now), then its node. */
  private addItem(
    unitId: string,
    cohortId: string,
    sectionId: string | undefined,
    item: BatchItemSubmission,
  ): Observable<void> {
    const key = fingerprintOf(item.draft);
    const cached = this.published.get(item.id);
    const reuse = cached?.key === key ? cached : null;

    let content$: Observable<PublishedResource>;
    if (reuse) {
      content$ = of(reuse);
    } else if (item.file) {
      const file = item.file;
      content$ = this.discardAll(cached ? [item.id] : []).pipe(
        switchMap(() => this.uploadedContent(item, file)),
      );
    } else {
      // What the changed resource published before goes first, so the list never shows both.
      content$ = this.discardAll(cached ? [item.id] : []).pipe(
        switchMap(() => this.publish(cohortId, item.draft, sectionId, key)),
        tap(published => this.published.set(item.id, published)),
      );
    }
    return content$.pipe(
      switchMap(published =>
        this.addNode(unitId, item, published).pipe(
          catchError((error: unknown) => {
            this.heldRowKeys.update(keys => new Set(keys).add(resourceRowKey(published.contentId)));
            return throwError(() => new NodeStageError(error));
          }),
        ),
      ),
    );
  }

  /**
   * A file the wizard uploaded is already in Courses. When the teacher renamed the resource after the
   * upload, the content takes the new title too (it needs the revision it was created with).
   */
  private uploadedContent(
    item: BatchItemSubmission,
    file: UploadedFile,
  ): Observable<PublishedResource> {
    const published: PublishedResource = {
      key: fingerprintOf(item.draft),
      contentId: file.contentId,
      resourceUrl: undefined,
    };
    const title = item.draft.title.trim();
    if (title === file.title || file.rowVersion === undefined) return of(published);
    return this.contents
      .updateContent(file.contentId, { title }, file.rowVersion)
      .pipe(map(() => published));
  }

  /** Puts a resource the wizard did not upload in Courses, the way the course editor does, by kind. */
  private publish(
    cohortId: string,
    draft: ResourceDraft,
    sectionId: string | undefined,
    key: string,
  ): Observable<PublishedResource> {
    const title = draft.title.trim();
    const done = (contentId: string, resourceUrl?: string): PublishedResource => ({
      key,
      contentId,
      resourceUrl,
    });
    switch (draft.kind) {
      case 'file': {
        if (!draft.file) return throwError(() => new Error('missing file'));
        const file = draft.file;
        return this.contents
          .publish(cohortId, { type: 'FILE', title, file }, sectionId)
          .pipe(map(content => done(content.id)));
      }
      case 'link': {
        const url = draft.linkUrl.trim();
        return this.contents
          .publish(cohortId, { type: 'LINK', title, url }, sectionId)
          .pipe(map(content => done(content.id, url)));
      }
      case 'video': {
        const url = draft.videoUrl.trim();
        return this.contents
          .publish(cohortId, { type: 'VIDEO_EXTERNAL', title, url }, sectionId)
          .pipe(map(content => done(content.id, url)));
      }
      case 'text': {
        if (draft.textFormat === 'interactive') {
          const file = new File(
            [interactiveHtmlDocument(draft.interactiveHtml ?? '')],
            `${title}.html`,
            { type: 'text/html' },
          );
          return this.contents
            .publish(cohortId, { type: 'HTML_INTERACTIVE', title, file }, sectionId)
            .pipe(map(content => done(content.id)));
        }
        if (draft.textFormat === 'html') {
          // The page is sanitized before it is saved, as the preview shows it.
          return this.htmlPages
            .publish(cohortId, sectionId, title, cleanRichHtml(draft.html))
            .pipe(map(content => done(content.id)));
        }
        const file = new File([draft.markdown], `${title}.md`, { type: 'text/markdown' });
        return this.contents
          .publish(cohortId, { type: 'FILE', title, file }, sectionId)
          .pipe(map(content => done(content.id)));
      }
      default:
        return throwError(() => new Error('missing kind'));
    }
  }

  /** The reading node of the resource at the end of its unit, with its window and its requirement. */
  private addNode(
    unitId: string,
    submission: BatchItemSubmission,
    published: PublishedResource,
  ): Observable<void> {
    return new Observable<void>(subscriber => {
      const unit = this.store.sectionById(unitId);
      if (!unit) {
        subscriber.error(new Error('unit missing'));
        return;
      }
      // A retry whose create reached the roadmap finds its node: it is updated, never created twice.
      const reused = this.reusableNodeOf(unit, submission, published);
      // «Seguir el orden» requires the last resource of the unit at this moment: the one just added.
      const previous = previousPrerequisiteOf(unit);
      const rule = requirementRuleOf(
        submission.requirement,
        previous && previous.id !== reused?.id ? previous : undefined,
      );
      const desired = readingNodeFor({
        title: submission.draft.title.trim(),
        description: submission.draft.description,
        contentId: published.contentId,
        resourceUrl: published.resourceUrl,
        window: availabilityWindow(submission.availability),
      });
      if (reused) {
        this.patchNode(unitId, reused, desired, rule, subscriber);
        return;
      }
      this.createNode(unitId, desired, rule, subscriber);
    });
  }

  /** Creates the node of a resource (the normal path) when the unit does not have it yet. */
  private createNode(
    unitId: string,
    node: NewActivity,
    rule: ReturnType<typeof requirementRuleOf>,
    subscriber: Subscriber<void>,
  ): void {
    this.store.addActivityAt(
      unitId,
      node,
      '__end',
      created => {
        if (!created) {
          subscriber.error(new Error('node not created'));
          return;
        }
        subscriber.next();
        subscriber.complete();
      },
      error => subscriber.error(error),
      rule,
      { silent: true, awaitReload: true },
    );
  }

  /** The node of a resource that a previous try already created: its own window and rule are updated. */
  private patchNode(
    unitId: string,
    node: EditableActivity,
    desired: NewActivity,
    rule: ReturnType<typeof requirementRuleOf>,
    subscriber: Subscriber<void>,
  ): void {
    const ids = requirementIds(rule);
    const dto: NewActivity = {
      ...editedNodeWith(node, { name: desired.name, isMandatory: true }),
      contentId: desired.contentId,
      ...(desired.resourceUrl ? { resourceUrl: desired.resourceUrl } : {}),
      ...(desired.availableFrom ? { availableFrom: desired.availableFrom } : {}),
      ...(desired.availableUntil ? { availableUntil: desired.availableUntil } : {}),
      replaceBoundaries: true,
    };
    this.store.saveNodeEdit(
      unitId,
      node,
      dto,
      { ruleIds: ids, ruleMode: 'AND' },
      () => {
        subscriber.next();
        subscriber.complete();
      },
      error => subscriber.error(error),
      { inlineError: true },
    );
  }

  /** The node this resource already created: same name and same content or address of the unit. */
  private reusableNodeOf(
    unit: Section,
    submission: BatchItemSubmission,
    published: PublishedResource,
  ): EditableActivity | undefined {
    const name = submission.draft.title.trim().toLowerCase();
    // Only a node of a content this wizard published: the same name and address on a node that
    // was already there is somebody else's, and patching it would orphan its own content.
    const own = new Set([...this.ownContentIdsOf(submission), published.contentId]);
    return unit.activities
      .filter(isEditableActivity)
      .find(
        node =>
          node.name.trim().toLowerCase() === name && !!node.contentId && own.has(node.contentId),
      );
  }

  /**
   * Whether another node of the unit (a resource or a challenge: the roadmap refuses a repeated name) already
   * uses the title the submission would create. The
   * resource the wizard published for a failed try is not a duplicate: its node is the one the
   * retry reuses.
   */
  private duplicateNameOf(unit: Section, submission: BatchItemSubmission): boolean {
    const title = submission.draft.title.trim().toLowerCase();
    const ownContentIds = this.ownContentIdsOf(submission);
    return unit.activities.filter(isEditableActivity).some(node => {
      if (node.name.trim().toLowerCase() !== title) return false;
      // A node of the same name is a duplicate unless it reads a content this wizard published.
      return !(node.contentId && ownContentIds.has(node.contentId));
    });
  }

  /** Contents this wizard published (or uploaded) for the submission, kept across a retry. */
  private ownContentIdsOf(submission: BatchItemSubmission): ReadonlySet<string> {
    const ids = new Set<string>();
    if (submission.file) ids.add(submission.file.contentId);
    const cached = this.published.get(submission.id);
    if (cached) ids.add(cached.contentId);
    return ids;
  }

  /** Deletes the content these tries published and will not use, and ends when all of it is done. */
  private discardAll(ids: readonly number[]): Observable<void> {
    const removals = ids.flatMap(id => {
      const published = this.published.get(id);
      this.published.delete(id);
      return published ? [this.deleteQuietly(published.contentId)] : [];
    });
    return removals.length === 0 ? of(undefined) : forkJoin(removals).pipe(map(() => undefined));
  }

  /** Deletes content nobody uses. It always ends: a failure only leaves that record behind. */
  private deleteQuietly(contentId: string): Observable<void> {
    return this.contents.deleteContent(contentId, { quiet: true }).pipe(
      map(() => undefined),
      defaultIfEmpty(undefined),
      // error-toast-exempt: removing unused content is best effort; failure only leaves an orphaned record.
      catchError(() => of(undefined)),
    );
  }
}

/** What makes two drafts publish the same content: the kind, the title and what the kind carries. */
function fingerprintOf(draft: ResourceDraft): string {
  return [
    draft.kind,
    draft.title.trim(),
    draft.linkUrl.trim(),
    draft.videoUrl.trim(),
    draft.file?.name ?? '',
    draft.file?.size ?? 0,
    draft.textFormat,
    textSourceOf(draft, draft.textFormat),
  ].join('\u0001');
}

/** The field names of the `errors[]` of a refused request; empty when it names none. */
/** The roadmap refused the name because another node of the unit already has it. */
function isDuplicateNodeName(cause: unknown): boolean {
  if (typeof cause !== 'object' || cause === null) return false;
  const failure = cause as { backendCode?: unknown; code?: unknown };
  return [failure.backendCode, failure.code].some(
    code => code === 'ROADMAP_NODE_DUPLICATE_NAME' || code === 'node.duplicate-name',
  );
}

function fieldNamesOf(cause: unknown): string[] {
  if (typeof cause !== 'object' || cause === null) return [];
  const errors = (cause as { fieldErrors?: unknown }).fieldErrors;
  if (!Array.isArray(errors)) return [];
  return errors.flatMap((item: unknown): string[] => {
    if (typeof item !== 'object' || item === null) return [];
    const field = (item as { field?: unknown }).field;
    return typeof field === 'string' ? [field] : [];
  });
}

/** The ids of a flat rule, for the changes of a node this wizard updates instead of creating. */
function requirementIds(rule: RuleGroup | undefined): string[] {
  return rule
    ? rule.operands.flatMap(operand => ('elementId' in operand ? [operand.elementId] : []))
    : [];
}
