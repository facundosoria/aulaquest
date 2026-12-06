import { ChangeDetectionStrategy, Component, input } from '@angular/core';

import { GenericCard, GenericCodeBlock, GenericDisclosure, GenericIcon } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../../core/i18n';
import { DockerRunTrouble } from '../../data-access/docker-run-help';

/**
 * Presentational help of the launch screens, folded by default so it does not push the main flow
 * down: what to do when the terminal prints an error, the requirements of the computer, how to
 * link an app that is already open and what is recorded while the student solves. The topics are
 * rows of one card, each led by a glyph in its category color (see the stylesheet).
 */
@Component({
  selector: 'app-launch-help',
  imports: [GenericCard, GenericCodeBlock, GenericDisclosure, GenericIcon, TPipe],
  template: `
    <section class="help" aria-labelledby="launch-help-title">
      <header class="help-head">
        <h2 id="launch-help-title" class="help-title">{{ 'attemptLaunch.helpTitle' | t }}</h2>
        <p class="help-lead">{{ 'attemptLaunch.helpLead' | t }}</p>
      </header>
      <generic-card padding="none">
        <div class="help-topics">
          <generic-disclosure
            flush
            data-topic="terminal"
            [title]="'attemptLaunch.troubleTitle' | t"
            [summary]="'attemptLaunch.troubleSummary' | t"
          >
            <generic-icon disclosureLead class="topic-glyph" name="alert" [size]="18" />
            <div class="help-content">
              <dl class="help-list">
                @for (trouble of troubles(); track trouble.symptom) {
                  <div>
                    <dt>{{ trouble.symptom }}</dt>
                    <dd>{{ trouble.remedy }}</dd>
                  </div>
                }
              </dl>
              <p class="help-text">{{ 'attemptLaunch.diagnosticsIntro' | t }}</p>
              <generic-code-block
                [code]="diagnostics()"
                filename="Terminal"
                [showCopyButton]="true"
              />
            </div>
          </generic-disclosure>
          <generic-disclosure
            flush
            data-topic="computer"
            [title]="'attemptLaunch.requirementsTitle' | t"
            [summary]="'attemptLaunch.requirementsSummary' | t"
          >
            <generic-icon disclosureLead class="topic-glyph" name="sliders" [size]="18" />
            <div class="help-content">
              <p class="help-text">{{ 'attemptLaunch.requirementsIntro' | t }}</p>
              <ul class="help-requirements">
                @for (requirement of requirements; track requirement.label) {
                  <li>
                    <strong>
                      {{ 'attemptLaunch.requirementLabels.' + requirement.label | t }}:
                    </strong>
                    {{ 'attemptLaunch.' + requirement.value | t }}
                  </li>
                }
              </ul>
              <p class="help-text">{{ 'attemptLaunch.requirementsNote' | t }}</p>
            </div>
          </generic-disclosure>
          @if (showPairing()) {
            <generic-disclosure
              flush
              data-topic="app"
              data-testid="pair-code"
              [title]="'attemptLaunch.manualPairTitle' | t"
              [summary]="'attemptLaunch.manualPairSummary' | t"
            >
              <generic-icon disclosureLead class="topic-glyph" name="link" [size]="18" />
              <div class="help-content">
                <!-- ui-review: UI-054; instructions to read, not a wizard. -->
                <ol class="help-steps">
                  @for (step of pairSteps; track step) {
                    <li>{{ 'attemptLaunch.pairSteps.' + step | t }}</li>
                  }
                </ol>
                @if (pairingCode(); as code) {
                  <p class="help-text">{{ 'attemptLaunch.pairHint' | t }}</p>
                  <generic-code-block [code]="code" language="" [showCopyButton]="true" />
                } @else {
                  <p class="help-text" data-testid="pair-code-pending">
                    {{ 'attemptLaunch.pairPending' | t }}
                  </p>
                }
              </div>
            </generic-disclosure>
          }
          <generic-disclosure
            flush
            data-topic="records"
            [title]="'attemptLaunch.recordTitle' | t"
            [summary]="'attemptLaunch.recordSummary' | t"
          >
            <generic-icon disclosureLead class="topic-glyph" name="eye" [size]="18" />
            <div class="help-content">
              <p class="help-text">{{ 'attemptLaunch.recordBody' | t }}</p>
            </div>
          </generic-disclosure>
        </div>
      </generic-card>
    </section>
  `,
  styleUrl: './launch-help.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class LaunchHelpComponent {
  protected readonly requirements = [
    { label: 'os', value: 'requirementOs' },
    { label: 'docker', value: 'requirementDocker' },
    { label: 'wsl', value: 'requirementWsl' },
    { label: 'resources', value: 'requirementResources' },
  ] as const;
  protected readonly pairSteps = ['open', 'enter', 'consent'] as const;
  /** Errors the terminal may print, each with what to do. */
  readonly troubles = input.required<readonly DockerRunTrouble[]>();
  /** Commands that tell whether Docker and WSL are ready, one per line. */
  readonly diagnostics = input.required<string>();
  /** Whether linking an app that is already open applies to this moment. */
  readonly showPairing = input(false);
  /** The live one-time code to type in the app, or null while there is none. */
  readonly pairingCode = input<string | null>(null);
}
