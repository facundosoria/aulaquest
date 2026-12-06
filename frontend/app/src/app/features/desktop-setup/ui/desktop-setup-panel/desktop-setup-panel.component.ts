import { DOCUMENT, NgTemplateOutlet } from '@angular/common';
import { ChangeDetectionStrategy, Component, computed, inject, input, signal } from '@angular/core';

import {
  GenericButton,
  GenericCallout,
  GenericCard,
  GenericCodeBlock,
  GenericSegmented,
  GenericSkeleton,
} from '@2026-p4-fe/ui';

import { errorStatus } from '../../../../core/http/user-error-message';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { PracticalEnvironmentService } from '../../../challenges/practical-challenges/data-access/practical-environment.service';
import { detectLaunchOs } from '../../../challenges/practical-challenges/ui/launch-short-command/launch-short-command.component';

/** Systems the "open without code" command exists for. macOS has no such command yet. */
type SetupOs = 'windows' | 'linux';

const SETUP_OS_IDS: readonly SetupOs[] = ['windows', 'linux'];

/** One line of the requirements list. */
interface RequirementRow {
  readonly label: string;
  readonly value: string;
}

/**
 * What the student needs to prepare the computer for the practical challenges: what the setup is,
 * the requirements and the command that opens the desktop app without a pairing code. It is the
 * body of the "Preparar mi equipo" page and of the onboarding step, which share it. The work
 * happens in the desktop app; nothing here can know whether the student finished.
 */
