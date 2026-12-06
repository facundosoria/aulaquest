import { ChangeDetectionStrategy, Component, computed, inject, model, signal } from '@angular/core';

import {
  GenericButton,
  GenericCallout,
  GenericCodeBlock,
  GenericDisclosure,
  GenericModal,
  GenericSkeleton,
  GenericTabItem,
  GenericTabs,
} from '@2026-p4-fe/ui';

import { OverlayFocusDirective } from '../../../../../core/a11y/overlay-focus.directive';
import { errorStatus } from '../../../../../core/http/user-error-message';
import { I18nPort, TPipe } from '../../../../../core/i18n';

import { PracticalEnvironmentService } from '../../data-access/practical-environment.service';
import { RunCommandShell, buildPullCommand } from '../../data-access/run-command';

/** Operating systems the download is explained for. */
type EnvironmentOs = 'windows' | 'macos' | 'linux';

/** In the order the tabs are shown. */
const ENVIRONMENTS: readonly EnvironmentOs[] = ['windows', 'macos', 'linux'];

/** Shell of each system, so the command is quoted the way its terminal expects. */
const SHELL_OF: Readonly<Record<EnvironmentOs, RunCommandShell>> = {
  windows: 'powershell',
  macos: 'bash',
  linux: 'bash',
};

/** What has to be installed before pulling, one dictionary key per line. */
const PREREQUISITES: Readonly<Record<EnvironmentOs, readonly string[]>> = {
  windows: ['windowsDocker', 'windowsTerminal'],
  macos: ['macDocker', 'macAppleSilicon'],
  linux: ['linuxDocker', 'linuxGroup'],
};

/** Error codes of the install script that apply to each system, in catalog order. */
export const ERRORS: Readonly<Record<'windows' | 'linux', readonly string[]>> = {
  windows: ['e01', 'e02', 'e03', 'e04', 'e06', 'e07', 'e08', 'e09', 'e10', 'e12', 'e13'],
  linux: ['e01', 'e03', 'e04', 'e05', 'e06', 'e08', 'e09', 'e10', 'e11', 'e12', 'e13'],
};

/** Error codes whose fix instructions depend on the operating system. */
const OS_SPECIFIC_ERRORS: readonly string[] = ['e03', 'e04', 'e06'];

/** Warnings of the install script that quote a recommended value: both systems, never stop the download. */
const VALUE_WARNINGS: readonly string[] = ['w01', 'w02', 'w03'];

/** Warning of the install script that needs no value; it keeps its own cause and fix. */
const CONTAINER_WARNING = 'w04';

/** Official download pages of the software the install script checks. */
const DOCKER_INSTALL_URL: Readonly<Record<'windows' | 'linux', string>> = {
  windows: 'https://docs.docker.com/desktop/setup/install/windows-install/',
  linux: 'https://docs.docker.com/engine/install/',
};
const WSL_INSTALL_URL = 'https://learn.microsoft.com/windows/wsl/install';

/** One line of the requirements list. */
interface RequirementRow {
  readonly label: string;
  readonly value: string;
}

/** Software the student has to have before running the command; linked to its official page. */
interface SoftwareItem {
  readonly text: string;
  readonly href?: string;
}

/** One frequent error or warning, as the disclosure shows it. */
interface FrequentError {
  readonly code: string;
  readonly title: string;
  /** Cause and fix of an error. The warnings carry the one `text` of their bundle instead. */
  readonly cause?: string;
  readonly solution?: string;
  /** Text of the install script bundle, already completed with the recommended value. */
  readonly text?: string;
}

/**
 * "Entorno de prácticos": how to download the desktop app (IDE) the student solves practical
 * challenges with. The image is the general one of the platform, shared by every practical
 * challenge, so the same command works for any course; it is pinned by digest, never `latest`.
 *
 * It is mounted only while it is open, so the environment is read when the student asks for it
 * and not on every course screen. Windows and Linux show the one-line install script, the
 * requirements the backend publishes and the frequent errors of their system; when the deployment
 * does not serve the script yet they keep the plain `docker pull` and its prerequisites. macOS is
 * unchanged. The copy button is the one of `GenericCodeBlock`.
 */
