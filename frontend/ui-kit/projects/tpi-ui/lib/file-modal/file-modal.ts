import { ChangeDetectionStrategy, Component, input, model, output, signal } from '@angular/core';
import { ArcadeTone } from '../types';
import { GenericModal } from '../modal/modal';

/** A file the modal refused, with the reason. Emitted by `GenericFileModal.rejected`. */
export interface GenericFileRejection {
  /** The refused file. */
  file: File;
  /** Why it was refused: `size` means it is larger than `maxSizeMb`. */
  reason: 'size';
}

@Component({
  selector: 'generic-file-modal',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [GenericModal],
  templateUrl: './file-modal.html',
  styleUrl: './file-modal.css',
})
export class GenericFileModal {
  readonly open = model(false);
  readonly title = input('Subir archivos');
  readonly subtitle = input('Arrastrá o elegí archivos. Ninguno se sube hasta que confirmes.');
  /** @deprecated No longer has any effect. */
  readonly tone = input<Exclude<ArcadeTone, 'neutral'>>('primary');
  readonly accept = input('*/*');
  readonly multiple = input(true);
  readonly maxSizeMb = input(10);
  /** Emphasised first half of the dropzone prompt. */
  readonly dropzoneLabel = input('Soltá los archivos acá');
  /** Second half of the dropzone prompt, shown after the emphasised part. */
  readonly dropzoneHint = input('o tocá para elegirlos');
  /** Builds the per-file size limit note. Receives the limit in MB. */
  readonly maxSizeHint = input((mb: number) => `Hasta ${mb} MB cada uno`);

  /**
   * Builds the error shown for one rejected file. Receives the file name and the limit in MB, so
   * hosts can localize it.
   */
  readonly rejectionMessage = input((name: string, mb: number) => `${name} supera ${mb} MB`);

  readonly files = model<File[]>([]);

  /**
   * Emits every file of a selection that was refused, so the host can recalculate its queue.
   * A selection with any refused file is not added at all, as before.
   */
  readonly rejected = output<GenericFileRejection[]>();

  readonly dragging = signal(false);
  /** The first error message of the last selection, or `''`. See `errors` for all of them. */
  readonly error = signal('');
  /** One message per file refused in the last selection. */
  readonly errors = signal<string[]>([]);

  onDrag(over: boolean, event: DragEvent): void {
    event.preventDefault();
    this.dragging.set(over);
  }

  onDrop(event: DragEvent): void {
    event.preventDefault();
    this.dragging.set(false);
    this.add(Array.from(event.dataTransfer?.files ?? []));
  }

  onPick(event: Event): void {
    const inputEl = event.target as HTMLInputElement;
    this.add(Array.from(inputEl.files ?? []));
    inputEl.value = '';
  }

  remove(index: number): void {
    const next = this.files().filter((_, i) => i !== index);
    this.files.set(next);
  }

  private add(incoming: File[]): void {
    const limit = this.maxSizeMb() * 1024 * 1024;
    const refused = incoming.filter(file => file.size > limit);
    if (refused.length) {
      const messages = refused.map(file => this.rejectionMessage()(file.name, this.maxSizeMb()));
      this.errors.set(messages);
      this.error.set(messages[0]);
      this.rejected.emit(refused.map(file => ({ file, reason: 'size' as const })));
      return;
    }
    this.errors.set([]);
    this.error.set('');
    const next = this.multiple() ? [...this.files(), ...incoming] : incoming.slice(0, 1);
    this.files.set(next);
  }
}
