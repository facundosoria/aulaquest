import {
  afterNextRender,
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  ElementRef,
  inject,
  Injector,
  input,
  output,
} from '@angular/core';

import { GenericButtonStyle } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../core/i18n';
import { CopilotPhaseKey, CopilotPhaseView } from './copilot-journey';

/**
 * The three fixed phases above the guide: name, "N de M" or "Completa", and a segmented bar with one
 * segment per task. The state is text as well as color (done, current, pending).
 */
@Component({
  selector: 'app-copilot-phase-bar',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [GenericButtonStyle, TPipe],
  templateUrl: './copilot-phase-bar.component.html',
  styleUrl: './copilot-phase-bar.component.scss',
})
export class CopilotPhaseBarComponent {
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly injector = inject(Injector);

  readonly phases = input.required<readonly CopilotPhaseView[]>();
  private readonly currentPhase = computed(() => this.phases().find(phase => phase.current)?.key);
  /** A phase is picked: the page shows its first open task. */
  readonly phaseSelect = output<CopilotPhaseKey>();

  readonly groupKeys: Readonly<Record<CopilotPhaseKey, string>> = {
    define: 'calibrationCopilot.phaseGroups.define',
    trials: 'calibrationCopilot.phaseGroups.trials',
    review: 'calibrationCopilot.phaseGroups.review',
  };

  constructor() {
    effect(() => {
      const current = this.currentPhase();
      if (!current) return;
      afterNextRender(
        () => {
          const active = this.host.nativeElement.querySelector<HTMLElement>('.phase.is-current');
          active?.scrollIntoView?.({ inline: 'center', block: 'nearest' });
        },
        { injector: this.injector },
      );
    });
  }

  /** Position of the phase in the bar: 1, 2 or 3. */
  position(index: number): number {
    return index + 1;
  }
}
