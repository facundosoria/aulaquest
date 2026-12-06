import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';
import { rxResource } from '@angular/core/rxjs-interop';
import { GenericCodeBlock, GenericSpinner } from '@2026-p4-fe/ui';
import { catchError, forkJoin, of } from 'rxjs';

import { HttpGenericService, skipErrorToast } from '../../../../../../core/http';
import { TPipe } from '../../../../../../core/i18n/t.pipe';
import { commandOutputOf } from '../../evidence-event-detail.state';
import { evidencePayloadEndpoint } from '../../evidence-panel.service';
import { cleanTerminalText } from '../../data-access/terminal-text';

/**
 * A terminal command together with its output, as one console.
 *
 * It reads the payloads of the candidate `PTY_OUTPUT` chunks with the same lazy payload route the
 * detail uses, and keeps only the chunks whose signed `commandEventId` is this command. The
 * candidates come from the loaded timeline page, so the output may be partial or absent: the view
 * says so instead of guessing.
 */
@Component({
  selector: 'app-evidence-command-output',
  imports: [GenericCodeBlock, GenericSpinner, TPipe],
  template: `
    @if (candidates.isLoading()) {
      <generic-spinner size="sm" [label]="'evidencePanel.detail.states.loading' | t" />
    } @else {
      @if (command(); as text) {
        <generic-code-block [code]="console()" />
      }
      @if (!hasOutput()) {
        <p class="output__note" role="note" data-testid="command-output-missing">
          {{ 'evidencePanel.detail.families.terminalCommand.outputMissing' | t }}
        </p>
      } @else if (output().truncated) {
        <p class="output__note" role="note">
          {{ 'evidencePanel.detail.families.terminalOutput.truncatedNote' | t }}
        </p>
      }
    }
  `,
  styles: `
    .output__note {
      margin: 0.5rem 0 0;
      color: var(--tpi-text-secondary);
      font-size: var(--fs-small);
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class EvidenceCommandOutputComponent {
  private readonly http = inject(HttpGenericService);

  readonly attemptId = input.required<string>();

  /** The `eventId` of the `PTY_COMMAND`. */
  readonly commandEventId = input.required<string>();

  /** The command line, as recorded. */
  readonly command = input<string | undefined>(undefined);

  /** The `PTY_OUTPUT` events of the loaded timeline that can be this command's output. */
  readonly candidateIds = input.required<readonly string[]>();

  /** The payloads of the candidates, in order; one that cannot be read is `undefined`. */
  protected readonly candidates = rxResource<readonly unknown[], readonly string[]>({
    params: () => this.candidateIds(),
    stream: ({ params }) =>
      params.length === 0
        ? of([])
        : forkJoin(
            params.map(eventId =>
              this.http
                .get<unknown>(evidencePayloadEndpoint(this.attemptId(), eventId), {
                  context: skipErrorToast(),
                })
                .pipe(catchError(() => of(undefined))),
            ),
          ),
  });

  /** The chunks that name this command, in order. */
  protected readonly output = computed(() =>
    commandOutputOf(
      this.commandEventId(),
      this.candidates.hasValue() ? this.candidates.value() : [],
    ),
  );

  protected readonly hasOutput = computed(() => this.output().chunks.length > 0);

  /** `$ <command>` followed by the chunks, as the IDE terminal shows them. */
  protected readonly console = computed(() => {
    const body = this.output()
      .chunks.map(chunk => cleanTerminalText(chunk))
      .join('');
    const line = `$ ${cleanTerminalText(this.command() ?? '')}`;
    return body ? `${line}\n${body}` : line;
  });
}
