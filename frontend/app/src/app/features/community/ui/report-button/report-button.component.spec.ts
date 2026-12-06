import { ComponentFixture, TestBed } from '@angular/core/testing';

import { NEVER, of, throwError } from 'rxjs';

import { vi } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { ApiError, type ProblemDetails } from '../../../../core/models/problem-details.model';
import { ToastService } from '../../../../core/services/toast.service';
import { CommunityService } from '../../data-access/community.service';
import { ReportButtonComponent } from './report-button.component';

/** Problem the backend answers, as the shared error model carries it. */
function problem(slug: string, status: number): ApiError {
  const body: ProblemDetails = {
    type: `https://tpi/errors/${slug}`,
    title: slug,
    status,
    detail: slug,
    instance: '/api/community/reports',
    requestId: 'req-1',
  };
  return new ApiError(body, slug as never);
}

describe('ReportButtonComponent', () => {
  let fixture: ComponentFixture<ReportButtonComponent>;
  let host: HTMLElement;
  let toasts: ToastService;
  let reported: number;
  let createReport: ReturnType<typeof vi.fn>;

  beforeEach(async () => {
    createReport = vi.fn(() => of({ id: 'report-1' }));

    await TestBed.configureTestingModule({
      imports: [ReportButtonComponent],
      providers: [provideSpanishI18n(), { provide: CommunityService, useValue: { createReport } }],
    }).compileComponents();

    fixture = TestBed.createComponent(ReportButtonComponent);
    fixture.componentRef.setInput('cohortId', 'cohort-1');
    fixture.componentRef.setInput('targetType', 'COMMENT');
    fixture.componentRef.setInput('targetId', 'comment-9');
    fixture.componentRef.setInput('author', 'Ana');
    fixture.detectChanges();
    host = fixture.nativeElement as HTMLElement;

    toasts = TestBed.inject(ToastService);
    reported = 0;
    fixture.componentInstance.reported.subscribe(() => reported++);
  });

  function reportTrigger(): HTMLButtonElement {
    const button = host.querySelector<HTMLButtonElement>('button[aria-label="Reportar"]');
    if (!button) throw new Error('Report trigger not rendered');
    return button;
  }

  function dialog(): HTMLElement | null {
    return host.querySelector('app-community-report-modal');
  }

  function openDialog(): void {
    reportTrigger().click();
    fixture.detectChanges();
  }

  function pickReason(value: string): void {
    host
      .querySelector<HTMLInputElement>(
        `app-community-report-modal generic-radio-group input[type="radio"][value="${value}"]`,
      )
      ?.click();
    fixture.detectChanges();
  }

  function submit(): void {
    const button = Array.from(
      host.querySelectorAll<HTMLButtonElement>('app-community-report-modal button'),
    ).find(candidate => candidate.textContent?.trim() === 'Enviar');
    if (!button) throw new Error('Submit button not rendered');
    button.click();
    fixture.detectChanges();
  }

  function modal(): HTMLElement | null {
    return dialog()?.querySelector('generic-modal') ?? null;
  }

  it('shows the report action as an icon button, never as a bare link', () => {
    expect(reportTrigger()).not.toBeNull();
    expect(host.querySelector('a')).toBeNull();
  });

  it('opens the dialog without reporting anything yet', () => {
    openDialog();

    expect(modal()?.querySelector('[role="dialog"]')).not.toBeNull();
    expect(createReport).not.toHaveBeenCalled();
  });

  it('files one report when the send button is clicked twice before the answer', () => {
    createReport.mockReturnValue(NEVER);
    openDialog();
    pickReason('SPAM');
    const send = Array.from(
      host.querySelectorAll<HTMLButtonElement>('app-community-report-modal button'),
    ).find(candidate => candidate.textContent?.trim() === 'Enviar');

    send?.click();
    send?.click();

    expect(createReport).toHaveBeenCalledTimes(1);
  });

  it('files the report of the target it was pointed at and confirms with a toast', () => {
    openDialog();
    pickReason('SPAM');
    submit();

    expect(createReport).toHaveBeenCalledWith('cohort-1', {
      targetType: 'COMMENT',
      targetId: 'comment-9',
      reason: 'SPAM',
      description: null,
    });
    expect(modal()?.querySelector('[role="dialog"]')).toBeNull();
    expect(reported).toBe(1);
    expect(toasts.toasts().some(toast => toast.message.includes('Gracias, lo revisaremos'))).toBe(
      true,
    );
  });

  it('turns the 409 of an already filed report into the duplicate warning, not an error', () => {
    createReport.mockReturnValue(throwError(() => problem('conflict', 409)));
    openDialog();
    pickReason('OFFENSIVE');
    submit();

    expect(modal()?.textContent).toContain('Ya reportaste este contenido');
    expect(modal()?.querySelector('generic-callout[tone="warning"]')).not.toBeNull();
    expect(reported).toBe(0);
  });

  it('shows any other failure inline and keeps the dialog open to retry', () => {
    createReport.mockReturnValue(throwError(() => problem('community-read-only', 409)));
    openDialog();
    pickReason('SPAM');
    submit();

    expect(modal()?.textContent).toContain('La comunidad está archivada');
    expect(modal()?.querySelector('generic-callout[tone="danger"]')).not.toBeNull();
    expect(reported).toBe(0);
  });

  it('clears a previous failure when the dialog is reopened', () => {
    createReport.mockReturnValue(throwError(() => problem('community-read-only', 409)));
    openDialog();
    pickReason('SPAM');
    submit();

    const cancel = Array.from(
      host.querySelectorAll<HTMLButtonElement>('app-community-report-modal button'),
    ).find(candidate => candidate.textContent?.trim() === 'Cancelar');
    if (!cancel) throw new Error('Cancel button not rendered');
    cancel.click();
    fixture.detectChanges();

    openDialog();

    expect(modal()?.querySelector('generic-callout[tone="danger"]')).toBeNull();
  });

  it('returns the focus to the report button when Escape closes the dialog', async () => {
    // Focus only moves in an element that is part of the document.
    document.body.appendChild(host);
    const trigger = reportTrigger();
    trigger.focus();
    openDialog();
    await fixture.whenStable();
    expect(dialog()?.contains(document.activeElement)).toBe(true);

    document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape' }));
    fixture.detectChanges();
    await fixture.whenStable();

    expect(document.activeElement).toBe(trigger);
    host.remove();
  });

  describe('opened from the host (hidden trigger)', () => {
    let dialogClosed: number;

    beforeEach(() => {
      fixture.componentRef.setInput('hideTrigger', true);
      fixture.detectChanges();
      dialogClosed = 0;
      fixture.componentInstance.dialogClosed.subscribe(() => dialogClosed++);
    });

    it('renders no icon button of its own', () => {
      expect(host.querySelector('button[aria-label="Reportar"]')).toBeNull();
    });

    it('opens the dialog for the target when the host asks for it', () => {
      fixture.componentInstance.openDialog();
      fixture.detectChanges();

      expect(modal()?.querySelector('[role="dialog"]')).not.toBeNull();
      expect(modal()?.textContent).toContain('Comentario de Ana');
    });

    it('says when the dialog closes, by cancelling or by filing the report', () => {
      fixture.componentInstance.openDialog();
      fixture.detectChanges();
      Array.from(host.querySelectorAll<HTMLButtonElement>('app-community-report-modal button'))
        .find(candidate => candidate.textContent?.trim() === 'Cancelar')
        ?.click();
      fixture.detectChanges();
      expect(dialogClosed).toBe(1);

      fixture.componentInstance.openDialog();
      fixture.detectChanges();
      pickReason('SPAM');
      submit();
      expect(dialogClosed).toBe(2);
    });
  });
});
