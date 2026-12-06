import { DOCUMENT } from '@angular/common';
import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  OnInit,
  computed,
  inject,
  input,
  signal,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { Router } from '@angular/router';

import { EMPTY, catchError, exhaustMap, takeWhile, timer } from 'rxjs';

import {
  GenericAvatar,
  GenericButton,
  GenericCallout,
  GenericCard,
  GenericQrCode,
  GenericSkeleton,
} from '@2026-p4-fe/ui';

import { AuthService } from '../../../../../core/auth/auth.service';
import { organizationLoginTree } from '../../../../../core/organization/organization-route.util';
import { organizationSlugFromUrl } from '../../../../../core/organization/organization-slug.util';
import { I18nPort, TPipe } from '../../../../../core/i18n';
import { TokenStoreService } from '../../../../../core/services/token-store.service';
import { attendanceErrorMessage } from '../../../data-access/attendance/attendance-errors';
import {
  ATTENDANCE_EXIT_POLL_SECONDS,
  AttendanceExitPass,
  attendanceExitPassPath,
  exitPassScanUrl,
} from '../../../data-access/attendance/attendance-exit.models';
import { AttendanceExitService } from '../../../data-access/attendance/attendance-exit.service';
import { attendanceScanSlug } from '../attendance-scan-path';

/** Where the student is with their exit pass. */
export type ExitPassState = 'loading' | 'login' | 'pass' | 'registered' | 'error';

/**
 * Page a student opens from the code on the projector (or from a link): with their own session
 * they get a personal exit pass to show at the door. The pass registers nothing; the page keeps
 * asking until the professor or an assistant scans it.
 */
