import { ChangeDetectionStrategy, Component, computed, input, output } from '@angular/core';

import { TPipe } from '../../../../../core/i18n';
import { StudentQuestion } from '../../data-access/student-attempt.models';
import { TheoryQuestionAnswerComponent } from '../theory-question-answer/theory-question-answer.component';
import { ArcadeJapanPanelPartComponent } from './arcade-japan-panel-part.component';
import { ArcadeMeadowFrameComponent } from './arcade-meadow-frame.component';
import { ArcadePirateFrameComponent } from './arcade-pirate-frame.component';
import { ArcadeQuestionActionsComponent } from './arcade-question-actions.component';
import { ArcadeQuestionBodyComponent } from './arcade-question-body.component';
import { ArcadeQuestionButtonComponent } from './arcade-question-button.component';
import { ArcadeQuestionPortraitComponent } from './arcade-question-portrait.component';
import { ArcadeQuestionRibbonComponent } from './arcade-question-ribbon.component';
import { ArcadeSpaceFrameComponent } from './arcade-space-frame.component';
import {
  DialogAction,
  dialogActionLabelOf,
  dialogActionsOf,
  isDialogActionOff,
} from './question-dialog-actions';

/**
 * The board of a question in the arcade, in the art of the scene: the ribbon with its number, the
 * portrait of the character, the question with its options and the buttons under it. The walkway
 * opens it, gives it the scene's colors and decides what each button does.
 */
@Component({
  selector: 'section[arcadeQuestionDialog]',
  imports: [
    TPipe,
    TheoryQuestionAnswerComponent,
    ArcadeMeadowFrameComponent,
    ArcadePirateFrameComponent,
    ArcadeSpaceFrameComponent,
    ArcadeQuestionActionsComponent,
    ArcadeQuestionBodyComponent,
    ArcadeQuestionButtonComponent,
    ArcadeQuestionPortraitComponent,
    ArcadeQuestionRibbonComponent,
    ArcadeJapanPanelPartComponent,
  ],
  templateUrl: './arcade-question-dialog.component.html',
  styleUrl: './arcade-question-dialog.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { '[attr.data-scene]': 'scene()' },
})
export class ArcadeQuestionDialogComponent {
  /** The key of the scene, whose art the board takes. */
  readonly scene = input.required<string>();
  readonly question = input.required<StudentQuestion>();
  /** The question on the board, from 0. */
  readonly index = input.required<number>();
  /** How many questions the attempt has. */
  readonly total = input.required<number>();
  /** The board shows the correction: the options are off and the buttons walk the questions. */
  readonly review = input(false);
  /** A short question in Japan: the panel is assembled around its content. */
  readonly japanCompact = input(false);
  /** The portrait of the character who asks. */
  readonly portrait = input.required<string>();
  readonly disabled = input(false);
  /** The key the review reveals, undefined while the student answers. */
  readonly reveal = input<unknown>(undefined);
  readonly response = input<unknown>(undefined);
  /** The question already has an answer, so it cannot be skipped. */
  readonly answered = input(false);
  /** The student pressed "Omitir" and the board asks to confirm it. */
  readonly skipWarning = input(false);
  /** The student may come back to the question later, which "Omitir" tells on hover. */
  readonly freeNavigation = input(false);
  /** How the reviewed question went, only for screen readers. */
  readonly reviewStatus = input<string | null>(null);

  readonly responseChange = output<unknown>();
  readonly skipped = output<void>();
  readonly skipCancelled = output<void>();
  readonly action = output<DialogAction>();

  protected readonly actions = computed(() => dialogActionsOf(this.review()));

  protected actionOff(action: DialogAction): boolean {
    return isDialogActionOff(action, this.index(), this.total());
  }

  protected actionLabel(action: DialogAction): string {
    return dialogActionLabelOf(action);
  }
}
