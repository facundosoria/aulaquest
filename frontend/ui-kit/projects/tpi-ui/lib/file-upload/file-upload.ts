import {
  booleanAttribute,
  ChangeDetectionStrategy,
  Component,
  computed,
  DestroyRef,
  effect,
  inject,
  input,
  model,
  output,
  signal,
  untracked,
} from '@angular/core';
import { GenericLiveAnnouncer } from '../a11y/live-announcer';
import { uniqueId } from '../a11y/ids';
import { GenericProgress } from '../progress/progress';
import { formatFileSize, matchesAccept } from './file-upload.utils';

/** Why `GenericFileUpload` refused a file. */
export type GenericFileUploadRejectionReason = 'type' | 'size' | 'count';

/** A file refused by `GenericFileUpload`, with the reason. */
export interface GenericFileUploadRejection {
  /** The refused file. */
  file: File;
  /** `type`: not in `accept`. `size`: larger than `maxSizeMb`. `count`: over `maxFiles`. */
  reason: GenericFileUploadRejectionReason;
}

/** One row of the file list, with its derived display data. */
interface FileRow {
  file: File;
  key: string;
  size: string;
  progress: number | null;
  error: string;
  preview: string | null;
}

/**
 * Drag-and-drop file picker with accept and size limits, a file list, per-file progress and
 * image previews. It only collects `File` objects and reports them; it never uploads anything.
 * The host performs the transfer and feeds back `progress` and `fileErrors`.
 */
@Component({
  selector: 'generic-file-upload',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [GenericProgress],
  templateUrl: './file-upload.html',
  styleUrl: './file-upload.css',
})
export class GenericFileUpload {
  /** Selected files. Two-way bindable. */
  readonly files = model<File[]>([]);
  /** `accept` list, e.g. `image/*,.pdf`. Empty accepts any file. */
  readonly accept = input('');
  /** Whether more than one file can be selected. */
  readonly multiple = input(true, { transform: booleanAttribute });
  /** Largest allowed file in MB. `0` removes the limit. */
  readonly maxSizeMb = input(10);
  /** Largest allowed number of files. `0` removes the limit. */
  readonly maxFiles = input(0);
  /** Disables the dropzone and the remove buttons. */
  readonly disabled = input(false, { transform: booleanAttribute });
  /** Shows a thumbnail for image files. */
  readonly previews = input(false, { transform: booleanAttribute });
  /** Upload progress per file name, 0 to 100. Files without an entry show no bar. */
  readonly progress = input<Record<string, number>>({});
  /** Error message per file name, e.g. a failed transfer reported by the host. */
  readonly fileErrors = input<Record<string, string>>({});
  /** Accessible name of the file input. */
  readonly ariaLabel = input('Subir archivos');
  /** Emphasised first half of the dropzone prompt. */
  readonly dropzoneLabel = input('Soltá los archivos acá');
  /** Second half of the dropzone prompt. */
  readonly dropzoneHint = input('o tocá para elegirlos');
  /** Builds the limits note under the prompt from the current limits. */
  readonly limitsHint = input((maxSizeMb: number, maxFiles: number) => {
    const parts: string[] = [];
    if (maxSizeMb > 0) parts.push(`Hasta ${maxSizeMb} MB cada uno`);
    if (maxFiles > 0) parts.push(`máximo ${maxFiles} archivos`);
    return parts.join(', ');
  });
  /** Builds the message for one refused file. */
  readonly rejectionMessage = input(
    (file: File, reason: GenericFileUploadRejectionReason, maxSizeMb: number, maxFiles: number) => {
      if (reason === 'type') return `${file.name} no es un tipo de archivo permitido`;
      if (reason === 'size') return `${file.name} supera ${maxSizeMb} MB`;
      if (maxFiles === 1) return `${file.name} no se agregó: solo se admite un archivo`;
      return `${file.name} excede el máximo de ${maxFiles} archivos`;
    },
  );
  /** Builds the accessible name of a remove button. */
  readonly removeLabel = input((name: string) => `Quitar ${name}`);

  /** Emits the newly accepted files of a selection. */
  readonly filesAdded = output<File[]>();
  /** Emits the file the user removed. */
  readonly fileRemoved = output<File>();
  /** Emits the files of a selection that were refused. Accepted files of it are still added. */
  readonly rejected = output<GenericFileUploadRejection[]>();

  protected readonly inputId = uniqueId('generic-file-upload');
  protected readonly dragging = signal(false);
  /** One message per file refused in the last selection. */
  protected readonly errors = signal<string[]>([]);