@Component({
  selector: 'app-practical-environment-modal',
  imports: [
    GenericButton,
    GenericCallout,
    GenericCodeBlock,
    GenericDisclosure,
    GenericModal,
    GenericSkeleton,
    GenericTabs,
    OverlayFocusDirective,
    TPipe,
  ],
  template: `
    <generic-modal
      [(open)]="open"
      size="lg"
      [title]="'practicalEnvironment.title' | t"
      [subtitle]="'practicalEnvironment.subtitle' | t"
      [closeLabel]="'common.actions.close' | t"
    >
      @if (loading()) {
        <generic-skeleton variant="card" [lines]="6" />
      } @else if (failed()) {
        <generic-callout tone="danger" [title]="'practicalEnvironment.errorTitle' | t">
          <p>{{ 'practicalEnvironment.errorBody' | t }}</p>
          <generic-button action variant="secondary" size="sm" (click)="service.reload()">
            {{ 'common.actions.retry' | t }}
          </generic-button>
        </generic-callout>
      } @else if (!command()) {
        <generic-callout tone="warning" [title]="'practicalEnvironment.missingTitle' | t">
          <p>
            {{
              (localImage()
                ? 'practicalEnvironment.localImageBody'
                : 'practicalEnvironment.missingBody'
              ) | t
            }}
          </p>
        </generic-callout>
      } @else {
        <generic-tabs [tabs]="tabs()" [(activeId)]="os" align="start" />

        <section class="os" [attr.aria-label]="'practicalEnvironment.tabs.' + os() | t">
          @if (showInstall()) {
            <p class="steps">{{ 'practicalEnvironment.install.intro' | t }}</p>
          } @else {
            <h3 class="block-title">{{ 'practicalEnvironment.prerequisitesTitle' | t }}</h3>
            <ul class="prerequisites">
              @for (item of prerequisites(); track item) {
                <li>{{ item }}</li>
              }
            </ul>
            <p class="steps">{{ 'practicalEnvironment.steps' | t }}</p>
          }

          @if (requirements()) {
            <h3 class="block-title">{{ 'practicalEnvironment.requirements.title' | t }}</h3>
            <dl class="requirements">
              @for (row of requirementRows(); track row.label) {
                <div class="requirement">
                  <dt>{{ row.label }}</dt>
                  <dd>{{ row.value }}</dd>
                </div>
              }
            </dl>

            @if (software().length > 0) {
              <h4 class="block-title">
                {{ 'practicalEnvironment.requirements.softwareTitle' | t }}
              </h4>
              <ul class="software">
                @for (item of software(); track item.text) {
                  <li>
                    @if (item.href) {
                      <a [href]="item.href" target="_blank" rel="noopener noreferrer">
                        {{ item.text }}
                      </a>
                    } @else {
                      {{ item.text }}
                    }
                  </li>
                }
              </ul>
            }
          }

          <generic-code-block
            [code]="command()"
            [filename]="'practicalEnvironment.terminal.' + terminal() | t"
            [showCopyButton]="true"
            [copyFailedLabel]="'practicalEnvironment.copyFailed' | t"
            data-testid="environment-command"
          />

          @if (showInstall() && frequentErrors().length > 0) {
            <h3 class="block-title">{{ 'practicalEnvironment.errors.title' | t }}</h3>
            <div class="errors">
              @for (item of frequentErrors(); track item.code) {
                <generic-disclosure density="compact" [title]="item.code + ' — ' + item.title">
                  @if (item.cause && item.solution) {
                    <p class="error-label">{{ 'practicalEnvironment.errors.cause' | t }}</p>
                    <p class="error-text">{{ item.cause }}</p>
                    <p class="error-label">{{ 'practicalEnvironment.errors.solution' | t }}</p>
                    <p class="error-text error-solution">{{ item.solution }}</p>
                  }
                  @if (item.text) {
                    <p class="error-text error-solution">{{ item.text }}</p>
                  }
                </generic-disclosure>
              }
            </div>
          }

          <p class="version">
            {{ 'practicalEnvironment.version' | t: { image: imageName(), digest: digest() } }}
          </p>
        </section>
      }
    </generic-modal>
  `,
  styles: `
    :host {
      display: contents;
    }

    .os {
      display: grid;
      gap: var(--space-3, 0.75rem);
      margin-top: var(--space-3, 0.75rem);
      min-width: 0;
    }

    /* The command is clipped to the width of the dialog: the block scrolls inside, so the page
       and the dialog never scroll sideways and the copy button stays in its header. */
    .os generic-code-block {
      display: block;
      min-width: 0;
      max-width: 100%;
    }

    .block-title {
      margin: 0;
      font-size: var(--fs-small);
      text-transform: uppercase;
      letter-spacing: 0.04em;
      color: var(--tpi-text-secondary);
    }

    .prerequisites,
    .software {
      margin: 0;
      padding-left: 1.25rem;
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
      text-align: right;
    }

    .software a {
      color: var(--tpi-primary);
    }

    .errors {
      display: grid;
      gap: var(--space-2);
    }

    .error-label {
      margin: 0;
      font-size: var(--fs-small);
      text-transform: uppercase;
      color: var(--tpi-text-secondary);
    }

    .error-text {
      margin: 0;
    }

    .error-solution {
      white-space: pre-line;
    }

    .steps,
    .version {
      margin: 0;
      color: var(--tpi-text-secondary);
      font-size: var(--fs-small);
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class PracticalEnvironmentModalComponent {
  private readonly i18n = inject(I18nPort);
  protected readonly service = inject(PracticalEnvironmentService);

  /** Two-way open state of the dialog. */
  readonly open = model(true);
  /** Operating system of the visible instructions. */
  protected readonly os = signal<EnvironmentOs>('windows');

  private readonly imageRef = computed(() =>
    (this.service.environment.value()?.imageRef ?? '').trim(),
  );
  /** The environment was not read yet. */
  protected readonly loading = computed(
    () => !this.service.environment.hasValue() && !this.service.environment.error(),
  );
  /** The environment could not be read: the callout offers the retry. A 404 means the service does
   * not expose the environment yet, which reads as "the image is not published", not as a failure. */
  protected readonly failed = computed(() => {
    const error = this.service.environment.error();
    return !!error && errorStatus(error) !== 404;
  });
  /** A local image of this computer can not be pulled: it is already there. */
  protected readonly localImage = computed(() => this.imageRef().startsWith('sha256:'));

  private readonly installCommands = computed(
    () => this.service.environment.value()?.installCommands ?? null,
  );
  /** The backend serves the install script for the system on screen, so its command is used. */
  protected readonly showInstall = computed(() => {
    const os = this.os();
    return os !== 'macos' && !!this.installCommands()?.[os];
  });

  /** The install command of the system, or the `docker pull` of the image as a fallback. */
  protected readonly command = computed(() => {
    if (this.showInstall()) {
      const commands = this.installCommands();
      const os = this.os();
      return commands && os !== 'macos' ? commands[os] : '';
    }
    const ref = this.imageRef();
    return ref ? (buildPullCommand(ref, SHELL_OF[this.os()]) ?? '') : '';
  });

  /** Requirements of the backend; macOS keeps its current instructions without them. */
  protected readonly requirements = computed(() => {
    if (this.os() === 'macos') return null;
    return this.service.environment.value()?.requirements ?? null;
  });

  protected readonly requirementRows = computed<readonly RequirementRow[]>(() => {
    this.i18n.lang();
    const requirements = this.requirements();
    if (!requirements) return [];
    const { minimum, recommended } = requirements;
    return [
      {
        label: this.i18n.t('practicalEnvironment.requirements.ram'),
        value: this.range(minimum.ramGb, recommended.ramGb, 'GB'),
      },
      {
        label: this.i18n.t('practicalEnvironment.requirements.disk'),
        value: this.range(minimum.diskGb, recommended.diskGb, 'GB'),
      },
      {
        label: this.i18n.t('practicalEnvironment.requirements.cpu'),
        value: this.range(minimum.cpuCores, recommended.cpuCores),
      },
    ];
  });

  /** Software the command checks, with the official page of each download. */
  protected readonly software = computed<readonly SoftwareItem[]>(() => {
    this.i18n.lang();
    const requirements = this.requirements();
    if (!requirements) return [];
    const os = this.os();
    const items: SoftwareItem[] = [
      {
        text: this.i18n.t('practicalEnvironment.requirements.docker', {
          version: requirements.dockerVersion,
        }),
        href: DOCKER_INSTALL_URL[os === 'linux' ? 'linux' : 'windows'],
      },
    ];
    if (os === 'windows') {
      items.push({
        text: this.i18n.t('practicalEnvironment.requirements.windows', {
          build: requirements.windowsBuild,
        }),
      });
      items.push({
        text: this.i18n.t('practicalEnvironment.requirements.wsl'),
        href: WSL_INSTALL_URL,
      });
    } else {
      items.push({ text: this.i18n.t('practicalEnvironment.requirements.display') });
    }
    return items;
  });

  /**
   * Errors and warnings of the system on screen, closed by default. W01-W03 quote the recommended
   * value the backend sends; without it their bundle text cannot be completed, so only W04 is listed.
   */
  protected readonly frequentErrors = computed<readonly FrequentError[]>(() => {
    this.i18n.lang();
    const os = this.os();
    if (os === 'macos') return [];
    const errors = ERRORS[os].map(key => ({
      code: `APP-${key.toUpperCase()}`,
      title: this.i18n.t(`practicalEnvironment.errors.${key}.title`),
      cause: this.i18n.t(`practicalEnvironment.errors.${key}.cause`),
      solution: this.solutionFor(key, os),
    }));
    const containerWarning: FrequentError = {
      code: `APP-${CONTAINER_WARNING.toUpperCase()}`,
      title: this.i18n.t(`practicalEnvironment.errors.${CONTAINER_WARNING}.title`),
      cause: this.i18n.t(`practicalEnvironment.errors.${CONTAINER_WARNING}.cause`),
      solution: this.i18n.t(`practicalEnvironment.errors.${CONTAINER_WARNING}.solution`),
    };
    const recommended = this.requirements()?.recommended;
    if (!recommended) return [...errors, containerWarning];
    const params = {
      recRam: recommended.ramGb,
      recCpu: recommended.cpuCores,
      recDisk: recommended.diskGb,
    };
    const valueWarnings = VALUE_WARNINGS.map(key => ({
      code: `APP-${key.toUpperCase()}`,
      title: this.i18n.t(`practicalEnvironment.errors.${key}.title`),
      text: this.i18n.t(`practicalEnvironment.errors.${key}.text`, params),
    }));
    return [...errors, ...valueWarnings, containerWarning];
  });

  private solutionFor(key: string, os: 'windows' | 'linux'): string {
    const osSuffix = os === 'windows' ? 'solutionWindows' : 'solutionLinux';
    const osSpecificKey = `practicalEnvironment.errors.${key}.${osSuffix}`;
    const solutionKey =
      this.i18n.has(osSpecificKey) || OS_SPECIFIC_ERRORS.includes(key)
        ? osSpecificKey
        : `practicalEnvironment.errors.${key}.solution`;
    return this.i18n.t(solutionKey);
  }

  /** Repository of the image, without the digest. */
  protected readonly imageName = computed(() => {
    const ref = this.imageRef();
    const at = ref.indexOf('@');
    return at > 0 ? ref.slice(0, at) : '';
  });

  /** Short digest, so the student sees the version is pinned and not a moving tag. */
  protected readonly digest = computed(() => {
    const ref = this.imageRef();
    const at = ref.indexOf('@');
    const full = at >= 0 ? ref.slice(at + 1) : ref;
    return full.length > 19 ? `${full.slice(0, 19)}…` : full;
  });

  protected readonly terminal = computed(() =>
    this.os() === 'windows' ? 'powershell' : 'terminal',
  );

  protected readonly tabs = computed<GenericTabItem[]>(() => {
    this.i18n.lang();
    return ENVIRONMENTS.map(id => ({ id, label: this.i18n.t(`practicalEnvironment.tabs.${id}`) }));
  });

  protected readonly prerequisites = computed(() => {
    this.i18n.lang();
    return PREREQUISITES[this.os()].map(key =>
      this.i18n.t(`practicalEnvironment.prerequisites.${key}`),
    );
  });

  private range(minimum: number, recommended: number, unit = ''): string {
    const format = (value: number): string => (unit ? `${value} ${unit}` : `${value}`);
    return this.i18n.t('practicalEnvironment.requirements.range', {
      min: format(minimum),
      rec: format(recommended),
    });
  }
}
