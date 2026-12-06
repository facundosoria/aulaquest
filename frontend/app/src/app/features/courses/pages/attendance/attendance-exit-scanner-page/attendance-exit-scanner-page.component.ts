import { DOCUMENT } from '@angular/common';
import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  OnInit,
  computed,
  inject,
  signal,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';

import {
  GenericAvatar,
  GenericButton,
  GenericCallout,
  GenericCard,
  GenericSkeleton,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../../core/i18n';
import { attendanceErrorMessage } from '../../../data-access/attendance/attendance-errors';
import {
  AttendanceExitPassOwner,
  AttendanceExitScannerSession,
  readScannedPass,
  readScannerFragment,
} from '../../../data-access/attendance/attendance-exit.models';
import { AttendanceExitService } from '../../../data-access/attendance/attendance-exit.service';
import { errorCode } from '../../../data-access/http-error.utils';
import {
  AttendanceQrReaderComponent,
  QrReaderFailure,
  qrReaderSupported,
} from '../../../ui/attendance/attendance-qr-reader/attendance-qr-reader.component';

/** Where the phone is in the scan of one pass. */
export type ScannerState =
  'loading' | 'notEnabled' | 'ready' | 'owner' | 'redeeming' | 'registered' | 'error';

/**
 * Phone that scans exit passes at the door. It is enabled by the professor (with the code shown on
 * their own screen, or from the app on their own phone) and keeps working without a session, so an
 * assistant can use it. Each pass shows the name, student number and photo of its owner, and the
 * student is set present only when the person scanning confirms.
 */
@Component({
  selector: 'app-attendance-exit-scanner-page',
  standalone: true,
  imports: [
    GenericAvatar,
    GenericButton,
    GenericCallout,
    GenericCard,
    GenericSkeleton,
    AttendanceQrReaderComponent,
    TPipe,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <main class="page">
      <generic-card padding="md">
        <h1>{{ 'courses.attendance.scanner.title' | t }}</h1>
        @if (session(); as current) {
          <p class="phone-line">
            {{
              'courses.attendance.scanner.phoneLine'
                | t: { number: current.number, classLine: classLine() }
            }}
          </p>
        }
        <div aria-live="polite">
          @switch (state()) {
            @case ('loading') {
              <generic-skeleton variant="text" [lines]="2" />
            }
            @case ('notEnabled') {
              <generic-callout
                tone="warning"
                [title]="'courses.attendance.scanner.notEnabledTitle' | t"
              >
                <p>{{ 'courses.attendance.scanner.notEnabledBody' | t }}</p>
              </generic-callout>
            }
            @case ('ready') {
              @if (session()?.classStatus === 'CLOSED') {
                <generic-callout
                  tone="warning"
                  [title]="'courses.attendance.scanner.closedTitle' | t"
                >
                  <p>{{ 'courses.attendance.scanner.closedBody' | t }}</p>
                </generic-callout>
              } @else {
                <!-- Also without the in-app camera: a pass of another class opened from the camera of the phone. -->
                @if (notice()) {
                  <generic-callout tone="warning">
                    <p>{{ notice() }}</p>
                  </generic-callout>
                }
                @if (cameraSupported) {
                  <app-attendance-qr-reader
                    [active]="cameraOn()"
                    [label]="'courses.attendance.scanner.cameraHint' | t"
                    (scanned)="onScanned($event)"
                    (failed)="onCameraFailed($event)"
                  />
                  <p class="hint">{{ 'courses.attendance.scanner.cameraHint' | t }}</p>
                  <generic-button
                    [variant]="cameraOn() ? 'secondary' : 'primary'"
                    [block]="true"
                    (click)="toggleCamera()"
                  >
                    {{
                      (cameraOn()
                        ? 'courses.attendance.scanner.stopCamera'
                        : 'courses.attendance.scanner.startCamera'
                      ) | t
                    }}
                  </generic-button>
                } @else {
                  <generic-callout tone="info">
                    <p>{{ 'courses.attendance.scanner.unsupported' | t }}</p>
                  </generic-callout>
                }
              }
            }
            @case ('registered') {
              <generic-callout
                tone="success"
                [title]="'courses.attendance.scanner.registered' | t: { name: ownerName() }"
              />
              <generic-button variant="primary" size="lg" [block]="true" (click)="next()">
                {{ 'courses.attendance.scanner.next' | t }}
              </generic-button>
            }
            @case ('error') {
              <generic-callout tone="danger" [title]="'courses.attendance.scanner.errorTitle' | t">
                <p>{{ errorMessage() }}</p>
              </generic-callout>
              @if (session()) {
                <generic-button variant="secondary" [block]="true" (click)="next()">
                  {{ 'courses.attendance.scanner.next' | t }}
                </generic-button>
              }
            }
          }
          @if (state() === 'owner' || state() === 'redeeming') {
            @if (owner(); as current) {
              <div class="student">
                <generic-avatar
                  size="2xl"
                  [src]="current.avatarUrl ?? undefined"
                  [name]="ownerName()"
                />
                <p class="student-name">{{ ownerName() }}</p>
                @if (current.studentNumber) {
                  <p class="student-number">
                    {{
                      'courses.attendance.scanner.studentNumber'
                        | t: { number: current.studentNumber }
                    }}
                  </p>
                }
                <p class="hint">{{ 'courses.attendance.scanner.checkPerson' | t }}</p>
                <generic-button
                  variant="primary"
                  size="lg"
                  [block]="true"
                  [disabled]="state() === 'redeeming'"
                  (click)="redeem()"
                >
                  {{
                    (state() === 'redeeming'
                      ? 'courses.attendance.scanner.redeeming'
                      : 'courses.attendance.scanner.redeem'
                    ) | t
                  }}
                </generic-button>
                <generic-button
                  variant="secondary"
                  [block]="true"
                  [disabled]="state() === 'redeeming'"
                  (click)="next()"
                >
                  {{ 'courses.attendance.scanner.cancel' | t }}
                </generic-button>
              </div>
            }
          }
        </div>
      </generic-card>
    </main>
  `,
  styles: `
    :host {
      display: block;
      min-height: 100dvh;
      background: var(--bg-app);
    }

    .page {
      display: flex;
      flex-direction: column;
      justify-content: center;
      max-width: 28rem;
      min-height: 100dvh;
      margin-inline: auto;
      padding: 1rem;
    }

    h1 {
      margin: 0 0 0.5rem;
      font-size: var(--fs-h3);
      color: var(--text-primary);
    }

    p {
      margin: 0;
      color: var(--text-primary);
    }

    .phone-line,
    .hint {
      margin: 0 0 1rem;
      color: var(--text-secondary);
    }

    .hint {
      margin: 0.5rem 0;
    }

    .student {
      display: flex;
      flex-direction: column;
      align-items: center;
      gap: 0.5rem;
      text-align: center;
    }

    .student-name {
      font-size: var(--fs-h3);
      font-weight: 600;
      overflow-wrap: anywhere;
    }

    .student-number {
      color: var(--text-secondary);
    }
  `,
})
export class AttendanceExitScannerPageComponent implements OnInit {
  private readonly service = inject(AttendanceExitService);
  private readonly i18n = inject(I18nPort);
  private readonly document = inject(DOCUMENT);
  private readonly destroyRef = inject(DestroyRef);

  protected readonly cameraSupported = qrReaderSupported(this.document.defaultView);
  protected readonly state = signal<ScannerState>('loading');
  protected readonly session = signal<AttendanceExitScannerSession | undefined>(undefined);
  protected readonly owner = signal<AttendanceExitPassOwner | undefined>(undefined);
  protected readonly cameraOn = signal(false);
  protected readonly notice = signal('');
  protected readonly errorMessage = signal('');
  /** Pass on screen, kept in memory only until it is redeemed or dismissed. */
  private currentPass: string | null = null;

  protected readonly classLine = computed(() => {
    const current = this.session();
    if (!current) return '';
    return current.label ? `${current.classDate} · ${current.label}` : current.classDate;
  });

  /** Name of the owner of the pass; a blank name reads as unknown, not as an empty title. */
  protected readonly ownerName = computed(() => {
    const name = this.owner()?.fullName?.trim();
    if (name) return name;
    return this.i18n.t('courses.attendance.scanner.unknownStudent');
  });

  ngOnInit(): void {
    this.start();
  }

  protected toggleCamera(): void {
    this.notice.set('');
    this.cameraOn.update(on => !on);
  }

  /** A code that is not a pass of this class leaves a notice and the camera keeps reading. */
  protected onScanned(text: string): void {
    const scanned = readScannedPass(text);
    if (!scanned) {
      this.notice.set(this.i18n.t('courses.attendance.scanner.notAPass'));
      return;
    }
    if (!this.isThisClass(scanned.classId)) {
      this.notice.set(this.i18n.t('courses.attendance.scanner.otherClass'));
      return;
    }
    this.cameraOn.set(false);
    this.notice.set('');
    this.lookUp(scanned.pass);
  }

  protected onCameraFailed(failure: QrReaderFailure): void {
    this.cameraOn.set(false);
    this.notice.set(
      this.i18n.t(
        failure === 'denied'
          ? 'courses.attendance.scanner.cameraDenied'
          : 'courses.attendance.scanner.unsupported',
      ),
    );
  }

  protected redeem(): void {
    const pass = this.currentPass;
    if (!pass || this.state() !== 'owner') return;
    this.state.set('redeeming');
    this.service
      .redeem(pass)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: owner => {
          this.owner.set(owner);
          this.currentPass = null;
          this.state.set('registered');
        },
        error: (error: unknown) => this.fail(error),
      });
  }

  /** Back to the camera for the next student, with the class read again in case it closed. */
  protected next(): void {
    this.owner.set(undefined);
    this.currentPass = null;
    this.errorMessage.set('');
    this.notice.set('');
    this.state.set('ready');
    this.cameraOn.set(this.cameraSupported);
    this.service
      .currentScanner()
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: session => this.session.set(session),
        error: (error: unknown) => this.fail(error),
      });
  }

  /** Reads the fragment, wipes it from the address bar, then enables the phone or opens the pass. */
  private start(): void {
    const hash = this.document.location.hash;
    if (hash) {
      const { pathname, search } = this.document.location;
      this.document.defaultView?.history.replaceState(null, '', `${pathname}${search}`);
    }
    const fragment = readScannerFragment(hash);
    if (fragment?.kind === 'pairing') {
      this.service
        .pairScanner(fragment.classId, fragment.code)
        .pipe(takeUntilDestroyed(this.destroyRef))
        .subscribe({
          next: session => this.ready(session),
          error: (error: unknown) => this.fail(error),
        });
      return;
    }
    this.service
      .currentScanner()
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: session => {
          this.ready(session);
          if (fragment?.kind !== 'pass') return;
          if (this.isThisClass(fragment.classId)) this.lookUp(fragment.pass);
          else this.notice.set(this.i18n.t('courses.attendance.scanner.otherClass'));
        },
        error: (error: unknown) => {
          if (errorCode(error) === 'SCANNER_NOT_ENABLED') this.state.set('notEnabled');
          else this.fail(error);
        },
      });
  }

  /** The pass says its class; a pass of another class is not even looked up. */
  private isThisClass(classId: string): boolean {
    const current = this.session();
    return !current || current.classId === classId;
  }

  private ready(session: AttendanceExitScannerSession): void {
    this.session.set(session);
    this.state.set('ready');
  }

  private lookUp(pass: string): void {
    this.state.set('loading');
    this.service
      .passOwner(pass)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: owner => {
          this.owner.set(owner);
          if (owner.registered) {
            this.state.set('registered');
            return;
          }
          this.currentPass = pass;
          this.state.set('owner');
        },
        error: (error: unknown) => this.fail(error),
      });
  }

  private fail(error: unknown): void {
    const code = errorCode(error);
    if (code === 'SCANNER_NOT_ENABLED') {
      this.session.set(undefined);
      this.state.set('notEnabled');
      return;
    }
    if (code === 'CLASS_CLOSED') {
      // The class closed after the phone opened: the screen says so instead of offering the camera.
      this.session.update(current => (current ? { ...current, classStatus: 'CLOSED' } : current));
    }
    const own = `courses.attendance.scanner.errors.${code}`;
    this.errorMessage.set(
      code && this.i18n.has(own) ? this.i18n.t(own) : attendanceErrorMessage(error, this.i18n),
    );
    this.state.set('error');
  }
}
