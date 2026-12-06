import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  afterRenderEffect,
  booleanAttribute,
  input,
  output,
  signal,
  untracked,
  viewChild,
} from '@angular/core';
import { uniqueId } from '../a11y/ids';
import { GenericButton } from '../button/button';
import { GenericModal } from '../modal/modal';

/**
 * Edit screen for one record of a list, shown in place of the list: the record's title with a
 * badge slot and a summary line on top; the form (default content) and an optional `[aside]` data
 * card side by side (one column on narrow containers); and a footer with an unsaved-changes notice,
 * Cancel and Save.
 *
 * Bind `dirty` to the form's unsaved state: Save stays disabled until there are changes, and Cancel
 * asks for confirmation first. Bind `saveDisabled` to keep Save disabled while the form has an
 * invalid value; it does not change what Cancel does. The component only emits; saving and moving
 * between records stay with the app.
 */
@Component({
  selector: 'generic-edit-view',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [GenericButton, GenericModal],
  templateUrl: './edit-view.html',
  styleUrl: './edit-view.css',
})
export class GenericEditView {
  /** Name of the record, shown large and used as the heading. */
  readonly title = input.required<string>();
  /** One line under the title, e.g. "Entregó el 14/10 18:32 · Intento 2". */
  readonly summary = input('');
  /**
   * Identity of the record being edited (e.g. its id). Focus moves to the heading when the view
   * opens and whenever this changes, not on every title change, so a title bound to a field being
   * typed in does not steal focus.
   */
  readonly recordKey = input<unknown>();
  /** Whether the form has unsaved changes. */
  readonly dirty = input(false, { transform: booleanAttribute });
  /**
   * Keeps Save disabled even with changes, e.g. while a field holds an invalid value. Cancel still
   * asks before discarding when `dirty` is set. Explain the reason next to the field.
   */
  readonly saveDisabled = input(false, { transform: booleanAttribute });
  /**
   * Id of the element that explains why Save is disabled (e.g. the field's error message), set as
   * `aria-describedby` on Save only while `saveDisabled` is on; `null` leaves it out. Save stays a
   * native `disabled` button, so this helps screen-reader browse mode, not Tab navigation.
   */
  readonly saveDescribedBy = input<string | null>(null);
  readonly cancelLabel = input('Cancelar');
  readonly saveLabel = input('Guardar');
  readonly dirtyLabel = input('Cambios sin guardar');
  readonly discardTitle = input('¿Descartar los cambios?');
  readonly discardMessage = input('Los cambios que no guardaste se van a perder.');
  readonly discardLabel = input('Descartar cambios');
  readonly keepEditingLabel = input('Seguir editando');

  /**
   * Leaving through Cancel, after confirming when there were unsaved changes (named so it does not
   * clash with the DOM `cancel` event).
   */
  readonly cancelled = output<void>();
  readonly save = output<void>();

  readonly titleId = uniqueId('generic-edit-view-title');
  /** Whether the discard confirmation is open. */
  readonly confirming = signal(false);

  private readonly heading = viewChild<ElementRef<HTMLElement>>('heading');

  constructor() {
    // Each record that opens moves focus to its heading, as a page change would, so screen
    // readers announce it and Tab starts from the top of the form.
    afterRenderEffect(() => {
      this.recordKey();
      const heading = untracked(() => this.heading())?.nativeElement;
      heading?.focus({ preventScroll: true });
      heading?.scrollIntoView?.({ block: 'nearest' });
    });
  }

  /** Leaves, asking first when there are unsaved changes. */
  cancel(): void {
    if (this.dirty()) this.confirming.set(true);
    else this.cancelled.emit();
  }

  /** Confirms the discard and leaves. */
  discard(): void {
    this.confirming.set(false);
    this.cancelled.emit();
  }

  keepEditing(): void {
    this.confirming.set(false);
  }
}
