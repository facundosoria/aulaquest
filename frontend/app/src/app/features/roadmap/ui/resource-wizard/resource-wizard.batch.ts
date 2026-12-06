import { computed, signal, type Signal, type WritableSignal } from '@angular/core';
import { Observable, Subscription } from 'rxjs';

import {
  ResourceWizardState,
  comparableTitle,
  emptyAvailability,
  emptyRequirement,
  type AvailabilityDraft,
  type RequirementDraft,
  type ResourceDraft,
  type ResourceKind,
  type ServerFieldError,
  type SharedWizardSignals,
  type WizardStep,
  type WizardSubmission,
} from './resource-wizard.state';
import type { ResourceUploadEvent } from './resource-wizard.upload';

/** A batch adds up to this many resources at once; they are still created one by one. */
export const MAX_BATCH_RESOURCES = 25;

/** Where a file of the batch stands in Courses. `ready` keeps the confirmed content to reuse. */
export type UploadStatus =
  | { readonly kind: 'none' }
  | {
      readonly kind: 'uploading';
      readonly percent: number;
      readonly contentId: string | null;
      readonly title: string;
    }
  | {
      readonly kind: 'ready';
      readonly contentId: string;
      readonly rowVersion: number | undefined;
      readonly title: string;
    }
  | { readonly kind: 'failed'; readonly reason: string };

/** The uploaded file of a resource, handed to the parent with its submission. */
export interface UploadedFile {
  readonly contentId: string;
  /** The title the content was created with; the parent renames it when the teacher changed it. */
  readonly title: string;
  readonly rowVersion: number | undefined;
}

/** What the batch needs from the parent to upload a file: start it, drop it, and read an error. */
export interface ResourceUploadPort {
  start(file: File, title: string): Observable<ResourceUploadEvent>;
  discard(contentId: string): void;
  describe(error: unknown): string;
}

/** One resource of the batch: what is written for it, and its upload. */
export interface BatchEntry {
  readonly id: number;
  readonly state: ResourceWizardState;
  readonly upload: WritableSignal<UploadStatus>;
}

/** A resource ready to be added: its draft with its own availability and requirement. */
export interface BatchItemSubmission extends WizardSubmission {
  readonly id: number;
  readonly file: UploadedFile | null;
}

/** What is still to check in a resource, for the state shown in the list. */
export type MissingPart = 'type' | 'title' | 'content' | 'invalid' | 'duplicate';

/** Content of other kinds that the resource keeps and would be dropped by continuing. */
export interface LeftoverNotice {
  readonly id: number;
  readonly title: string;
  readonly kinds: readonly ResourceKind[];
}

/**
 * The resources of one alta, up to `MAX_BATCH_RESOURCES`. Each one keeps its own content, upload,
 * availability and requirement; only the steps are common to all of them. Files upload as soon as
 * they are picked, in the background, and the alta waits for them.
 */
export class ResourceBatchState {
  private nextId = 1;
  private readonly entries = signal<readonly BatchEntry[]>([]);
  private readonly subscriptions = new Map<number, Subscription>();
  private readonly shared: SharedWizardSignals;

  /** Id of the resource shown in the editor. */
  readonly activeId = signal(0);
  readonly count = computed(() => this.entries().length);
  readonly canAdd = computed(() => this.count() < MAX_BATCH_RESOURCES);
  readonly items: Signal<readonly BatchEntry[]> = this.entries.asReadonly();
  readonly active = computed<BatchEntry>(() => {
    const entries = this.entries();
    return entries.find(entry => entry.id === this.activeId()) ?? entries[0];
  });
  /** Uploads still running: the final button waits for them. */
  readonly pendingUploads = computed(
    () => this.entries().filter(entry => entry.upload().kind === 'uploading').length,
  );

  /**
   * @param port Current upload port, read when a file is picked. Null: files are kept without
   * uploading (the parent that publishes them then does it on submit).
   * @param unitTitles Titles already used in the unit (without the resource being edited): a new
   * title cannot repeat one of them, as the roadmap refuses two nodes with the same name in a unit.
   */
  constructor(
    private readonly port: () => ResourceUploadPort | null,
    private readonly unitTitles: () => readonly string[] = () => [],
  ) {
    this.shared = {
      availability: signal(emptyAvailability()),
      requirement: signal(emptyRequirement()),
      step: signal<WizardStep>(1),
      reached: signal<WizardStep>(1),
      contentErrorsShown: signal(false),
      availabilityErrorsShown: signal(false),
      requirementErrorsShown: signal(false),
      contentValid: computed(() =>
        this.entries().every(entry => entry.state.issues().length === 0),
      ),
    };
    this.entries.set([this.createEntry()]);
    this.activeId.set(this.entries()[0].id);
  }