  private readonly announcer = inject(GenericLiveAnnouncer);
  /** Object URLs of the image previews, kept in sync with `files` by an effect. */
  private readonly previewUrls = signal<ReadonlyMap<File, string>>(new Map());

  protected readonly hint = computed(() => this.limitsHint()(this.maxSizeMb(), this.maxFiles()));
  protected readonly rows = computed<FileRow[]>(() => {
    const progress = this.progress();
    const errors = this.fileErrors();
    const previewUrls = this.previewUrls();
    return this.files().map((file, index) => ({
      file,
      key: `${index}-${file.name}-${file.size}`,
      size: formatFileSize(file.size),
      progress: file.name in progress ? progress[file.name] : null,
      error: errors[file.name] ?? '',
      preview: this.previews() ? (previewUrls.get(file) ?? null) : null,
    }));
  });

  constructor() {
    // Creates object URLs for new image files and revokes the ones of files that are gone, so a
    // host replacing `files` does not leak them. The side effect lives here, not in a computed.
    effect(() => {
      const files = this.files();
      const wanted = this.previews();
      untracked(() => {
        const current = this.previewUrls();
        const next = new Map<File, string>();
        for (const file of wanted ? files : []) {
          const url = current.get(file) ?? this.createPreview(file);
          if (url) next.set(file, url);
        }
        current.forEach((url, file) => {
          if (next.get(file) !== url) URL.revokeObjectURL(url);
        });
        if (next.size !== current.size || [...next].some(([f, u]) => current.get(f) !== u)) {
          this.previewUrls.set(next);
        }
      });
    });
    inject(DestroyRef).onDestroy(() => this.previewUrls().forEach(url => URL.revokeObjectURL(url)));
  }

  protected onDrag(over: boolean, event: DragEvent): void {
    event.preventDefault();
    if (this.disabled()) return;
    // `dragleave` also fires when the pointer moves onto a child; only a real exit clears it.
    const next = event.relatedTarget as Node | null;
    if (!over && next && (event.currentTarget as HTMLElement).contains(next)) return;
    this.dragging.set(over);
  }

  protected onDrop(event: DragEvent): void {
    event.preventDefault();
    this.dragging.set(false);
    if (this.disabled()) return;
    this.add(Array.from(event.dataTransfer?.files ?? []));
  }

  protected onPick(event: Event): void {
    const inputEl = event.target as HTMLInputElement;
    this.add(Array.from(inputEl.files ?? []));
    inputEl.value = '';
  }

  /** Removes the file at `index` from the list and emits `fileRemoved`. */
  remove(index: number): void {
    if (this.disabled()) return;
    const file = this.files()[index];
    if (!file) return;
    this.files.set(this.files().filter((_, i) => i !== index));
    this.fileRemoved.emit(file);
    this.announcer.announce(`${file.name} quitado`);
  }

  private add(incoming: File[]): void {
    if (!incoming.length) return;
    const candidates = this.multiple() ? incoming : incoming.slice(0, 1);
    const surplus = this.multiple() ? [] : incoming.slice(1);
    const limit = this.maxSizeMb() * 1024 * 1024;
    const room =
      this.maxFiles() > 0
        ? this.maxFiles() - (this.multiple() ? this.files().length : 0)
        : Infinity;
    const accepted: File[] = [];
    const refused: GenericFileUploadRejection[] = [];
    for (const file of candidates) {
      if (!matchesAccept(file, this.accept())) refused.push({ file, reason: 'type' });
      else if (limit > 0 && file.size > limit) refused.push({ file, reason: 'size' });
      else if (accepted.length >= room) refused.push({ file, reason: 'count' });
      else accepted.push(file);
    }
    const messages = refused.map(({ file, reason }) =>
      this.rejectionMessage()(file, reason, this.maxSizeMb(), this.maxFiles()),
    );
    for (const file of surplus) {
      refused.push({ file, reason: 'count' });
      messages.push(this.rejectionMessage()(file, 'count', this.maxSizeMb(), 1));
    }
    this.errors.set(messages);
    if (messages.length) {
      this.rejected.emit(refused);
      this.announcer.announce(messages.join('. '), 'assertive');
    }
    if (accepted.length) {
      this.files.set(this.multiple() ? [...this.files(), ...accepted] : accepted);
      this.filesAdded.emit(accepted);
      this.announcer.announce(
        accepted.length === 1
          ? `${accepted[0].name} agregado`
          : `${accepted.length} archivos agregados`,
      );
    }
  }

  private createPreview(file: File): string | null {
    if (!file.type.startsWith('image/') || typeof URL.createObjectURL !== 'function') return null;
    return URL.createObjectURL(file);
  }
}
