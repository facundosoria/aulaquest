import { I18nPort } from '../../../../core/i18n';
import { APP_CONTAINER_NAME } from './run-command';

/** One error the console may print after pasting the command, and what to do about it. */
export interface DockerRunTrouble {
  /** What the student sees in the console. */
  readonly symptom: string;
  /** What to do, in plain language. */
  readonly remedy: string;
}

/** Keys of `attemptLaunch.troubles`, one per error of the run command contract. */
const TROUBLE_KEYS = [
  'notRecognized',
  'daemon',
  'nameInUse',
  'noDisplay',
  'sandbox',
  'extraArguments',
  'pullDenied',
  'invalidCode',
] as const;

/**
 * The errors of `docs/run-command-contract.md` (desktop repository), explained for the student.
 * The page cannot see the console, so it lists them next to the command.
 * @param i18n translation port, read in the active language
 * @returns one entry per error
 */
export function dockerRunTroubles(i18n: I18nPort): readonly DockerRunTrouble[] {
  const params = { name: APP_CONTAINER_NAME };
  return TROUBLE_KEYS.map(key => ({
    symptom: i18n.t(`attemptLaunch.troubles.${key}.symptom`, params),
    remedy: i18n.t(`attemptLaunch.troubles.${key}.remedy`, params),
  }));
}

/** Commands that tell whether Docker and WSL are ready (PowerShell or cmd). */
export const DOCKER_DIAGNOSTICS: readonly string[] = [
  'docker version',
  'wsl --version',
  'wsl --update',
  'wsl --shutdown',
];
