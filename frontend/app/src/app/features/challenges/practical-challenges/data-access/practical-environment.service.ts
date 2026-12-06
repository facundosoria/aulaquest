import { Injectable, inject } from '@angular/core';
import { HttpContext } from '@angular/common/http';

import { HttpGenericService } from '../../../../core/http';
import { I18nPort } from '../../../../core/i18n';
import { SKIP_ERROR_TOAST } from '../../../../core/interceptors/auth.interceptor';

import { PRACTICAL_CHALLENGE_API_PATH } from './practical-challenges.service';

/** Hardware the install script checks: below the minimum it stops, below the recommended it warns. */
export interface PracticalEnvironmentSizes {
  readonly ramGb: number;
  readonly diskGb: number;
  readonly cpuCores: number;
}

/** What the install script needs before downloading the IDE. */
export interface PracticalEnvironmentRequirements {
  readonly minimum: PracticalEnvironmentSizes;
  readonly recommended: PracticalEnvironmentSizes;
  readonly dockerVersion: string;
  readonly windowsBuild: number;
}

/** One-line install commands, present only when the deployment serves the public install script. */
export interface PracticalEnvironmentInstallCommands {
  readonly windows: string;
  readonly linux: string;
}

/**
 * One-line commands that open the desktop app WITHOUT a pairing code, for a student who already
 * has the image. Present only when the deployment serves them; an older backend omits the field.
 */
export interface PracticalEnvironmentOpenCommands {
  readonly windows: string;
  readonly linux: string;
}

/** One toolchain of the platform: ready (with its pinned image) or not configured yet. */
export interface PracticalEnvironmentToolchain {
  readonly status: 'ready' | 'not-configured';
  readonly imageRef?: string | null;
  readonly missingProperty?: string | null;
}

/** Readiness of the three toolchains the platform runs. */
export interface PracticalEnvironmentToolchains {
  readonly java: PracticalEnvironmentToolchain;
  readonly node: PracticalEnvironmentToolchain;
  readonly csharp: PracticalEnvironmentToolchain;
}

/**
 * Practical environment of the platform: the desktop app (IDE) a student runs in Docker to solve
 * practical challenges. It is ONE image for every practical challenge, whatever its type or
 * language: the backend answers the global `app.assessment.desktop.image-ref`, the same value the
 * pairing-codes answer carries, so a course can offer the download before any attempt exists.
 */
export interface PracticalEnvironment {
  /**
   * Pinned image (`<repository>@sha256:<64 hex>`, or a bare `sha256:<64 hex>` for a local image in
   * demos). `null` while the team has not published it yet.
   */
  readonly imageRef: string | null;
  /** Requirements of the install script. Absent while the backend does not send them yet. */
  readonly requirements?: PracticalEnvironmentRequirements | null;
  /** Install commands of Windows and Linux, `null` until the deployment configures their base URL. */
  readonly installCommands?: PracticalEnvironmentInstallCommands | null;
  /** Commands that open the app without a pairing code. Absent on a backend that predates them. */
  readonly openCommands?: PracticalEnvironmentOpenCommands | null;
  /** Readiness of the Java, Node and C# toolchains. Absent on a backend that predates it. */
  readonly toolchains?: PracticalEnvironmentToolchains | null;
}

/**
 * Endpoint of the practical environment. It is public like the launch scripts: the image is not a
 * secret (every pairing answer carries it) and the web reads it without an attempt.
 * @returns the assessment environment endpoint
 */
export const practicalEnvironmentEndpoint = (): string =>
  `${PRACTICAL_CHALLENGE_API_PATH}/public/assessment/environment`;

/**
 * Reads the practical environment of the platform once per language. It is asked the first time the
 * course offers the download, never on every screen: the image only changes when the team publishes
 * a new desktop build, and the install commands follow the active language, so switching it reads
 * the environment again. A read that fails stays quiet (the screen explains it inline) and
 * `reload()` retries it.
 */
@Injectable({ providedIn: 'root' })
export class PracticalEnvironmentService {
  private readonly httpService = inject(HttpGenericService);
  private readonly i18n = inject(I18nPort);
  private readonly quiet = (): HttpContext => new HttpContext().set(SKIP_ERROR_TOAST, true);

  /** Practical environment as the backend describes it. */
  readonly environment = this.httpService.resource<PracticalEnvironment>(() => ({
    url: practicalEnvironmentEndpoint(),
    params: { lang: this.i18n.lang() },
    context: this.quiet(),
  }));

  /** Reads the environment again, used by the retry action. */
  reload(): void {
    this.environment.reload();
  }
}
