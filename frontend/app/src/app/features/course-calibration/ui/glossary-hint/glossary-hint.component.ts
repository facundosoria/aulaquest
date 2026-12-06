import {
  booleanAttribute,
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  input,
  signal,
} from '@angular/core';

import {
  GenericPopover,
  GenericStatusIcon,
  GenericTitle,
  GenericTooltip,
  GenericTooltipContent,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import { CalibrationGlossaryService } from '../../data-access/calibration-glossary';

/** A line of the extended explanation: its lead-in ("Ejemplo") and its text. */
interface GlossaryLine {
  readonly lead: string;
  readonly text: string;
}

/** Longest lead-in the extended text can start with ("Por qué importa"). */
const MAX_LEAD = 30;

/**
 * The "i" that explains a calibration concept, from the single glossary of the platform.
 *
 * With the mouse over it, or the keyboard focus on it, a tooltip says the one-line explanation
 * and offers "Ver más". Activating it (click, Enter or Space) opens the extended explanation in a
 * popover: what it is, why it matters, an example and what happens if the teacher does not decide.
 * Both are read by a screen reader: the button is named "Ayuda: <name>", the tooltip describes it
 * and the popover is a named dialog that `Esc` closes.
 *
 * The texts come from llm-service in the active language, never from the dictionaries. Until the
 * glossary arrives, or if it has no such term, nothing is drawn.
 */
@Component({
  selector: 'app-glossary-hint',
  imports: [
    GenericPopover,
    GenericStatusIcon,
    GenericTitle,
    GenericTooltip,
    GenericTooltipContent,
    TPipe,
  ],
  templateUrl: './glossary-hint.component.html',
  styleUrl: './glossary-hint.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class GlossaryHintComponent {
  private readonly glossary = inject(CalibrationGlossaryService);
  private readonly i18n = inject(I18nPort);

  /** Id of the glossary term, for example `peso`. */
  readonly term = input.required<string>();

  /** Also writes the name of the concept before the "i", for a place with no heading of its own. */
  readonly showName = input(false, { transform: booleanAttribute });

  protected readonly open = signal(false);

  protected readonly entry = computed(() => this.glossary.term(this.term())());

  protected readonly label = computed(() => {
    this.i18n.lang();
    return this.i18n.t('calibrationFlow.glossary.helpLabel', { name: this.entry()?.name ?? '' });
  });

  /** The extended explanation, one line per sentence group, with its lead-in apart. */
  protected readonly lines = computed<readonly GlossaryLine[]>(() =>
    (this.entry()?.extended ?? '')
      .split('\n')
      .map(line => line.trim())
      .filter(Boolean)
      .map(line => {
        const at = line.indexOf(': ');
        return at > 0 && at <= MAX_LEAD
          ? { lead: line.slice(0, at), text: line.slice(at + 2) }
          : { lead: '', text: line };
      }),
  );
}
