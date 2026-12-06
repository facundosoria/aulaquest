import { ChangeDetectionStrategy, Component, input } from '@angular/core';

import { GenericIcon, GenericIconName } from '@2026-p4-fe/ui';

import { HelpHintComponent } from '../../../../../core/ui/help-hint/help-hint.component';
import { TheoryItemType } from '../../data-access/theory-bank.models';
import { QuestionTypeIconComponent } from '../question-type-icon/question-type-icon.component';

/**
 * The heading of every section of the question editor (the statement and each answer): an icon in
 * a colored square, the title and, when there is one, a help hint. It fills the `legend` of the
 * section, so every type shows the same skeleton. The icon is the one of the type, or `icon` for a
 * section that is not a type (the statement).
 */
@Component({
  selector: 'app-question-header',
  imports: [GenericIcon, HelpHintComponent, QuestionTypeIconComponent],
  templateUrl: './question-header.component.html',
  styleUrl: './question-header.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class QuestionHeaderComponent {
  /** The title of the section, already translated. */
  readonly label = input.required<string>();

  /** The type whose icon the section shows; null for a section that is not a type. */
  readonly type = input<TheoryItemType | null>(null);

  /** The icon of a section that is not a type, e.g. the statement. Ignored when `type` is set. */
  readonly icon = input<GenericIconName | null>(null);

  /** `gold` marks a second section of the same answer, so the two are told apart. */
  readonly tone = input<'default' | 'gold'>('default');

  /** Title of the help hint; the hint is shown only when there are steps. */
  readonly helpTitle = input('');

  /** Steps of the help hint, already translated. */
  readonly helpSteps = input<string[]>([]);
}