@Component({
  selector: 'app-attendance-exit-pass-page',
  standalone: true,
  imports: [
    GenericAvatar,
    GenericButton,
    GenericCallout,
    GenericCard,
    GenericQrCode,
    GenericSkeleton,
    TPipe,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <main class="page">
      <generic-card padding="md">
        <h1>{{ 'courses.attendance.exitPass.title' | t }}</h1>
        <div aria-live="polite">
          @switch (state()) {
            @case ('loading') {
              <generic-skeleton variant="text" [lines]="2" />
            }
            @case ('login') {
              <p>{{ 'courses.attendance.exitPass.loginBody' | t }}</p>
              <generic-button variant="primary" [block]="true" (click)="goToLogin()">
                {{ 'courses.attendance.exitPass.login' | t }}
              </generic-button>
            }
            @case ('pass') {
              <div class="pass">
                <p class="class-line">{{ classLine() }}</p>
                <div class="owner">
                  <generic-avatar size="lg" [src]="avatarUrl()" [name]="accountName()" />
                  <span class="name">{{ accountName() }}</span>
                </div>
                @if (passUrl(); as url) {
                  <div class="code">
                    <generic-qr-code
                      size="fill"
                      [value]="url"
                      [label]="'courses.attendance.exitPass.codeAlt' | t: { name: accountName() }"
                    />
                  </div>
                }
                <p>{{ 'courses.attendance.exitPass.body' | t }}</p>
                @if (pass()?.classStatus === 'CLOSED') {
                  <generic-callout tone="warning">
                    <p>{{ 'courses.attendance.exitPass.closedBody' | t }}</p>
                  </generic-callout>
                } @else {
                  <p class="keep-open">{{ 'courses.attendance.exitPass.keepOpen' | t }}</p>
                }
              </div>
            }
            @case ('registered') {
              <generic-callout
                tone="success"
                [title]="'courses.attendance.exitPass.registered' | t"
              >
                <p>{{ classLine() }}</p>
              </generic-callout>
            }
            @case ('error') {
              <generic-callout tone="danger" [title]="'courses.attendance.exitPass.errorTitle' | t">
                <p>{{ errorMessage() }}</p>
              </generic-callout>
              <generic-button variant="secondary" [block]="true" (click)="start()">
                {{ 'courses.common.retry' | t }}
              </generic-button>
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
      margin: 0 0 1rem;
      font-size: var(--fs-h3);
      color: var(--text-primary);
    }

    p {
      margin: 0;
      color: var(--text-primary);
    }

    .pass {
      display: flex;
      flex-direction: column;
      gap: 0.75rem;
      text-align: center;
    }

    .class-line,
    .name {
      font-weight: 600;
    }

    .owner {
      display: flex;
      align-items: center;
      justify-content: center;
      gap: 0.75rem;
      color: var(--text-primary);
    }

    .code {
      width: min(100%, 18rem);
      margin-inline: auto;
    }

    .keep-open {
      color: var(--text-secondary);
    }
  `,
})
export class AttendanceExitPassPageComponent implements OnInit {
  private readonly service = inject(AttendanceExitService);
  private readonly auth = inject(AuthService);
  private readonly tokenStore = inject(TokenStoreService);
  private readonly router = inject(Router);
  private readonly i18n = inject(I18nPort);
  private readonly document = inject(DOCUMENT);
  private readonly destroyRef = inject(DestroyRef);

  readonly classId = input<string>('');

  protected readonly state = signal<ExitPassState>('loading');
  protected readonly pass = signal<AttendanceExitPass | undefined>(undefined);
  protected readonly errorMessage = signal('');

  private readonly organizationSlug = computed(() =>
    attendanceScanSlug(
      organizationSlugFromUrl(this.router.url),
      this.tokenStore.organizationSlug(),
    ),
  );

  protected readonly accountName = computed(() => {
    const user = this.auth.currentUser();
    return user ? `${user.firstName} ${user.lastName}`.trim() || user.email : '';
  });

  protected readonly avatarUrl = computed(() => this.auth.currentUser()?.avatarUrl ?? undefined);

  protected readonly classLine = computed(() => {
    const current = this.pass();
    if (!current) return '';
    return current.label ? `${current.classDate} · ${current.label}` : current.classDate;
  });

  /** The QR opens the scanner page, so a phone camera outside the app lands on the same screen. */
  protected readonly passUrl = computed(() => {
    const current = this.pass();
    const slug = this.organizationSlug();
    if (!current || !slug) return '';
    return exitPassScanUrl(this.document.location.origin, slug, current.classId, current.pass);
  });

  ngOnInit(): void {
    this.start();
  }

  protected goToLogin(): void {
    const slug = this.organizationSlug();
    if (!slug) {
      this.showError(this.i18n.t('courses.attendance.exitPass.missingOrganization'));
      return;
    }
    void this.router.navigateByUrl(
      organizationLoginTree(this.router, attendanceExitPassPath(slug, this.classId()), slug),
    );
  }

  /** Gets the pass: the first call creates it, later calls return the same one. */
  protected start(): void {
    if (!this.tokenStore.isAuthenticated()) {
      this.state.set('login');
      return;
    }
    if (!this.organizationSlug()) {
      this.showError(this.i18n.t('courses.attendance.exitPass.missingOrganization'));
      return;
    }
    this.state.set('loading');
    this.service
      .issuePass(this.classId())
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: pass => this.show(pass),
        error: (error: unknown) => this.showError(attendanceErrorMessage(error, this.i18n)),
      });
  }

  private show(pass: AttendanceExitPass): void {
    this.pass.set(pass);
    if (pass.registered) {
      this.state.set('registered');
      return;
    }
    this.state.set('pass');
    if (pass.classStatus === 'OPEN') this.watch();
  }

  /** Asks again until the pass is scanned or the class closes; a failed poll waits for the next. */
  private watch(): void {
    const tick = ATTENDANCE_EXIT_POLL_SECONDS * 1000;
    timer(tick, tick)
      .pipe(
        exhaustMap(() => this.service.currentPass(this.classId()).pipe(catchError(() => EMPTY))),
        takeWhile(pass => !pass.registered && pass.classStatus === 'OPEN', true),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe(pass => {
        this.pass.set(pass);
        if (pass.registered) this.state.set('registered');
      });
  }

  private showError(message: string): void {
    this.errorMessage.set(message);
    this.state.set('error');
  }
}
