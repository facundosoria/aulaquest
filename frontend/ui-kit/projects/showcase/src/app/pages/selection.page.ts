import { ChangeDetectionStrategy, Component, signal } from '@angular/core';
import {
  GenericCombobox,
  GenericMultipleChoice,
  GenericOptionCards,
  GenericSurvey,
  GenericSwitch,
  GenericTypeCard,
  GenericIconPicker,
  GenericIconPickerOption,
  GenericIconPickerPreview,
  GenericItemIcon,
  SurveyValue,
} from '@2026-p4-fe/ui/public-api';

/** Showcase page: Selección. */
import { KitUses } from '../kit-uses';

import { EventLine } from '../event-line';

@Component({
  selector: 'tpi-showcase-selection',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    EventLine,
    KitUses,
    GenericCombobox,
    GenericMultipleChoice,
    GenericOptionCards,
    GenericSurvey,
    GenericSwitch,
    GenericTypeCard,
    GenericIconPicker,
    GenericIconPickerPreview,
    GenericItemIcon,
  ],
  templateUrl: './selection.page.html',
})
export class SelectionPage {
  readonly selectionEvent = signal('');

  /** What the event line says for a sent survey: how many answers, never the question ids. */
  readonly surveySummary = (value: SurveyValue): string => {
    const count = Object.values(value).filter(
      answer => answer !== '' && !(Array.isArray(answer) && answer.length === 0),
    ).length;
    if (count === 0) return 'Encuesta enviada sin respuestas';
    return `Encuesta enviada: ${count} ${count === 1 ? 'respuesta' : 'respuestas'}`;
  };

  readonly typePicked = signal<string | null>('practice');

  readonly itemOption = signal<string | undefined>('shield');
  readonly levelOption = signal<string | undefined>('mid');

  readonly permission = signal('');

  readonly switchOn = signal(true);

  readonly option = signal<string | undefined>('practice');

  readonly choice = signal<string | null>(null);
  readonly challengePicked = signal('c1');
  readonly iconPicked = signal('shield');
  readonly iconOptions: GenericIconPickerOption[] = [
    { value: 'shield', label: 'Escudo' },
    { value: 'heart', label: 'Corazón' },
    { value: 'chest', label: 'Cofre' },
    { value: 'trophy', label: 'Trofeo' },
  ];
  asItemKind(value: string): 'shield' | 'heart' | 'chest' | 'trophy' {
    return value as 'shield' | 'heart' | 'chest' | 'trophy';
  }
}
