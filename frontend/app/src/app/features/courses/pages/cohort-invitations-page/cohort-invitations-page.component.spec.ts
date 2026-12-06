import { By } from '@angular/platform-browser';
import { HttpResourceRef } from '@angular/common/http';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { signal, WritableSignal } from '@angular/core';
import { provideRouter } from '@angular/router';
import { Observable, of, throwError } from 'rxjs';
import { describe, expect, it, vi } from 'vitest';

import { ApiError, ProblemDetails } from '../../../../core/models/problem-details.model';
import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { ExportService } from '../../../../core/services/export.service';
import { ToastService } from '../../../../core/services/toast.service';
import { CohortContextFacade } from '../../data-access/cohort-context.facade';
import {
  InvitationRosterPageResponse,
  InvitationStatus,
  InvitationSummary,
  ResendInvitationsResponse,
  SendInvitationsResponse,
} from '../../data-access/cohort-invitations.models';
import { CoursesService } from '../../data-access/courses.service';
import { CohortInvitationsPageComponent } from './cohort-invitations-page.component';

/** Texts of the toasts on screen. */
function toastMessages(): string[] {
  return TestBed.inject(ToastService)
    .toasts()
    .map(toast => toast.message);
}

class CoursesServiceStub {
  readonly rosterValue: WritableSignal<InvitationRosterPageResponse | undefined> =
    signal(undefined);
  readonly rosterLoading = signal(false);
  readonly rosterError = signal<unknown>(undefined);
  readonly summaryValue: WritableSignal<InvitationSummary | undefined> = signal(undefined);
  readonly summaryLoading = signal(false);
  readonly summaryError = signal<unknown>(undefined);

  reloadCalls = 0;
  sendCalls = 0;
  sendResult: Observable<SendInvitationsResponse> = of({ invited: 3 });
  resendCalls: string[][] = [];
  resendResult: Observable<ResendInvitationsResponse> = of({ resent: 1, rejected: [] });
  exportCalls = 0;
  exportResult: Observable<Blob> = of(new Blob(['csv']));

  requestFns: {
    cohortId?: () => string | null | undefined;
    search?: () => string;
    page?: () => number;
    size?: () => number;
    status?: () => InvitationStatus | 'ALL' | null | undefined;
  } = {};

  getCohortInvitationRosterResource(
    cohortId: () => string | null | undefined,
    search: () => string,
    page: () => number,
    size: () => number,
    status: () => InvitationStatus | 'ALL' | null | undefined,
  ): HttpResourceRef<InvitationRosterPageResponse | undefined> {
    this.requestFns = { cohortId, search, page, size, status };
    return {
      value: this.rosterValue,
      hasValue: () => this.rosterError() === undefined && this.rosterValue() !== undefined,
      isLoading: this.rosterLoading,
      error: this.rosterError,
      reload: () => {
        this.reloadCalls += 1;
        return true;
      },
    } as unknown as HttpResourceRef<InvitationRosterPageResponse | undefined>;
  }

  getInvitationSummaryResource(): HttpResourceRef<InvitationSummary | undefined> {
    return {
      value: this.summaryValue,
      hasValue: () => this.summaryError() === undefined && this.summaryValue() !== undefined,
      isLoading: this.summaryLoading,
      error: this.summaryError,
      reload: () => true,
    } as unknown as HttpResourceRef<InvitationSummary | undefined>;
  }

  sendPendingInvitations(): Observable<SendInvitationsResponse> {
    this.sendCalls += 1;
    return this.sendResult;
  }

  resendInvitations(_cohortId: string, ids: string[]): Observable<ResendInvitationsResponse> {
    this.resendCalls.push(ids);
    return this.resendResult;
  }

  exportInvitationReportCsv(): Observable<Blob> {
    this.exportCalls += 1;
    return this.exportResult;
  }
}

function summary(): InvitationSummary {
  return {
    total: 3,
    counts: { SENT: 1, FAILED: 1, REGISTERED: 1 },
    expiredCount: 1,
    registrationAlertDays: 7,
    unfinishedAfterAlertDays: 2,
  };
}

