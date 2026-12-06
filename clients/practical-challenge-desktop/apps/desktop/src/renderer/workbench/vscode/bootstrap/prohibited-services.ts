import { ITelemetryService, IUpdateService } from '@codingame/monaco-vscode-api/services';
import { NullTelemetryService } from '@codingame/monaco-vscode-api/vscode/vs/platform/telemetry/common/telemetryUtils';
import { Event } from '@codingame/monaco-vscode-api/vscode/vs/base/common/event';
import { State } from '@codingame/monaco-vscode-api/vscode/vs/platform/update/common/update';

/**
 * Disabled Update Service implementation that guarantees zero update checks or downloads.
 */
class DisabledUpdateService {
  readonly onStateChange = Event.None;
  readonly state = State.Uninitialized;
  readonly isLatestVersion = (): Promise<boolean> => Promise.resolve(true);
  readonly checkForUpdates = (): void => {};
  readonly downloadUpdate = (): Promise<void> => Promise.resolve();
  readonly applyUpdate = (): Promise<void> => Promise.resolve();
  readonly quitAndInstall = (): void => {};
  readonly _applySpecificUpdate = (): void => {};
  readonly setInternalOrg = (): void => {};
}

/**
 * Returns service override map disabling prohibited services:
 * - Telemetry (ITelemetryService -> NullTelemetryService)
 * - Updates (IUpdateService -> DisabledUpdateService)
 *
 * Terminal, extensions gallery, and remote development services are omitted from service overrides
 * and neutralized via workbench construction options and configuration defaults.
 */
export function getProhibitedServiceOverrides(): Record<string, unknown> {
  return {
    [ITelemetryService.toString()]: NullTelemetryService,
    [IUpdateService.toString()]: new DisabledUpdateService(),
  };
}

/**
 * Hardened default configuration forbidding telemetry, updates, extension gallery,
 * remote development, and external connections.
 */
export const PROHIBITED_SERVICES_CONFIG_DEFAULTS: Record<string, unknown> = {
  // Telemetry disabled completely
  'telemetry.telemetryLevel': 'off',
  'telemetry.enableCrashReporter': false,
  'telemetry.enableTelemetry': false,

  // Updates disabled
  'update.mode': 'none',
  'update.showReleaseNotes': false,

  // Extensions & marketplace disabled
  'extensions.autoUpdate': false,
  'extensions.autoCheckUpdates': false,
  'extensions.ignoreRecommendations': true,
  'workbench.enableExperiments': false,
  'workbench.settings.enableNaturalLanguageSearch': false,

  // Terminal disabled
  'terminal.integrated.enabled': false,

  // Git & SCM UI disabled
  'git.enabled': false,
  'git.autoRepositoryDetection': false,

  // General network & external navigation disabled
  'workbench.externalBrowser': 'none',
  'workbench.trustedDomains': [],
};
