import { ChangeDetectionStrategy, Component, input, output } from '@angular/core';
import {
  GenericButtonStyle,
  GenericCallout,
  GenericIcon,
  GenericIconButton,
  GenericInput,
} from '@2026-p4-fe/ui';

import { TPipe } from '../../../../../core/i18n';
import { HelpHintComponent } from '../../../../../core/ui/help-hint/help-hint.component';
/** Presentational ordering editor; the parent owns the draft and request. */
@Component({
  selector: 'app-theory-ordering-editor',
  imports: [
    GenericButtonStyle,
    GenericCallout,
    GenericIcon,
    GenericIconButton,
    GenericInput,
    HelpHintComponent,
    TPipe,
  ],
  templateUrl: './theory-ordering-editor.component.html',
  styleUrls: ['./editor-shared.css', './theory-ordering-editor.component.css'],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class TheoryOrderingEditorComponent {
  readonly items = input.required<readonly string[]>();
  /** Client-only row ids of `items`, same order; they keep each input on its own row. */
  readonly itemIds = input.required<readonly string[]>();
  readonly errors = input.required<Readonly<Record<string, string>>>();
  readonly addItem = output<void>();
  readonly removeItem = output<number>();
  readonly itemChanged = output<{ index: number; value: string }>();
  readonly moveUp = output<number>();
  readonly moveDown = output<number>();

  error(field: string): string {
    return this.errors()[field] ?? '';
  }
}
