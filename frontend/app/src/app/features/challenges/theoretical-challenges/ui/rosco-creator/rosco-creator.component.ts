import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  input,
  model,
  output,
  signal,
  untracked,
} from '@angular/core';

import {
  GenericBadge,
  GenericButton,
  GenericConfirmModal,
  GenericDrawer,
  GenericInput,
  GenericTextarea,
} from '@2026-p4-fe/ui';

import {
  ROSCO_ALPHABET,
  RoscoGeneratedQuestion,
  RoscoLetterMode,
  calculateRoscoNodePosition,
} from '../../data-access/rosco.models';
import { OverlayFocusDirective } from '../../../../../core/a11y/overlay-focus.directive';
import { RoscoLetterWheelComponent } from '../rosco-letter-wheel/rosco-letter-wheel.component';
import { RoscoCreatorNodeView, RoscoLetterDraft } from './rosco-creator.models';
import { TPipe } from '../../../../../core/i18n';

export { ROSCO_ALPHABET } from '../../data-access/rosco.models';
export type { RoscoCreatorNodeView, RoscoLetterDraft } from './rosco-creator.models';

const DEMO_SEED: readonly (readonly [
  letter: string,
  mode: RoscoLetterMode,
  clue: string,
  answer: string,
])[] = [
  [
    'A',
    'STARTS_WITH',
    'Estructura de datos lineal contigua indexada de elementos homogéneos.',
    'Arreglo, Vector, Array',
  ],
  [
    'B',
    'STARTS_WITH',
    'Estructura de control iterativa que repite un bloque mientras se cumple una condición.',
    'Bucle, Loop, Ciclo',
  ],
  [
    'C',
    'STARTS_WITH',
    'Molde o plantilla a partir de la cual se instancian objetos en programación orientada a objetos.',
    'Clase',
  ],
  [
    'D',
    'STARTS_WITH',
    'Principio que entrega a un componente los objetos que necesita en lugar de crearlos dentro de él.',
    'Dependencias',
  ],
  [
    'E',
    'CONTAINS',
    'Contiene la E: Ocultamiento del estado interno y atributos de un objeto accesible sólo vía métodos.',
    'Encapsulamiento',
  ],
  [
    'F',
    'STARTS_WITH',
    'Paradigma enfocado en la evaluación de expresiones y funciones puras.',
    'Funcional',
  ],
  [
    'G',
    'STARTS_WITH',
    'Sistema de control de versiones distribuido de código abierto creado por Linus Torvalds.',
    'Git',
  ],
  [
    'H',
    'STARTS_WITH',
    'Algoritmo o función que transforma una entrada arbitraria en una cadena de longitud fija.',
    'Hash, Resumen',
  ],
  [
    'I',
    'STARTS_WITH',
    'Contrato que define un conjunto de métodos abstractos sin proveer su implementación.',
    'Interfaz, Interface',
  ],
  [
    'J',
    'STARTS_WITH',
    'Formato estándar de texto plano y ligero para el intercambio estructurado de datos.',
    'JSON',
  ],
  [
    'K',
    'STARTS_WITH',
    'Lenguaje conciso y seguro de tipado estático para la JVM, estándar para Android.',
    'Kotlin',
  ],
  [
    'L',
    'STARTS_WITH',
    'Distancia de edición métrica para medir similitud entre cadenas y tolerar errores tipográficos.',
    'Levenshtein',
  ],
  [
    'M',
    'STARTS_WITH',
    'Función asociada a una clase o instancia en programación orientada a objetos.',
    'Metodo, Método',
  ],
  [
    'N',
    'STARTS_WITH',
    'Valor literal que denota la ausencia de referencia o puntero a ningún objeto.',
    'Null, Nulo',
  ],
  [
    'Ñ',
    'CONTAINS',
    'Contiene la Ñ: Fase de ingeniería donde se modela la solución y arquitectura del sistema.',
    'Diseño',
  ],
  [
    'O',
    'STARTS_WITH',
    'Instancia concreta de una clase en memoria que posee estado y comportamiento.',
    'Objeto',
  ],
  [
    'P',
    'STARTS_WITH',
    'Capacidad de diferentes clases de responder a un mismo mensaje con comportamiento propio.',
    'Polimorfismo',
  ],
  [
    'Q',
    'STARTS_WITH',
    'Estructura de datos lineal regida por el principio FIFO (First In, First Out).',
    'Queue, Cola',
  ],
  [
    'R',
    'STARTS_WITH',
    'Técnica en la que una función se invoca a sí misma para resolver un subproblema.',
    'Recursion, Recursión, Recursividad',
  ],
  [
    'S',
    'STARTS_WITH',
    'Conjunto de 5 principios de diseño orientado a objetos formulados por Robert C. Martin.',
    'SOLID',
  ],
  [
    'T',
    'STARTS_WITH',
    'Superset de JavaScript desarrollado por Microsoft que introduce tipado estático.',
    'TypeScript',
  ],
  [
    'U',
    'STARTS_WITH',
    'Pruebas automatizadas de granularidad fina que verifican módulos aislados.',
    'Unitarias, Unit tests',
  ],
  [
    'V',
    'STARTS_WITH',
    'Herramienta de bundling ultrarrápida impulsada por ES modules y backend de Vitest.',
    'Vite',
  ],
  [
    'W',
    'STARTS_WITH',
    'Protocolo bidireccional en tiempo real que mantiene una única conexión TCP abierta entre cliente y servidor.',
    'WebSocket, WebSockets',
  ],
  [
    'X',
    'CONTAINS',
    'Contiene la X: Evento anómalo que interrumpe el flujo normal del programa en tiempo de ejecución.',
    'Excepcion, Excepción',
  ],
  [
    'Y',
    'CONTAINS',
    'Contiene la Y: Palabra reservada que pausa y reanuda un generador en JavaScript.',
    'Yield',
  ],
  [
    'Z',
    'CONTAINS',
    'Contiene la Z: Nueva arquitectura de reactividad de Angular 22 sin Zone.js basada en Signals.',
    'Zoneless',
  ],
];