  /** The state of the resource in the editor. Its steps are the batch's; its settings are its own. */
  get state(): ResourceWizardState {
    return this.active().state;
  }

  /**
   * Edit mode: the one resource starts from what Courses holds, with its availability and its
   * requirement. Every step is open at once, as the edit of a resource asks.
   */
  seed(draft: ResourceDraft, availability: AvailabilityDraft, requirement: RequirementDraft): void {
    this.active().state.draft.set(draft);
    // The file of the resource is already in Courses: the edit needs no new one to go on.
    this.active().state.keepsFile.set(draft.kind === 'file');
    this.active().state.availability.set(availability);
    this.active().state.requirement.set(requirement);
    this.shared.reached.set(3);
  }

  /** Adds an empty resource at the end and shows it. False when the batch is full. */
  add(): boolean {
    if (!this.canAdd()) return false;
    const entry = this.createEntry();
    this.entries.update(entries => [...entries, entry]);
    this.activeId.set(entry.id);
    return true;
  }

  /** Shows another resource of the batch. */
  select(id: number): void {
    if (this.entries().some(entry => entry.id === id)) this.activeId.set(id);
  }

  /**
   * Opens step 1 with the resource the roadmap refused, selected, and marks the field. Going back to
   * step 1 is always allowed, so this does not depend on the resource being valid.
   */
  showServerError(id: number, error: ServerFieldError): void {
    const entry = this.find(id);
    if (!entry) return;
    this.select(id);
    this.goTo(1);
    entry.state.serverError.set(error);
  }

  /** Moves the editor to the previous or the next resource, as the arrows do. */
  move(delta: -1 | 1): void {
    const entries = this.entries();
    const index = entries.findIndex(entry => entry.id === this.activeId());
    const target = entries[index + delta];
    if (target) this.activeId.set(target.id);
  }

  /**
   * Moves a resource to another place of the list. The order of the list is the order of the alta, so
   * the selected resource stays selected wherever it ends up. Returns the new position (zero-based),
   * or null when nothing moved.
   */
  reorder(from: number, to: number): number | null {
    const entries = [...this.entries()];
    if (from === to || from < 0 || to < 0 || from >= entries.length || to >= entries.length) {
      return null;
    }
    const [entry] = entries.splice(from, 1);
    entries.splice(to, 0, entry);
    this.entries.set(entries);
    return to;
  }

  /** Moves a resource one place up or down; null at the ends of the list. */
  shift(id: number, delta: -1 | 1): number | null {
    const index = this.entries().findIndex(entry => entry.id === id);
    if (index < 0) return null;
    return this.reorder(index, index + delta);
  }

  /** Removes a resource and drops its upload from Courses. The last one cannot be removed. */
  remove(id: number): boolean {
    if (this.count() <= 1) return false;
    this.releaseUpload(id, true);
    this.dropEntries([id]);
    return true;
  }

  /**
   * Forgets resources that were added to the course already: their content is in use, so nothing
   * is deleted. The batch never stays empty.
   */
  forget(ids: readonly number[]): void {
    for (const id of ids) this.releaseUpload(id, false);
    this.dropEntries(ids);
    if (this.count() === 0) {
      const entry = this.createEntry();
      this.entries.set([entry]);
      this.activeId.set(entry.id);
    }
  }

  /**
   * Puts a file in the resource and starts its upload. A file that was there before is dropped with
   * its content. The title is the file's name when the teacher has not written one, as the boceto does.
   */
  attachFile(id: number, file: File): void {
    const entry = this.find(id);
    if (!entry) return;
    this.releaseUpload(id, true);
    const current = entry.state.draft().title;
    const title = current.trim() ? current : titleFromFileName(file.name);
    entry.state.patch({ file, title });
    entry.upload.set({ kind: 'none' });
    const port = this.port();
    if (!port) return;
    // Pending from the pick on: the alta waits for it even before the content exists.
    entry.upload.set({ kind: 'uploading', percent: 0, contentId: null, title: title.trim() });
    const subscription = port.start(file, title.trim()).subscribe({
      next: event => this.onUploadEvent(id, file, event),
      error: error => this.onUploadError(id, file, port.describe(error)),
    });
    this.subscriptions.set(id, subscription);
  }

