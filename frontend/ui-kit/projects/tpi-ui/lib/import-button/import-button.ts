import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  input,
  output,
  viewChild,
} from '@angular/core';
import { ArcadeSize } from '../types';
import { ButtonVariant, CurrentButtonVariant, toButtonVariant } from '../button/button';
import { GenericIcon } from '../icon/icon';
import { GenericIconName } from '../icon/icon-names';

/** Button that opens the native file picker and emits the chosen files. */
@Component({
  selector: 'generic-import-button',
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './import-button.html',
  styleUrl: './import-button.css',
  imports: [GenericIcon],
})
export class GenericImportButton {
  /** `accept` attribute forwarded to the hidden file input. */
  readonly accept = input('*/*');
  /** Whether more than one file can be picked. */
  readonly multiple = input(false);
  readonly variant = input<CurrentButtonVariant, ButtonVariant>('secondary', {
    transform: toButtonVariant,
  });
  readonly size = input<ArcadeSize>('md');
  /** Disables the trigger. */
  readonly disabled = input(false);
  /** Icon before the label; `null` shows none. Decorative. */
  readonly icon = input<GenericIconName | null>('upload');
  /** Text of the trigger button. */
  readonly label = input('Importar');

  /** Emits the picked files. Never emits an empty list. */
  readonly filesSelected = output<File[]>();

  private readonly fileInput = viewChild.required<ElementRef<HTMLInputElement>>('fileInput');

  /** Opens the native file picker. */
  openPicker(): void {
    this.fileInput().nativeElement.click();
  }

  /** Emits the picked files and resets the input so the same file can be picked again. */
  onChange(event: Event): void {
    const inputEl = event.target as HTMLInputElement;
    const files = Array.from(inputEl.files ?? []);
    if (files.length) this.filesSelected.emit(files);
    inputEl.value = '';
  }
}
