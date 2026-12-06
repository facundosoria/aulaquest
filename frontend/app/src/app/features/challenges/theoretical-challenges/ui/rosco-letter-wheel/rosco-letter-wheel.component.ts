import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  input,
  output,
  viewChildren,
} from '@angular/core';

import { GenericButton } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../../core/i18n';
import { RoscoCreatorNodeView, RoscoLetterDraft } from '../rosco-creator/rosco-creator.models';

/** Presents the Rosco wheel and reports letter selection and activation actions. */
@Component({
  selector: 'div[app-rosco-letter-wheel]',
  imports: [GenericButton, TPipe],
  templateUrl: './rosco-letter-wheel.component.html',
  styleUrl: './rosco-letter-wheel.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class RoscoLetterWheelComponent {
  readonly nodes = input.required<readonly RoscoCreatorNodeView[]>();
  readonly selectedLetter = input.required<string>();
  readonly currentDraft = input.required<RoscoLetterDraft>();
  readonly currentComplete = input.required<boolean>();

  readonly letterSelected = output<string>();
  readonly enabledToggled = output<string>();

  private readonly letterTabs = viewChildren<ElementRef<HTMLButtonElement>>('letterTab');

  /** Moves through the circular tabs with arrow keys and keeps DOM focus on the selected letter. */
  onLetterKeydown(event: KeyboardEvent, letter: string): void {
    const offset =
      event.key === 'ArrowRight' || event.key === 'ArrowDown'
        ? 1
        : event.key === 'ArrowLeft' || event.key === 'ArrowUp'
          ? -1
          : 0;
    if (offset === 0) return;

    const nodes = this.nodes();
    const currentIndex = nodes.findIndex(node => node.letter === letter);
    if (currentIndex < 0 || nodes.length === 0) return;

    event.preventDefault();
    const targetIndex = (currentIndex + offset + nodes.length) % nodes.length;
    this.letterSelected.emit(nodes[targetIndex].letter);
    this.letterTabs()[targetIndex]?.nativeElement.focus();
  }
}