  /** Quits the file of a resource: its upload is dropped. */
  removeFile(id: number): void {
    const entry = this.find(id);
    if (!entry) return;
    this.releaseUpload(id, true);
    entry.state.patch({ file: null });
    entry.upload.set({ kind: 'none' });
  }

  /** Drops every upload that the alta will not use: the teacher left the wizard. */
  discardUploads(): void {
    for (const entry of this.entries()) this.releaseUpload(entry.id, true);
  }

  /** The upload a resource is waiting on or has finished, or null. */
  uploadedOf(entry: BatchEntry): UploadedFile | null {
    const status = entry.upload();
    if (status.kind !== 'ready') return null;
    return { contentId: status.contentId, title: status.title, rowVersion: status.rowVersion };
  }

  /** What is missing in a resource, in the order the list names it. */
  missingOf(entry: BatchEntry): readonly MissingPart[] {
    const parts = new Set<MissingPart>();
    for (const issue of entry.state.issues()) {
      if (issue.field === 'kind') parts.add('type');
      else if (issue.reason === 'duplicate') parts.add('duplicate');
      else if (issue.reason !== 'missing') parts.add('invalid');
      else if (issue.field === 'title') parts.add('title');
      else parts.add('content');
    }
    return [...parts];
  }

  /** The kinds of content each resource keeps without using them: they are dropped on continuing. */
  leftovers(): readonly LeftoverNotice[] {
    return this.entries().flatMap(entry => {
      const kinds = entry.state.leftoverKinds();
      if (kinds.length === 0) return [];
      return [{ id: entry.id, title: entry.state.draft().title.trim(), kinds }];
    });
  }

  /** Drops what the resources keep from other kinds. */
  discardLeftovers(): void {
    for (const notice of this.leftovers()) {
      const entry = this.find(notice.id);
      if (!entry) continue;
      for (const kind of notice.kinds) {
        if (kind === 'file') this.removeFile(entry.id);
        else entry.state.patch(clearedFor(kind));
      }
    }
  }

  /** Navigation of the stepper. Going forward checks every resource; the editor shows the first bad one. */
  goTo(target: WizardStep): boolean {
    // Availability and requirements are per resource: the state only checks the one in the editor.
    // Content (step 1) is shared, so the state below keeps answering for it.
    for (let step = this.state.step(); step < target; step++) {
      if (step === 1 && !this.state.contentValid()) break;
      const bad = this.entries().find(entry => !entry.state.stepValid(step));
      if (bad) {
        this.activeId.set(bad.id);
        bad.state.showErrors(step);
        this.state.step.set(step);
        if (step > this.state.reached()) this.state.reached.set(step);
        return false;
      }
    }
    const ok = this.state.goTo(target);
    if (!ok && this.state.step() === 1) {
      const bad = this.entries().find(entry => entry.state.issues().length > 0);
      if (bad) this.activeId.set(bad.id);
    }
    return ok;
  }

  next(): boolean {
    const step = this.state.step();
    if (step >= 3) return false;
    return this.goTo((step + 1) as WizardStep);
  }

  back(): void {
    this.state.back();
  }

  /**
   * The resources ready to be added, in order. Null when a step is still not valid: the batch goes
   * to that step and shows its errors.
   */
  submission(): readonly BatchItemSubmission[] | null {
    const invalid = this.firstInvalidStep();
    if (invalid !== null) {
      this.goTo(invalid);
      this.state.showErrors(invalid);
      return null;
    }
    return this.entries().map(entry => ({
      id: entry.id,
      draft: entry.state.draft(),
      availability: entry.state.availability(),
      requirement: entry.state.requirement(),
      file: this.uploadedOf(entry),
    }));
  }

  /** Resources with something written, to warn before leaving. */
  hasWritten(): boolean {
    return this.entries().some(
      entry => hasAnything(entry.state.draft()) || entry.upload().kind !== 'none',
    );
  }

  private firstInvalidStep(): WizardStep | null {
    if (!this.state.contentValid()) return 1;
    const availabilityInvalid = this.entries().find(
      entry => entry.state.availabilityProblem() !== null,
    );
    if (availabilityInvalid) {
      this.activeId.set(availabilityInvalid.id);
      return 2;
    }
    const requirementInvalid = this.entries().find(
      entry => entry.state.requirementProblem() !== null,
    );
    if (requirementInvalid) {
      this.activeId.set(requirementInvalid.id);
      return 3;
    }
    return null;
  }