const DEFAULT_DEMO_ITEMS = DEMO_SEED.map(([letter, mode, clue, answer]) => ({
  letter,
  mode,
  clue,
  answer,
}));

/**
 * Builds the initial drafts dictionary for all letters in the alphabet.
 */
export function buildInitialRoscoDrafts(
  alphabet: readonly string[] = ROSCO_ALPHABET,
): Record<string, RoscoLetterDraft> {
  const map: Record<string, RoscoLetterDraft> = {};
  for (const letter of alphabet) {
    map[letter] = {
      letter,
      enabled: true,
      mode: 'STARTS_WITH',
      statement: '',
      answersText: '',
    };
  }
  return map;
}

/**
 * Validates and transforms drafts into the final list of short answer questions for the quiz.
 * Excludes letters marked as not enabled.
 */
export function buildRoscoQuestionsFromDrafts(
  drafts: Record<string, RoscoLetterDraft>,
  alphabet: readonly string[] = ROSCO_ALPHABET,
  timeLimitSeconds = 150,
): RoscoGeneratedQuestion[] {
  const result: RoscoGeneratedQuestion[] = [];
  for (const letter of alphabet) {
    const d = drafts[letter];
    if (d?.enabled && d.statement.trim() && d.answersText.trim()) {
      const answers = d.answersText
        .split(',')
        .map(a => a.trim())
        .filter(Boolean);

      if (answers.length > 0) {
        result.push({
          letter: d.letter,
          mode: d.mode,
          statement: d.statement.trim(),
          answers,
          timeLimitSeconds,
        });
      }
    }
  }
  return result;
}

/**
 * Side drawer where teachers design and configure questions for El Rosco, with the quiz still
 * in sight behind it. Emits the generated questions array to the quiz composer.
 */
