import { ChangeDetectionStrategy, Component, input, model } from '@angular/core';

import { PresentationMode } from '../../data-access/content-catalog.models';
import { DEFAULT_WORLD, RoadmapWorld } from '../../data-access/roadmap-world';
import { StudentQuestion } from '../../data-access/student-attempt.models';
import { StudentPet } from '../../data-access/student-pet';
import { TPipe } from '../../../../../core/i18n';
import { ArcadeWalkwayComponent } from '../arcade-walkway/arcade-walkway.component';

/** One choice of the picker, with what it promises to the student. */
interface ModeOption {
  mode: PresentationMode;
  labelKey: string;
  descriptionKey: string;
}

/**
 * Three placeholder characters for the arcade preview. True or false, so the
 * preview shows the doors the walkway puts after them, as the student sees them.
 */
const SAMPLE_QUESTIONS: StudentQuestion[] = [1, 2, 3].map(itemVersionId => ({
  itemVersionId,
  statement: '',
  type: 'TRUE_FALSE',
  points: 0,
  payload: {},
}));

/** One card per mode; the scene is not chosen here, it comes from the challenge's world. */
const MODE_OPTIONS: readonly ModeOption[] = [
  {
    mode: 'CLASSIC',
    labelKey: 'presentationMode.classicLabel',
    descriptionKey: 'presentationMode.classicDescription',
  },
  {
    mode: 'ARCADE',
    labelKey: 'presentationMode.arcadeLabel',
    descriptionKey: 'presentationMode.arcadeDescription',
  },
];

/**
 * "Modo de juego" (HU97 CA1, CA2): the student chooses how to see the quiz when
 * the attempt opens, with a small preview of each mode. The scene of the arcade modes
 * is not chosen: it is the one of the roadmap world the challenge is in.
 *
 * The previews are built with the real walkway, at half size and inert, so
 * they never drift from what the student gets. They are hidden from screen
 * readers: the label and the description already say what each mode is.
 */
@Component({
  selector: 'app-presentation-mode-picker',
  imports: [ArcadeWalkwayComponent, TPipe],
  template: `
    <fieldset class="mode-picker">
      <!-- The step already shows the name; the legend only names the group for screen readers. -->
      <legend class="visually-hidden">{{ 'presentationMode.legend' | t }}</legend>
      <div class="mode-options">
        @for (option of options; track option.mode) {
          <label
            class="mode-option"
            [class.selected]="isSelected(option)"
            [class.blocked]="isBlocked(option)"
          >
            <input
              type="radio"
              name="presentation-mode"
              [value]="option.mode"
              [checked]="isSelected(option)"
              [disabled]="isBlocked(option)"
              [attr.cdkFocusInitial]="isSelected(option) ? '' : null"
              (change)="value.set(option.mode)"
            />
            <div class="mini-screen" aria-hidden="true" inert>
              @if (option.mode === 'ARCADE') {
                <app-arcade-walkway
                  [questions]="sampleQuestions"
                  [world]="world()"
                  [pet]="pet()"
                  [interactive]="false"
                />
              } @else {
                <div class="classic-sample">
                  @for (key of sampleQuestionKeys; track key; let i = $index) {
                    <div class="sample-question">
                      <p>{{ i + 1 }}. {{ key | t }}</p>
                      <span class="sample-choice">TCP</span>
                      <span class="sample-choice">UDP</span>
                    </div>
                  }
                </div>
              }
            </div>
            <span class="mode-label">{{ option.labelKey | t }}</span>
            @if (isBlocked(option)) {
              <span class="mode-description mode-blocked">{{ blockedReason() }}</span>
            } @else {
              <span class="mode-description">{{ option.descriptionKey | t }}</span>
            }
          </label>
        }
      </div>
    </fieldset>
  `,
  styleUrls: ['./presentation-mode-picker.component.css'],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class PresentationModePickerComponent {
  /** The chosen mode, two-way bound with the page. */
  readonly value = model<PresentationMode>('CLASSIC');

  /** The roadmap world of the challenge: the arcade preview is drawn with its scene. */
  readonly world = input<RoadmapWorld>(DEFAULT_WORLD);

  /** The same student pet that plays the attempt, including its chosen color. */
  readonly pet = input<StudentPet | null>(null);

  /**
   * Why the arcade cannot be chosen for this quiz (the caller knows a reason), or
   * null when it can. The arcade card then stays visible, disabled, with this reason.
   */
  readonly blockedReason = input<string | null>(null);

  readonly options = MODE_OPTIONS;

  readonly sampleQuestions = SAMPLE_QUESTIONS;

  /** The three sample questions of the classic preview: each one its own text. */
  readonly sampleQuestionKeys = [
    'presentationMode.sampleQuestion1',
    'presentationMode.sampleQuestion2',
    'presentationMode.sampleQuestion3',
  ];

  /**
   * Whether a card is the current choice.
   * @param option the card
   * @returns true for the chosen mode
   */
  isSelected(option: ModeOption): boolean {
    return option.mode === this.value();
  }

  /**
   * Whether a card cannot be chosen: the arcade, when the quiz has a reason it cannot be played.
   * @param option the card
   * @returns true for the blocked arcade card
   */
  isBlocked(option: ModeOption): boolean {
    return option.mode === 'ARCADE' && this.blockedReason() !== null;
  }
}
