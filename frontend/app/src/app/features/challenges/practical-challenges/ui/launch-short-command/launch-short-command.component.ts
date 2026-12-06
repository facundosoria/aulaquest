import { DOCUMENT } from '@angular/common';
import { ChangeDetectionStrategy, Component, computed, inject, input, model } from '@angular/core';

import { GenericCodeBlock, GenericSegmented } from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../../core/i18n';

/** Operating systems the student can pick for the short command. */
export type LaunchOs = 'windows' | 'linux' | 'macos';

const LAUNCH_OS_IDS: readonly LaunchOs[] = ['windows', 'linux', 'macos'];

/** Minimal slice of `Navigator` used to guess the operating system. */
interface NavigatorLike {
  readonly userAgent?: string;
  readonly platform?: string;
  readonly maxTouchPoints?: number;
}

/**
 * Guesses the student's operating system from the browser. It is only a default: the student can
 * change it. Anything that cannot run the desktop app (phones, tablets, ChromeOS) or that is
 * unknown (SSR, tests) falls back to Windows, the supported platform.
 * @param navigatorLike browser navigator, or null/undefined when there is none
 * @returns the guessed operating system
 */
export function detectLaunchOs(navigatorLike: NavigatorLike | null | undefined): LaunchOs {
  const hint = `${navigatorLike?.platform ?? ''} ${navigatorLike?.userAgent ?? ''}`.toLowerCase();
  if (/android|iphone|ipad|ipod|cros/.test(hint)) {
    return 'windows';
  }
  if (hint.includes('mac')) {
    // iPadOS reports a desktop Mac; only a touch screen gives it away.
    return (navigatorLike?.maxTouchPoints ?? 0) > 1 ? 'windows' : 'macos';
  }
  if (/linux|x11/.test(hint)) {
    return 'linux';
  }
  return 'windows';
}

/**
 * Presentational short launch command: one line that pulls the pinned image and starts the app,
 * per operating system. macOS has no command: the launcher runs on Windows and Linux only, so that tab
 * says so. The container decides when to render it (never with an expired code), so it owns no expiry
 * logic.
 */
@Component({
  selector: 'app-launch-short-command',
  imports: [GenericCodeBlock, GenericSegmented, TPipe],
  template: `
    <section class="short" aria-labelledby="launch-short-title" data-testid="short-command">
      <header class="short-head">
        <!-- The panel heading already names the moment: this one only orders the page for readers. -->
        <h3 id="launch-short-title" class="tpi-sr-only">
          {{ 'attemptLaunch.shortCommand.title' | t }}
        </h3>
        <generic-segmented
          [options]="osOptions()"
          [value]="os()"
          (valueChange)="onOs($event)"
          [label]="'attemptLaunch.shortCommand.osLabel' | t"
        />
      </header>
      <!-- Politely announces the system the command now shown is for. -->
      <p class="tpi-sr-only" aria-live="polite" data-testid="short-announcement">
        @if (picked(); as chosen) {
          {{ 'attemptLaunch.shortCommand.shown' | t: { os: osLabel(chosen) } }}
        }
      </p>

      @if (os() === 'macos') {
        <!-- The launcher runs on Windows and Linux only. -->
        <p class="short-note" data-testid="short-macos">
          {{ 'attemptLaunch.shortCommand.macosUnavailable' | t }}
        </p>
      } @else if (command(); as current) {
        <generic-code-block
          [code]="current"
          [filename]="os() === 'windows' ? 'PowerShell' : 'Terminal'"
          [showCopyButton]="true"
          data-testid="short-command-code"
        />
        @if (os() === 'linux') {
          <p class="short-note" data-testid="short-linux-note">
            {{ 'attemptLaunch.shortCommand.linuxExperimental' | t }}
          </p>
        }
      } @else {
        <p class="short-note" data-testid="short-unavailable">
          {{ 'attemptLaunch.shortCommand.unavailable' | t }}
        </p>
      }
    </section>
  `,
  styleUrl: './launch-short-command.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class LaunchShortCommandComponent {
  private readonly document = inject(DOCUMENT);
  private readonly i18n = inject(I18nPort);

  /** One-line command for Windows (PowerShell), or null when the backend sent none. */
  readonly windowsCommand = input<string | null | undefined>(null);

  /** One-line command for Linux, or null when the backend sent none. */
  readonly unixCommand = input<string | null | undefined>(null);

  /**
   * The system the student picked, or null while the default applies. Two-way so the parent can
   * keep it when this component is destroyed (for example while the code is expired).
   */
  readonly picked = model<LaunchOs | null>(null);
  private readonly detected = detectLaunchOs(this.document.defaultView?.navigator);

  /** Operating system shown: the student's pick, or the guess from the browser. */
  protected readonly os = computed(() => this.picked() ?? this.defaultOs());
  /** The guess from the browser, moved to the system that has a command when the guess has none. */
  private readonly defaultOs = computed((): LaunchOs => {
    const windows = this.windowsCommand();
    const unix = this.unixCommand();
    if (this.detected === 'windows' && !windows && unix) {
      return 'linux';
    }
    if (this.detected === 'linux' && !unix && windows) {
      return 'windows';
    }
    return this.detected;
  });
  protected readonly osOptions = computed(() => {
    this.i18n.lang();
    return LAUNCH_OS_IDS.map(id => ({
      value: id,
      label: this.i18n.t(`attemptLaunch.shortCommand.os.${id}`),
    }));
  });
  protected readonly command = computed(() => {
    const os = this.os();
    if (os === 'macos') return null;
    return os === 'windows' ? this.windowsCommand() : this.unixCommand();
  });

  protected osLabel(id: LaunchOs): string {
    return this.i18n.t(`attemptLaunch.shortCommand.os.${id}`);
  }

  protected onOs(value: string): void {
    const picked = LAUNCH_OS_IDS.find(id => id === value);
    if (picked) {
      this.picked.set(picked);
    }
  }
}