@Component({
  selector: 'app-rosco-creator',
  imports: [
    TPipe,
    GenericBadge,
    GenericButton,
    GenericConfirmModal,
    GenericDrawer,
    GenericInput,
    GenericTextarea,
    OverlayFocusDirective,
    RoscoLetterWheelComponent,
  ],
  templateUrl: './rosco-creator.component.html',
  styleUrl: './rosco-creator.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class RoscoCreatorComponent {
  /** Two-way binding visibility control. */
  readonly open = model<boolean>(false);

  /** Preloaded questions when editing an existing Rosco from composition. */
  readonly initialQuestions = input<readonly RoscoGeneratedQuestion[]>([]);

  /** Emits configured short answer questions when teacher confirms. */
  readonly questionsConfirmed = output<readonly RoscoGeneratedQuestion[]>();

  constructor() {
    let wasOpen = false;
    let initialSignature: string | undefined;
    effect(() => {
      const isOpen = this.open();
      if (isOpen && !wasOpen) {
        untracked(() => {
          const questions = this.initialQuestions();
          const signature = JSON.stringify(questions);
          // Reopening the same quiz preserves typing; opening another one loads its own data.
          if (signature !== initialSignature) this.loadInitialQuestions(questions);
          initialSignature = signature;
        });
      }
      wasOpen = isOpen;
    });
  }

  /**
   * Initializes or resets drafts based on provided questions.
   * If questions are present, active letters are preloaded while non-included letters are disabled.
   */
  loadInitialQuestions(questions: readonly RoscoGeneratedQuestion[]): void {
    if (questions.length === 0) {
      this.drafts.set(buildInitialRoscoDrafts(this.alphabet));
      this.selectedLetter.set('A');
      return;
    }

    const questionMap = new Map<string, RoscoGeneratedQuestion>();
    for (const q of questions) {
      if (q.letter) {
        questionMap.set(q.letter.toUpperCase(), q);
      }
    }

    const newDrafts: Record<string, RoscoLetterDraft> = {};
    for (const letter of this.alphabet) {
      const existing = questionMap.get(letter.toUpperCase());
      if (existing) {
        newDrafts[letter] = {
          letter,
          enabled: true,
          mode: existing.mode ?? 'STARTS_WITH',
          statement: existing.statement ?? '',
          answersText: existing.answers ? existing.answers.join(', ') : '',
        };
      } else {
        newDrafts[letter] = {
          letter,
          enabled: false,
          mode: 'STARTS_WITH',
          statement: '',
          answersText: '',
        };
      }
    }

    this.drafts.set(newDrafts);

    const firstActive = this.alphabet.find(l => questionMap.has(l.toUpperCase()));
    if (firstActive) {
      this.selectedLetter.set(firstActive);
    }

    const firstWithTime = questions.find(
      q => typeof q.timeLimitSeconds === 'number' && q.timeLimitSeconds > 0,
    );
    if (firstWithTime?.timeLimitSeconds) {
      this.timeLimitSeconds.set(firstWithTime.timeLimitSeconds);
    }
  }

  /** Current selected letter in editor (A-Z). */
  readonly selectedLetter = signal<string>('A');

  /** Rosco time limit in seconds (default 150s = 2m 30s). */
  readonly timeLimitSeconds = signal<number>(150);

  /** Quick preset values in seconds. */
  readonly timePresets: readonly number[] = [120, 150, 180, 240];

  /** Internal draft state indexed by letter. */
  readonly drafts = signal<Record<string, RoscoLetterDraft>>(
    buildInitialRoscoDrafts(ROSCO_ALPHABET),
  );

  /** The alphabet list. */
  readonly alphabet = ROSCO_ALPHABET;

  /** Draft of the currently active letter. */
  readonly currentDraft = computed<RoscoLetterDraft>(() => {
    const l = this.selectedLetter();
    return (
      this.drafts()[l] ?? {
        letter: l,
        enabled: true,
        mode: 'STARTS_WITH',
        statement: '',
        answersText: '',
      }
    );
  });

  /** Number of enabled letters. */
  readonly enabledCount = computed<number>(() => {
    return Object.values(this.drafts()).filter(d => d.enabled).length;
  });

  /** Number of active letters currently with valid statement and answers. */
  readonly configuredCount = computed<number>(() => {
    return Object.values(this.drafts()).filter(
      d => d.enabled && d.statement.trim().length > 0 && d.answersText.trim().length > 0,
    ).length;
  });

  /** Whether the currently selected letter is complete. */
  readonly isCurrentComplete = computed<boolean>(() => {
    const cur = this.currentDraft();
    return cur.statement.trim().length > 0 && cur.answersText.trim().length > 0;
  });

  /** Calculated 360-degree circular nodes for the Rosco wheel. */
  readonly wheelNodes = computed<readonly RoscoCreatorNodeView[]>(() => {
    const sel = this.selectedLetter();
    const drafts = this.drafts();
    const total = this.alphabet.length;
    return this.alphabet.map((letter, idx) => {
      const pos = calculateRoscoNodePosition(idx, total, 142, 175, 175);
      const d = drafts[letter];
      const enabled = d?.enabled ?? true;
      const isComplete = !!d && d.statement.trim().length > 0 && d.answersText.trim().length > 0;
      return {
        letter,
        x: pos.x,
        y: pos.y,
        enabled,
        isComplete,
        isSelected: letter === sel,
      };
    });
  });

  /** Selects letter to edit. */
  selectLetter(letter: string): void {
    this.selectedLetter.set(letter);
  }

  /** Toggles whether a letter is active or excluded in this Rosco. */
  toggleLetterEnabled(letter: string): void {
    this.drafts.update(map => {
      const cur = map[letter];
      if (!cur) return map;
      return {
        ...map,
        [letter]: { ...cur, enabled: !cur.enabled },
      };
    });
  }

  /** Sets the time limit via preset. */
  setTimeLimit(seconds: number): void {
    this.timeLimitSeconds.set(seconds);
  }

  /** Updates the time limit from direct input. */
  onCustomTimeLimitChange(raw: string): void {
    const parsed = Number(raw.trim());
    if (Number.isFinite(parsed) && parsed >= 30 && parsed <= 1800) {
      this.timeLimitSeconds.set(Math.round(parsed));
    }
  }

  /** Changes the condition mode of the active letter. */
  setMode(mode: RoscoLetterMode): void {
    const l = this.selectedLetter();
    this.drafts.update(map => ({
      ...map,
      [l]: { ...map[l], mode },
    }));
  }

  /** Updates statement / clue for the active letter. */
  updateStatement(statement: string): void {
    const l = this.selectedLetter();
    this.drafts.update(map => ({
      ...map,
      [l]: { ...map[l], statement },
    }));
  }

  /** Updates accepted answers for the active letter. */
  updateAnswersText(answersText: string): void {
    const l = this.selectedLetter();
    this.drafts.update(map => ({
      ...map,
      [l]: { ...map[l], answersText },
    }));
  }

  /** Saves current letter and navigates to next in circle. */
  saveAndNext(): void {
    const current = this.selectedLetter();
    const idx = this.alphabet.indexOf(current);
    const nextIdx = (idx + 1) % this.alphabet.length;
    this.selectedLetter.set(this.alphabet[nextIdx]);
  }

  /** Populates 27 letters with demonstration computer science questions. */
  loadDemoData(): void {
    const newDrafts: Record<string, RoscoLetterDraft> = {};
    for (const demo of DEFAULT_DEMO_ITEMS) {
      newDrafts[demo.letter] = {
        letter: demo.letter,
        enabled: true,
        mode: demo.mode,
        statement: demo.clue,
        answersText: demo.answer,
      };
    }
    this.drafts.set(newDrafts);
  }

  /** Whether "Limpiar todo" is asking to confirm before wiping every letter. */
  readonly clearConfirmOpen = signal(false);

  /** Whether any letter holds a clue or an answer, i.e. whether clearing loses typed work. */
  readonly hasDraftContent = computed(() =>
    Object.values(this.drafts()).some(
      draft => draft.statement.trim().length > 0 || draft.answersText.trim().length > 0,
    ),
  );

  /** "Limpiar todo": asks first when there is typed work to lose, clears at once otherwise. */
  requestClearAll(): void {
    if (this.hasDraftContent()) {
      this.clearConfirmOpen.set(true);
    } else {
      this.clearAll();
    }
  }

  /** Clears all drafts. */
  clearAll(): void {
    this.drafts.set(buildInitialRoscoDrafts(this.alphabet));
  }

  /** Checks if a specific letter has completed content. */
  isLetterComplete(letter: string): boolean {
    const d = this.drafts()[letter];
    return !!d && d.statement.trim().length > 0 && d.answersText.trim().length > 0;
  }

  /** Builds JSON questions and emits to the quiz composer. */
  confirmAndEmit(): void {
    const result = buildRoscoQuestionsFromDrafts(
      this.drafts(),
      this.alphabet,
      this.timeLimitSeconds(),
    );
    if (result.length < 5) {
      return;
    }

    this.questionsConfirmed.emit(result);
    this.open.set(false);
  }
}