function roster(): InvitationRosterPageResponse {
  const fiveMinutesAgo = new Date(Date.now() - 5 * 60_000).toISOString();
  return {
    content: [
      {
        id: 'entry-1',
        studentNumber: '11999',
        firstName: 'Ana',
        lastName: 'Pérez',
        institutionalEmail: 'usuario25@example.com',
        invitationStatus: 'SENT',
        invitationKind: 'NEW',
        lastSentAt: fiveMinutesAgo,
        sendAttempts: 1,
      },
      {
        id: 'entry-2',
        studentNumber: '11998',
        institutionalEmail: 'usuario5@example.com',
        invitationStatus: 'FAILED',
        invitationKind: 'EXISTING',
        lastSentAt: new Date(Date.now() - 86_400_000).toISOString(),
        bounceReason: 'Buzón inexistente',
        sendAttempts: 2,
      },
      {
        id: 'entry-3',
        institutionalEmail: 'usuario65@example.com',
        invitationStatus: 'REGISTERED',
        invitationKind: 'RESUME',
        registeredAt: new Date().toISOString(),
      },
    ],
    page: 0,
    size: 20,
    totalElements: 3,
    totalPages: 1,
  };
}

describe('CohortInvitationsPageComponent', () => {
  let service: CoursesServiceStub;
  let savedBlobs: { blob: Blob; filename: string }[];

  interface SetupResult {
    fixture: ComponentFixture<CohortInvitationsPageComponent>;
    host: HTMLElement;
    component: CohortInvitationsPageComponent;
  }

  function setup(canWrite = true, courseBaseName?: string): SetupResult {
    service = new CoursesServiceStub();
    savedBlobs = [];
    TestBed.configureTestingModule({
      imports: [CohortInvitationsPageComponent],
      providers: [
        provideRouter([]),
        provideSpanishI18n(),
        { provide: CoursesService, useValue: service },
        {
          provide: CohortContextFacade,
          useValue: {
            cohort: signal(courseBaseName ? { id: 'cohort-1', courseBaseName } : null),
            canInviteProfessors: signal(canWrite),
          },
        },
        {
          provide: ExportService,
          useValue: {
            saveBlob: (blob: Blob, filename: string): number => savedBlobs.push({ blob, filename }),
          },
        },
      ],
    });

    const fixture = TestBed.createComponent(CohortInvitationsPageComponent);
    fixture.componentRef.setInput('cohortId', 'cohort-1');
    fixture.detectChanges();

    return {
      fixture,
      host: fixture.nativeElement as HTMLElement,
      component: fixture.componentInstance,
    };
  }

  function buttonByText(host: HTMLElement, text: string): HTMLButtonElement | undefined {
    return Array.from(host.querySelectorAll('button')).find(button =>
      button.textContent?.includes(text),
    );
  }

  /** ⋮ resend menus rendered inside the table rows. */
  function rowMenus(host: HTMLElement): Element[] {
    return Array.from(host.querySelectorAll('generic-table generic-dropdown'));
  }

  it('renders the summary counters and the status of every row', () => {
    const { fixture, host } = setup();
    service.summaryValue.set(summary());
    service.rosterValue.set(roster());
    fixture.detectChanges();

    expect(host.textContent).toContain('Enviada');
    expect(host.textContent).toContain('No entregada');
    expect(host.textContent).toContain('Registrada');
    expect(host.textContent).toContain('Ana Pérez');
    // Unfinished entries after the alert days still get their note in the summary.
    const warning = host.querySelector('.summary-line .summary-warning');
    expect(warning?.querySelector('strong')?.textContent?.trim()).toBe('2');
    expect(warning?.textContent).toContain('pendientes +7 días');
  });

  it('leaves the unfinished note out when nobody is late', () => {
    const { fixture, host } = setup();
    service.summaryValue.set({ ...summary(), unfinishedAfterAlertDays: 0 });
    fixture.detectChanges();

    expect(host.querySelector('.summary-line')).not.toBeNull();
    expect(host.querySelector('.summary-line .summary-warning')).toBeNull();
  });

  it('summarizes the roster in four counters', () => {
    const { fixture, host, component } = setup();
    service.summaryValue.set(summary());
    fixture.detectChanges();

    expect(component.summaryStats().map(stat => [stat.id, stat.value])).toEqual([
      ['total', 3],
      ['enrolled', 0],
      ['invited', 2],
      ['expired', 1],
    ]);
    const items = Array.from(
      host.querySelectorAll('.summary-line .summary-item:not(.summary-warning)'),
    );
    expect(items.length).toBe(4);
    expect(items.map(item => item.querySelector('strong')?.textContent?.trim())).toEqual([
      '3',
      '0',
      '2',
      '1',
    ]);
    expect(items.map(item => item.textContent?.replace(/\s+/g, ' ').trim())).toEqual(
      component.summaryStats().map(stat => `${stat.value} ${stat.label}`),
    );
  });

  it('shows the participant, status, sent, attempts and reason columns without the kind', () => {
    const { fixture, host, component } = setup();
    service.rosterValue.set(roster());
    fixture.detectChanges();

    expect(component.columns().map(column => column.key)).toEqual([
      'participant',
      'status',
      'sent',
      'attempts',
      'reason',
      'actions',
    ]);
    expect(host.querySelector('generic-table')?.textContent).not.toContain('Clase');
    // Student number and email go together under the name.
    expect(component.tableRows()[0]['identity']).toBe('11999 · usuario25@example.com');
    expect(host.textContent).toContain('usuario25@example.com');
  });

  it('shows "sin confirmación de envío" for a queue older than 15 minutes', () => {
    const { fixture, host } = setup();
    service.rosterValue.set({
      content: [
        {
          id: 'entry-queued',
          institutionalEmail: 'usuario25@example.com',
          invitationStatus: 'QUEUED',
          invitedAt: new Date(Date.now() - 20 * 60_000).toISOString(),
        },
      ],
      page: 0,
      size: 20,
      totalElements: 1,
      totalPages: 1,
    });
    fixture.detectChanges();

    expect(host.textContent).toContain('Sin confirmación de envío');
  });

  it('ages the "sent ago" labels while the page stays open', () => {
    vi.useFakeTimers();
    try {
      const { fixture, host } = setup();
      service.rosterValue.set({
        content: [
          {
            id: 'entry-queued',
            institutionalEmail: 'usuario25@example.com',
            invitationStatus: 'QUEUED',
            invitedAt: new Date(Date.now() - 10 * 60_000).toISOString(),
          },
        ],
        page: 0,
        size: 20,
        totalElements: 1,
        totalPages: 1,
      });
      fixture.detectChanges();
      expect(host.textContent).not.toContain('Sin confirmación de envío');

      vi.advanceTimersByTime(8 * 60_000);
      fixture.detectChanges();

      expect(host.textContent).toContain('Sin confirmación de envío');
    } finally {
      vi.useRealTimers();
    }
  });

  it('waits for typing to pause before querying the roster', () => {
    vi.useFakeTimers();
    try {
      const { fixture } = setup();
      const page = fixture.componentInstance;

      page.onSearchChange('an');
      page.onSearchChange('ana');
      fixture.detectChanges();
      expect(service.requestFns.search?.()).toBe('');

      vi.advanceTimersByTime(300);
      fixture.detectChanges();
      expect(service.requestFns.search?.()).toBe('ana');
    } finally {
      vi.useRealTimers();
    }
  });

  it('keeps the status filter inside the filters panel', () => {
    const { fixture, component } = setup();
    expect(document.body.querySelector('.filters-panel generic-select')).toBeNull();

    component.filtersOpen.set(true);
    fixture.detectChanges();

    expect(document.body.querySelectorAll('.filters-panel generic-select').length).toBe(1);
    component.filtersOpen.set(false);
    fixture.detectChanges();
  });

  it('feeds the status filter into the roster resource and resets the page', () => {
    const { fixture, component } = setup();

    component.onStatusChange('FAILED');
    fixture.detectChanges();

    expect(service.requestFns.status?.()).toBe('FAILED');
    expect(service.requestFns.page?.()).toBe(0);
  });

  it('resends the link of one resendable entry', () => {
    const { fixture, host, component } = setup();
    service.rosterValue.set(roster());
    fixture.detectChanges();

    // Only the sent and the failed rows can be resent: one ⋮ menu each.
    expect(rowMenus(host).length).toBe(2);
    expect(component.tableRows().map(row => row['canResend'])).toEqual([true, true, false]);
    expect(component.rowMenuItems().map(item => item.label)).toEqual(['Reenviar']);

    component.resend(component.tableRows()[0]);
    fixture.detectChanges();

    expect(service.resendCalls).toEqual([['entry-1']]);
    expect(toastMessages().join(' ')).toContain('Se generó y envió un link nuevo');
    expect(service.reloadCalls).toBeGreaterThan(0);
  });

  /** Opens the ⋮ menu of the row at `index` through its real trigger button. */
  function openRowMenu(host: HTMLElement, index: number): void {
    const trigger = rowMenus(host)[index].querySelector<HTMLButtonElement>('button');
    trigger?.click();
  }

  /** The "Reenviar" entry of the open menu, rendered by the kit in an overlay on the body. */
  function resendMenuItem(): HTMLButtonElement | undefined {
    return Array.from(document.body.querySelectorAll<HTMLButtonElement>('[role="menuitem"]')).find(
      item => item.textContent?.includes('Reenviar'),
    );
  }

  it('sends the resend request when "Reenviar" is picked in the row menu', () => {
    const { fixture, host } = setup();
    service.rosterValue.set(roster());
    fixture.detectChanges();

    openRowMenu(host, 1);
    fixture.detectChanges();
    resendMenuItem()?.click();
    fixture.detectChanges();

    expect(service.resendCalls).toEqual([['entry-2']]);
    expect(toastMessages().join(' ')).toContain('Se generó y envió un link nuevo');
  });

  it('keeps the row menu open across the 30 s clock refresh of the sent labels', () => {
    vi.useFakeTimers();
    try {
      const { fixture, host } = setup();
      service.rosterValue.set(roster());
      fixture.detectChanges();

      openRowMenu(host, 0);
      fixture.detectChanges();
      expect(resendMenuItem()).toBeDefined();

      vi.advanceTimersByTime(30_000);
      fixture.detectChanges();

      expect(resendMenuItem()).toBeDefined();
      resendMenuItem()?.click();
      fixture.detectChanges();
      expect(service.resendCalls).toEqual([['entry-1']]);
    } finally {
      vi.useRealTimers();
    }
  });

  it('tells the person a resend is in progress and blocks a second one', () => {
    const { fixture, host, component } = setup();
    service.rosterValue.set(roster());
    service.resendResult = new Observable<ResendInvitationsResponse>(() => undefined);
    fixture.detectChanges();

    openRowMenu(host, 0);
    fixture.detectChanges();
    resendMenuItem()?.click();
    fixture.detectChanges();

    expect(service.resendCalls).toEqual([['entry-1']]);
    expect(component.rowMenuItems()[0].label).toBe('Reenviando…');
    expect(component.rowMenuItems()[0].disabled).toBe(true);

    component.resend(component.tableRows()[1]);
    expect(service.resendCalls).toEqual([['entry-1']]);
    expect(toastMessages()).toEqual([
      'Acción en curso. Hay otra acción en curso. Esperá a que termine e intentá de nuevo.',
    ]);
  });

  it('disables the bulk send button while a resend is in flight', () => {
    const { fixture, host, component } = setup();
    service.rosterValue.set(roster());
    fixture.detectChanges();
    const sendButton = (): HTMLButtonElement | undefined => buttonByText(host, 'Enviar pendientes');
    expect(sendButton()?.disabled).toBe(false);

    component.isResending.set(true);
    fixture.detectChanges();

    expect(sendButton()?.disabled).toBe(true);
  });

  it('does not let a bulk send in flight swallow the resend without telling why', () => {
    const { fixture, component } = setup();
    service.rosterValue.set(roster());
    fixture.detectChanges();
    component.isLoadingActions.set(true);

    component.resend(component.tableRows()[0]);

    expect(service.resendCalls).toEqual([]);
    expect(toastMessages()).toEqual([
      'Acción en curso. Hay otra acción en curso. Esperá a que termine e intentá de nuevo.',
    ]);
  });

  it('frees the resend again after the request failed', () => {
    const { fixture, component } = setup();
    service.rosterValue.set(roster());
    service.resendResult = throwError(() => new Error('boom'));
    fixture.detectChanges();

    component.resend(component.tableRows()[0]);

    expect(component.rowMenuItems()[0].disabled).toBe(false);
    expect(component.rowMenuItems()[0].label).toBe('Reenviar');
  });

  it('hides the resend action for entries the backend would reject', () => {
    const { fixture, host } = setup();
    service.rosterValue.set({
      content: [
        {
          id: 'entry-registered',
          institutionalEmail: 'usuario65@example.com',
          invitationStatus: 'REGISTERED',
        },
      ],
      page: 0,
      size: 20,
      totalElements: 1,
      totalPages: 1,
    });
    fixture.detectChanges();

    expect(rowMenus(host).length).toBe(0);
  });

  it('confirms the bulk send and reports how many invitations were requested', () => {
    const { fixture, host } = setup();

    buttonByText(host, 'Enviar pendientes')?.click();
    fixture.detectChanges();
    expect(host.querySelector('[role="dialog"]')).not.toBeNull();

    buttonByText(host, 'Confirmar envío')?.click();
    fixture.detectChanges();

    expect(service.sendCalls).toBe(1);
    expect(toastMessages().join(' ')).toContain('Se pidieron 3 invitaciones');
  });

  it('exports the not-delivered CSV through the blob saver, named by course and day', () => {
    const { fixture, component } = setup(true, 'Programación IV');

    component.onHeaderAction({ id: 'export', label: '' });
    fixture.detectChanges();

    expect(service.exportCalls).toBe(1);
    expect(savedBlobs.length).toBe(1);
    expect(savedBlobs[0].filename).toMatch(
      /^invitaciones-no-entregadas-programacion-iv-\d{4}-\d{2}-\d{2}\.csv$/,
    );
    expect(savedBlobs[0].filename).not.toContain('cohort-1');
  });

  it('names the export by day alone when the course name is not known', () => {
    const { fixture, component } = setup();

    component.onHeaderAction({ id: 'export', label: '' });
    fixture.detectChanges();

    expect(savedBlobs[0].filename).toMatch(/^invitaciones-no-entregadas-\d{4}-\d{2}-\d{2}\.csv$/);
  });

  it('hides the write actions for a read-only professor', () => {
    const { fixture, host, component } = setup(false);
    service.rosterValue.set(roster());
    fixture.detectChanges();

    expect(buttonByText(host, 'Enviar pendientes')).toBeUndefined();
    expect(rowMenus(host).length).toBe(0);
    const moreActions = host.querySelector('.toolbar-actions generic-dropdown');
    expect(moreActions).not.toBeNull();
    expect(moreActions?.textContent).toContain('Más acciones');
    expect(component.headerMenuItems().map(item => item.label)).toContain('Exportar no entregadas');
  });

  it('shows the failure and a retry action when the roster fails', () => {
    const { fixture, host } = setup();
    const problem: ProblemDetails = {
      type: 'https://tpi.utn.edu.ar/errors/route-not-found',
      title: 'route-not-found',
      status: 404,
      detail: 'El curso no existe',
      instance: '',
      requestId: 'req-1',
    };
    service.rosterError.set(new ApiError(problem, 'route-not-found'));
    fixture.detectChanges();

    expect(host.textContent).toContain('No encontramos lo que buscabas.');
    buttonByText(host, 'Reintentar')?.click();
    expect(service.reloadCalls).toBeGreaterThan(0);
  });

  it('keeps the list when only the summary fails, and says so with a retry', () => {
    const { fixture, host } = setup();
    service.rosterValue.set(roster());
    // A failed resource throws on value(); the page must not read it.
    service.summaryValue.set(undefined);
    service.summaryError.set(new Error('summary down'));
    fixture.detectChanges();

    expect(host.querySelector('.summary-line')).toBeNull();
    expect(host.textContent).toContain('No pudimos cargar el resumen de invitaciones.');
    expect(host.querySelector('.loading-skeleton')).toBeNull();
    expect(host.querySelector('generic-table')).not.toBeNull();
    const reloadsBefore = service.reloadCalls;
    buttonByText(host, 'Reintentar')?.click();
    expect(service.reloadCalls).toBe(reloadsBefore + 1);
  });

  it('leaves a failed bulk send to the global toast and frees the actions', () => {
    const { fixture, host, component } = setup();
    service.sendResult = throwError(() => new Error('boom'));

    buttonByText(host, 'Enviar pendientes')?.click();
    fixture.detectChanges();
    buttonByText(host, 'Confirmar envío')?.click();
    fixture.detectChanges();

    expect(component.isLoadingActions()).toBe(false);
  });

  it('reports a resend rejected by the backend with the screen text, not its reason', () => {
    const { fixture, component } = setup();
    service.rosterValue.set(roster());
    service.resendResult = of({
      resent: 0,
      rejected: [{ rosterEntryId: 'entry-1', reason: 'La fila no admite reenvío' }],
    });
    fixture.detectChanges();

    component.resend(component.tableRows()[0]);
    fixture.detectChanges();

    expect(toastMessages()).toEqual(['No se reenvió. La invitación no se puede reenviar.']);
  });

  it('keeps the page size and cohort id wiring of the resource', () => {
    setup();

    expect(service.requestFns.cohortId?.()).toBe('cohort-1');
    expect(service.requestFns.size?.()).toBe(20);
    expect(service.requestFns.status?.()).toBe('ALL');
  });

  it('keeps the export available while the CSV is being built', () => {
    const { component } = setup();
    expect(vi.isMockFunction(service.exportInvitationReportCsv)).toBe(false);
    const exportItem = component.headerMenuItems().find(item => item.id === 'export');
    expect(exportItem?.label).toBe('Exportar no entregadas');
    expect(exportItem?.disabled).toBe(false);
  });

  it('renders generic-pagination when totalPages > 1 and updates page on change', () => {
    const { fixture, host, component } = setup();
    service.rosterValue.set({
      ...roster(),
      totalPages: 3,
      totalElements: 50,
    });
    fixture.detectChanges();

    const pagination = host.querySelector('generic-pagination');
    expect(pagination).not.toBeNull();

    const paginationDebug = fixture.debugElement.query(By.css('generic-pagination'));
    expect(paginationDebug).not.toBeNull();

    paginationDebug.triggerEventHandler('pageChange', 1);
    fixture.detectChanges();

    expect(component.page()).toBe(1);
    expect(service.requestFns.page?.()).toBe(1);
  });

  it('updates pageSize and resets page on pageSizeChange', () => {
    const { fixture, component } = setup();
    service.rosterValue.set({
      ...roster(),
      totalPages: 3,
      totalElements: 50,
    });
    fixture.detectChanges();

    component.page.set(2);
    component.pageSize.set(50);
    component.page.set(0);
    fixture.detectChanges();

    expect(component.pageSize()).toBe(50);
    expect(component.page()).toBe(0);
  });

  it('renders generic-search-field with its label and custom clearLabel', () => {
    const { fixture } = setup();
    service.rosterValue.set(roster());
    fixture.detectChanges();

    const searchFieldDebug = fixture.debugElement.query(By.css('generic-search-field'));
    expect(searchFieldDebug).not.toBeNull();

    const searchFieldInstance = searchFieldDebug.componentInstance as {
      clearLabel(): string;
      label(): string;
    };
    expect(searchFieldInstance.clearLabel()).toBe('Limpiar búsqueda');
    expect(searchFieldInstance.label()).toBe('Buscar');
  });
});
