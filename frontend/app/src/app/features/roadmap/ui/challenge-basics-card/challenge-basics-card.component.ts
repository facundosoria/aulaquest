import {
  ChangeDetectionStrategy,
  Component,
  booleanAttribute,
  input,
  model,
  output,
  viewChild,
  viewChildren,
} from '@angular/core';

import {
  GenericButton,
  GenericCallout,
  GenericInput,
  GenericListItem,
  GenericRadioList,
  GenericSectionCard,
  GenericSpinner,
} from '@2026-p4-fe/ui';

import { TPipe } from '../../../../core/i18n';
import { ChallengeRichTextFieldComponent } from '../../../challenges/ui/challenge-rich-text-field/challenge-rich-text-field.component';
import type { IconKey } from '../../data-access/roadmap/roadmap.models';
import { Icon3dComponent } from '../icon-3d/icon-3d.component';

/** Challenge kind selected in step 1 of the creation wizard, or empty while unselected. */
export type ChallengeBasicsType = 'THEORETICAL' | 'PRACTICAL' | '';

let nextCardInstanceId = 0;

/**
 * Step 1 card of the challenge creation wizard: collects title, theoretical/practical type,
 * optional prompt instructions, and roadmap icon preview with triggers to pick an existing
 * challenge or change the icon.
 */
@Component({
  selector: 'app-challenge-basics-card',
  imports: [
    GenericButton,
    GenericCallout,
    GenericInput,
    GenericListItem,
    GenericRadioList,
    GenericSectionCard,
    GenericSpinner,
    ChallengeRichTextFieldComponent,
    TPipe,
    Icon3dComponent,
  ],
  templateUrl: './challenge-basics-card.component.html',
  styleUrl: './challenge-basics-card.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ChallengeBasicsCardComponent {
  private readonly uid = `challenge-basics-card-${++nextCardInstanceId}`;

  private readonly titleInput = viewChild<GenericInput>('titleInput');
  private readonly typeItems = viewChildren(GenericListItem);

  readonly headingLevel = input<2 | 3 | 4 | 5 | 6>(3);
  readonly title = model('');
  readonly titleError = input('');
  readonly type = model<ChallengeBasicsType>('');
  readonly typeError = input('');
  readonly typeLocked = input(false, { transform: booleanAttribute });
  readonly description = model('');
  readonly descriptionError = input('');
  readonly iconKey = input<IconKey>('generic_star');
  readonly iconLabel = input('');
  readonly isDefaultIcon = input(false, { transform: booleanAttribute });
  readonly disabled = input(false, { transform: booleanAttribute });
  readonly readOnly = input(false, { transform: booleanAttribute });
  /** A standalone detail has no node icon or challenge-selection actions. */
  readonly showIcon = input(true, { transform: booleanAttribute });
  readonly showActions = input(true, { transform: booleanAttribute });
  readonly canCreateNew = input(false, { transform: booleanAttribute });
  readonly canRestoreLinked = input(false, { transform: booleanAttribute });
  readonly loading = input(false, { transform: booleanAttribute });

  readonly useExisting = output<void>();
  readonly changeExisting = output<void>();
  readonly createNew = output<void>();
  readonly restoreLinked = output<void>();
  readonly changeIcon = output<void>();

  protected readonly titleLabelId = `${this.uid}-title-label`;
  protected readonly typeLabelId = `${this.uid}-type-label`;
  protected readonly typeErrorId = `${this.uid}-type-error`;
  protected readonly iconLabelId = `${this.uid}-icon-label`;

  /**
   * Moves focus to the first invalid required control after a failed step advance:
   * the title input when `titleError()` is set, otherwise the selected type radio (or the first
   * one when none is selected) when `typeError()` is set.
   */
  focusFirstInvalid(): void {
    if (this.readOnly()) return;
    if (this.titleError()) {
      this.titleInput()?.focus();
      return;
    }
    if (this.typeError()) {
      const items = this.typeItems();
      const target = items.find(item => item.selected()) ?? items[0];
      // TODO ui-kit#575: GenericListItem should expose focus(); this reads its inner markup.
      target?.element.nativeElement.querySelector<HTMLElement>('[role="radio"], button')?.focus();
    }
  }

  protected setType(next: Exclude<ChallengeBasicsType, ''>): void {
    if (this.disabled() || this.typeLocked() || this.readOnly()) return;
    this.type.set(next);
  }
}