@Component({
  selector: 'app-desktop-setup-panel',
  imports: [
    GenericButton,
    GenericCallout,
    GenericCard,
    GenericCodeBlock,
    GenericSegmented,
    GenericSkeleton,
    NgTemplateOutlet,
    TPipe,
  ],
  template: `
    <ng-template #what>
      <section class="panel" aria-labelledby="desktop-setup-what-title">
        <h2 id="desktop-setup-what-title" [attr.aria-level]="headingLevel()">
          {{ 'desktopSetup.what.title' | t }}
        </h2>
        <p>{{ 'desktopSetup.what.body' | t }}</p>
        <ul>
          <li>{{ 'desktopSetup.what.stepOpen' | t }}</li>
          <li>{{ 'desktopSetup.what.stepReview' | t }}</li>
          <li>{{ 'desktopSetup.what.stepHello' | t }}</li>
        </ul>
        <p data-testid="desktop-setup-size">{{ 'desktopSetup.what.size' | t }}</p>
      </section>
    </ng-template>

    <ng-template #requirements>
      <section class="panel" aria-labelledby="desktop-setup-requirements-title">
        <h2 id="desktop-setup-requirements-title" [attr.aria-level]="headingLevel()">
          {{ 'practicalEnvironment.requirements.title' | t }}
        </h2>
        <dl class="requirements" data-testid="desktop-setup-requirements">
          @for (row of requirementRows(); track row.label) {
            <div class="requirement">
              <dt>{{ row.label }}</dt>
              <dd>{{ row.value }}</dd>
            </div>
          }
        </dl>
        <p class="small">
          {{ 'practicalEnvironment.requirements.docker' | t: dockerParams() }}
        </p>
      </section>
    </ng-template>

    <ng-template #command>
      <section class="panel" aria-labelledby="desktop-setup-command-title">
        <h2 id="desktop-setup-command-title" [attr.aria-level]="headingLevel()">
          {{ 'desktopSetup.command.title' | t }}
        </h2>
        <p>{{ 'desktopSetup.command.lead' | t }}</p>
        <generic-segmented
          [options]="osOptions()"
          [value]="os()"
          (valueChange)="onOs($event)"
          [label]="'desktopSetup.command.osLabel' | t"
        />
        @if (openCommand(); as current) {
          <generic-code-block
            [code]="current"
            [filename]="os() === 'windows' ? 'PowerShell' : 'Terminal'"
            [showCopyButton]="true"
            [copyFailedLabel]="'practicalEnvironment.copyFailed' | t"
            data-testid="desktop-setup-command"
          />
        } @else {
          <p class="small" data-testid="desktop-setup-no-command">
            {{ 'desktopSetup.command.missingForOs' | t }}
          </p>
        }
      </section>
    </ng-template>

    @if (showWhat()) {
      @if (framed()) {
        <generic-card class="what-card"><ng-container [ngTemplateOutlet]="what" /></generic-card>
      } @else {
        <ng-container [ngTemplateOutlet]="what" />
      }
    }

    @if (loading()) {
      <generic-skeleton class="wide" variant="card" [lines]="6" />
    } @else if (failed()) {
      <generic-callout
        class="wide"
        tone="danger"
        [title]="'desktopSetup.error.title' | t"
        data-testid="desktop-setup-error"
      >
        <p>{{ 'desktopSetup.error.body' | t }}</p>
        <generic-button action variant="secondary" size="sm" (click)="service.reload()">
          {{ 'common.actions.retry' | t }}
        </generic-button>
      </generic-callout>
    } @else if (!hasOpenCommands()) {
      <generic-callout
        class="wide"
        tone="info"
        [title]="'desktopSetup.unavailable.title' | t"
        data-testid="desktop-setup-unavailable"
      >
        <p>{{ 'desktopSetup.unavailable.body' | t }}</p>
      </generic-callout>
    } @else {
      @if (requirementRows().length > 0) {
        @if (framed()) {
          <generic-card class="req-card">
            <ng-container [ngTemplateOutlet]="requirements" />
          </generic-card>
        } @else {
          <ng-container [ngTemplateOutlet]="requirements" />
        }
      }

      @if (framed()) {
        <generic-card class="wide"><ng-container [ngTemplateOutlet]="command" /></generic-card>
      } @else {
        <ng-container [ngTemplateOutlet]="command" />
      }

      <generic-callout
        class="wide"
        tone="info"
        density="compact"
        data-testid="desktop-setup-update-note"
      >
        <p>{{ 'desktopSetup.updateNote' | t }}</p>
      </generic-callout>
    }
  `,
  styles: `
    :host {
      display: grid;
      gap: var(--page-gap);
      min-width: 0;
    }

    /*
     * The two cards of the row are as tall as the taller one: the card's own box fills its host,
     * which the grid has stretched.
     */
    .what-card,
    .req-card {
      display: grid;
    }

    /* What takes the whole row; the command and the notes always do. */
    .wide,
    .what-card {
      grid-column: 1 / -1;
    }

    /*
     * On a wide screen the explanation and the requirements share a row (the explanation is the
     * longer one, so it gets the wider column), and the command below takes the full width its
     * long line needs. Inside another card (the onboarding step) it stays one column.
     */
    @media (width >= 60rem) {
      :host(:not(.compact)) {
        grid-template-columns: minmax(0, 5fr) minmax(0, 3fr);
      }

      .what-card:has(+ .req-card) {
        grid-column: 1;
      }
    }

    .panel {
      display: grid;
      gap: var(--space-3);
      min-width: 0;
    }

    .panel h2,
    .panel p,
    .panel ul {
      margin: 0;
    }

    /*
     * Inside another card (the onboarding step) the blocks are sections of it: more air between
     * them, and titles that stay below the title of the step instead of competing with it.
     */
    :host(.compact) {
      gap: var(--space-5);
    }

    :host(.compact) .panel h2 {
      font-family: var(--font-ui);
      font-size: var(--fs-body);
      font-weight: 700;
    }

    .panel ul {
      padding-inline-start: 1.25rem;
    }

    .panel generic-code-block {
      display: block;
      min-width: 0;
      max-width: 100%;
    }

    .small {
      font-size: var(--fs-small);
      color: var(--tpi-text-secondary);
    }

    .requirements {
      display: grid;
      gap: var(--space-2);
      margin: 0;
    }

    .requirement {
      display: flex;
      gap: var(--space-2);
      justify-content: space-between;
    }

    .requirement dt {
      color: var(--tpi-text-secondary);
    }

    .requirement dd {
      margin: 0;
      text-align: end;
    }
  `,
  host: { '[class.compact]': '!framed()' },
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class DesktopSetupPanelComponent {
  private readonly i18n = inject(I18nPort);
  private readonly document = inject(DOCUMENT);
  protected readonly service = inject(PracticalEnvironmentService);

  /** Wraps each block in a card; the onboarding step is already inside one. */
  readonly framed = input(true);
  /** Under the title of the step it sits in (the onboarding), its titles are one level down. */
  protected readonly headingLevel = computed(() => (this.framed() ? 2 : 3));
  /** The explanation of what the setup is; the onboarding step has its own copy for it. */
  readonly showWhat = input(true);

  private readonly picked = signal<SetupOs | null>(null);
  private readonly detected = detectLaunchOs(this.document.defaultView?.navigator);

  private readonly environment = computed(() => this.service.environment.value() ?? null);
  private readonly openCommands = computed(() => this.environment()?.openCommands ?? null);

  /** The backend did not answer yet. */
  protected readonly loading = computed(
    () => !this.service.environment.hasValue() && !this.service.environment.error(),
  );
  /** A 404 is an older backend without the endpoint: it reads as "not available yet". */
  protected readonly failed = computed(() => {
    const error = this.service.environment.error();
    return !!error && errorStatus(error) !== 404;
  });
  /** Whether the backend offers the open commands at all (an older one does not). */
  protected readonly hasOpenCommands = computed(() => {
    const commands = this.openCommands();
    return !!commands && (!!commands.windows || !!commands.linux);
  });

  /** System shown: the pick, or the guess from the browser moved to a system that has a command. */
  protected readonly os = computed((): SetupOs => {
    const picked = this.picked();
    if (picked) return picked;
    const commands = this.openCommands();
    const guess: SetupOs = this.detected === 'linux' ? 'linux' : 'windows';
    if (commands && !commands[guess]) return guess === 'windows' ? 'linux' : 'windows';
    return guess;
  });
  /** The pairing command is never a fallback: only `open_commands` feeds this. */
  protected readonly openCommand = computed(() => this.openCommands()?.[this.os()] ?? '');

  protected readonly osOptions = computed(() => {
    this.i18n.lang();
    return SETUP_OS_IDS.map(id => ({
      value: id,
      label: this.i18n.t(`practicalEnvironment.tabs.${id}`),
    }));
  });

  protected readonly requirementRows = computed<readonly RequirementRow[]>(() => {
    this.i18n.lang();
    const requirements = this.environment()?.requirements;
    if (!requirements) return [];
    const { minimum, recommended } = requirements;
    const range = (min: number, rec: number, unit = ''): string => {
      const format = (value: number): string => (unit ? `${value} ${unit}` : `${value}`);
      return this.i18n.t('practicalEnvironment.requirements.range', {
        min: format(min),
        rec: format(rec),
      });
    };
    return [
      {
        label: this.i18n.t('practicalEnvironment.requirements.ram'),
        value: range(minimum.ramGb, recommended.ramGb, 'GB'),
      },
      {
        label: this.i18n.t('practicalEnvironment.requirements.disk'),
        value: range(minimum.diskGb, recommended.diskGb, 'GB'),
      },
      {
        label: this.i18n.t('practicalEnvironment.requirements.cpu'),
        value: range(minimum.cpuCores, recommended.cpuCores),
      },
    ];
  });

  protected readonly dockerParams = computed(() => ({
    version: this.environment()?.requirements?.dockerVersion ?? '',
  }));

  protected onOs(value: string): void {
    const picked = SETUP_OS_IDS.find(id => id === value);
    if (picked) this.picked.set(picked);
  }
}
