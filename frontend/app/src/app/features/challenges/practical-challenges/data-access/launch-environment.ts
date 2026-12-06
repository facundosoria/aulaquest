import { DOCUMENT } from '@angular/common';
import { Signal, computed, effect, inject, signal } from '@angular/core';

import {
  LaunchOs,
  detectLaunchOs,
} from '../ui/launch-short-command/launch-short-command.component';
import { LaunchWizardProgressService } from './launch-wizard-progress.service';
import { PracticalInstallCommandService } from './practical-install-command.service';

/** What the launch screens need to know about the computer the student runs the app on. */
export interface LaunchEnvironment {
  /**
   * The one owner of the selected system: the pick of this screen, else the one made on the screen
   * before it, else the guess from the browser.
   */
  readonly selectedOs: Signal<LaunchOs>;
  /** One-line macOS installer, read only while macOS is the selected system. */
  readonly macosInstallCommand: Signal<string | null>;
  /** The student picked a system in the wizard: it is remembered for the next screen. */
  pickOs(os: LaunchOs): void;
}

/** What differs between the screens that share {@link LaunchEnvironment}. */
export interface LaunchEnvironmentOptions {
  /** Challenge the wizard progress is kept under. */
  readonly challengeId: () => string | null | undefined;
}

/**
 * Selected system and macOS installer shared by the preparing and attempt screens.
 * Must run in an injection context.
 * @param options what each screen supplies
 * @returns the signals and the pick handler the wizard displays
 */
export function createLaunchEnvironment(options: LaunchEnvironmentOptions): LaunchEnvironment {
  const document = inject(DOCUMENT);
  const progress = inject(LaunchWizardProgressService);
  const installCommands = inject(PracticalInstallCommandService);
  const detectedOs = detectLaunchOs(document.defaultView?.navigator);
  const pickedOs = signal<LaunchOs | null>(null);

  const selectedOs = computed(() => pickedOs() ?? progress.os(options.challengeId()) ?? detectedOs);
  effect(() => {
    if (selectedOs() === 'macos') installCommands.enable();
  });

  return {
    selectedOs,
    macosInstallCommand: installCommands.command,
    pickOs: (os: LaunchOs): void => {
      pickedOs.set(os);
      progress.saveOs(options.challengeId(), os);
    },
  };
}