  /** The unit's titles, comparable: read once per change of the unit, not once per resource. */
  private readonly unitTitleSet = computed(
    () =>
      new Set(
        this.unitTitles()
          .map(comparableTitle)
          .filter(title => title !== ''),
      ),
  );

  /** Whether a resource's title is used in the unit or by another resource of the batch. */
  private isTitleTaken(id: number): boolean {
    const entries = this.entries();
    const entry = entries.find(item => item.id === id);
    const title = entry ? comparableTitle(entry.state.draft().title) : '';
    if (!title) return false;
    if (this.unitTitleSet().has(title)) return true;
    return entries.some(
      other => other.id !== id && comparableTitle(other.state.draft().title) === title,
    );
  }

  private find(id: number): BatchEntry | undefined {
    return this.entries().find(entry => entry.id === id);
  }

  private dropEntries(ids: readonly number[]): void {
    const removed = new Set(ids);
    const before = this.entries();
    const kept = before.filter(entry => !removed.has(entry.id));
    this.entries.set(kept);
    if (removed.has(this.activeId())) {
      const index = before.findIndex(entry => entry.id === this.activeId());
      const neighbour = kept[Math.max(0, Math.min(index - 1, kept.length - 1))];
      this.activeId.set(neighbour?.id ?? 0);
    }
  }

  private createEntry(): BatchEntry {
    const id = this.nextId++;
    return {
      id,
      // Step navigation and content validation remain shared, while availability and
      // requirements belong to each resource in the batch.
      state: new ResourceWizardState(
        {
          ...this.shared,
          availability: signal(emptyAvailability()),
          requirement: signal(emptyRequirement()),
        },
        () => this.isTitleTaken(id),
      ),
      upload: signal<UploadStatus>({ kind: 'none' }),
    };
  }

  /** Stops the upload of a resource; with `discard`, the content it created is deleted. */
  private releaseUpload(id: number, discard: boolean): void {
    this.subscriptions.get(id)?.unsubscribe();
    this.subscriptions.delete(id);
    const entry = this.find(id);
    if (!entry) return;
    const status = entry.upload();
    const contentId =
      status.kind === 'ready' || status.kind === 'uploading' ? status.contentId : null;
    if (discard && contentId) this.port()?.discard(contentId);
  }

  private onUploadEvent(id: number, file: File, event: ResourceUploadEvent): void {
    const entry = this.find(id);
    if (entry?.state.draft().file !== file) return;
    const title = entry.state.draft().title.trim();
    if (event.kind === 'created') {
      entry.upload.set({ kind: 'uploading', percent: 0, contentId: event.contentId, title });
    } else if (event.kind === 'progress') {
      const status = entry.upload();
      const contentId = status.kind === 'uploading' ? status.contentId : null;
      entry.upload.set({ kind: 'uploading', percent: event.percent, contentId, title });
    } else {
      this.subscriptions.delete(id);
      entry.upload.set({
        kind: 'ready',
        contentId: event.contentId,
        rowVersion: event.rowVersion,
        title,
      });
    }
  }

  private onUploadError(id: number, file: File, reason: string): void {
    const entry = this.find(id);
    this.subscriptions.delete(id);
    if (entry?.state.draft().file !== file) return;
    // The file is not kept: the teacher picks it again, so nothing waits on a file that is not there.
    entry.state.patch({ file: null });
    entry.upload.set({ kind: 'failed', reason });
  }
}

/** Title a file gets when the teacher has not written one: «apunte-unidad-2.pdf» → «Apunte unidad 2». */
export function titleFromFileName(name: string): string {
  const base = name
    .replace(/\.[^.]+$/, '')
    .replace(/[-_]+/g, ' ')
    .trim();
  return base.charAt(0).toUpperCase() + base.slice(1);
}

function clearedFor(kind: Exclude<ResourceKind, 'file'>): Partial<ResourceDraft> {
  switch (kind) {
    case 'link':
      return { linkUrl: '' };
    case 'video':
      return { videoUrl: '' };
    case 'text':
      return { markdown: '', html: '' };
  }
}

function hasAnything(draft: ResourceDraft): boolean {
  return !!(
    draft.kind !== null ||
    draft.title.trim() ||
    draft.description.trim() ||
    draft.file !== null ||
    draft.linkUrl.trim() ||
    draft.videoUrl.trim() ||
    draft.markdown.trim() ||
    draft.html.trim()
  );
}
