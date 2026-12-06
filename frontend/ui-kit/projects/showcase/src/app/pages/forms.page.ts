import { ChangeDetectionStrategy, Component, signal } from '@angular/core';
import {
  GenericCheckbox,
  GenericChipSelect,
  GenericChipSelectOption,
  GenericCodeBlock,
  GenericColorField,
  GenericDateField,
  GenericDateTimeField,
  GenericInput,
  GenericMarkdownEditor,
  GenericMarkdownEditorMode,
  GenericMarkdownPreview,
  GenericMarkupView,
  GenericMentionInput,
  GenericMentionOption,
  GenericTagInput,
  GenericOtpInput,
  GenericRadioGroup,
  GenericSearchField,
  GenericSelect,
  GenericSwitch,
  GenericTextarea,
  GenericTimeField,
  GenericViewToggle,
  ViewMode,
} from '@2026-p4-fe/ui/public-api';

/** Showcase page: Formularios. */
import { KitUses } from '../kit-uses';

import { EventLine } from '../event-line';

@Component({
  selector: 'tpi-showcase-forms',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    EventLine,
    KitUses,
    GenericCheckbox,
    GenericChipSelect,
    GenericCodeBlock,
    GenericColorField,
    GenericDateField,
    GenericDateTimeField,
    GenericInput,
    GenericMarkdownEditor,
    GenericMarkdownPreview,
    GenericMarkupView,
    GenericMentionInput,
    GenericTagInput,
    GenericOtpInput,
    GenericRadioGroup,
    GenericSearchField,
    GenericSelect,
    GenericSwitch,
    GenericTextarea,
    GenericTimeField,
    GenericViewToggle,
  ],
  templateUrl: './forms.page.html',
})
export class FormsPage {
  readonly formsEvent = signal('');
  readonly agree = signal(true);

  readonly mailNotices = signal(false);

  readonly plan = signal<string | undefined>('free');

  readonly checked = signal(true);

  readonly switchOn = signal(true);

  readonly radio = signal<string | undefined>('pro');

  readonly query = signal('');

  readonly view = signal<ViewMode>('cards');

  readonly demoColor = signal('#22c55e');
  readonly demoStart = signal('');
  readonly tags = signal<string[]>(['angular', 'signals']);
  readonly tagSuggestions = [
    { id: '1', name: 'angular' },
    { id: '2', name: 'signals' },
    { id: '3', name: 'vitest' },
    { id: '4', name: 'accesibilidad' },
  ];
  readonly markdown = signal(
    '## Consigna\\n\\nEscribí una función `fib(n)` que devuelva el término.',
  );
  readonly editorMode = signal<GenericMarkdownEditorMode>('write');
  readonly richAnswer = signal('Una **respuesta** con _formato_:\n\n- una lista\n- con `código`');
  readonly mentionMessage = signal('Hola @');
  readonly mentionPeople: GenericMentionOption[] = [
    { value: 'u1', label: 'Ana Torres', meta: 'Alumna' },
    { value: 'u2', label: 'Bruno Díaz', meta: 'Profesor' },
    { value: 'u3', label: 'Carla Ruiz', meta: 'Ayudante' },
  ];
  readonly demoBiome = signal('forest');
  readonly demoBiomes: GenericChipSelectOption[] = [
    { value: 'forest', label: 'Bosque', icon: 'star' },
    { value: 'snow', label: 'Nieve' },
    { value: 'lava', label: 'Lava', icon: 'fire' },
    { value: 'void', label: 'Vacío', disabled: true },
  ];
  readonly demoGrouped = signal('a1');
  readonly blankStart = signal('0');
  readonly blankStream = signal('out');
  readonly demoSortOptions = [
    { value: 'recent', label: 'Más recientes' },
    { value: 'name', label: 'Nombre' },
    { value: 'uses', label: 'Menos usos restantes' },
  ];
  readonly demoStreams = [
    { value: 'out', label: 'System.out' },
    { value: 'err', label: 'System.err' },
  ];
  readonly demoGroupedOptions: {
    label: string;
    options: { value: string; label: string }[];
  }[] = [
    {
      label: 'Unidad 1',
      options: [
        { value: 'a1', label: 'Nodo A1' },
        { value: 'a2', label: 'Nodo A2' },
      ],
    },
    { label: 'Unidad 2', options: [{ value: 'b1', label: 'Nodo B1' }] },
  ];
}
