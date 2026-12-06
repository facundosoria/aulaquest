import { ComponentFixture, TestBed } from '@angular/core/testing';

import { provideSystemSettingsTesting } from '../../../../core/config/system-settings/system-settings.testing';
import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import type { ReportItem, ReportStatus } from '../../data-access/community.models';
import { ModerationTableComponent, type ModerationRowEvent } from './moderation-table.component';

/** One report as the backend answers it, with only the fields the table reads. */
function report(overrides: Partial<ReportItem> = {}): ReportItem {
  return {
    id: 'report-1',
    cohortId: 'cohort-1',
    targetType: 'POST',
    targetId: 'post-1',
    reason: 'SPAM',
    description: null,
    status: 'PENDING',
    reporterUserId: 'user-1',
    reporterDisplayName: 'Denunciante 1',
    reporterAvatarUrl: null,
    createdAt: '2026-10-19T14:05:00Z',
    reviewedByUserId: null,
    reviewedByDisplayName: null,
    reviewedAt: null,
    resolutionNotes: null,
    lastModifiedAt: null,
    targetAuthorUserId: 'user-2',
    targetAuthorDisplayName: 'Autor 2',
    targetAuthorAvatarUrl: null,
    targetExcerpt: 'texto reportado',
    targetPostId: 'post-1',
    targetHidden: false,
    ...overrides,
  };
}

describe('ModerationTableComponent', () => {
  let fixture: ComponentFixture<ModerationTableComponent>;
  let host: HTMLElement;
  let picked: ModerationRowEvent[];

  const show = (items: readonly ReportItem[], status: ReportStatus = 'PENDING'): void => {
    fixture.componentRef.setInput('items', items);
    fixture.componentRef.setInput('status', status);
    fixture.detectChanges();
  };

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [ModerationTableComponent],
      providers: [provideSpanishI18n(), provideSystemSettingsTesting()],
    }).compileComponents();

    fixture = TestBed.createComponent(ModerationTableComponent);
    fixture.componentRef.setInput('items', []);
    fixture.componentRef.setInput('status', 'PENDING');
    fixture.detectChanges();
    host = fixture.nativeElement as HTMLElement;

    picked = [];
    fixture.componentInstance.actionSelected.subscribe(event => picked.push(event));
  });

  function headers(): string[] {
    return Array.from(host.querySelectorAll('table.tpi-data thead th'), el =>
      (el.textContent ?? '').trim(),
    ).filter(text => text.length > 0 && text !== 'Detalle');
  }

  /** Cells of the reporter column, in row order. */
  function reporterCells(): HTMLElement[] {
    const all = Array.from(host.querySelectorAll('table.tpi-data thead th'), el =>
      (el.textContent ?? '').trim(),
    );
    const index = all.indexOf('Quién reportó');
    return Array.from(host.querySelectorAll<HTMLTableRowElement>('tbody tr')).map(
      row => Array.from(row.querySelectorAll('td'))[index],
    );
  }

  /** Menu of the row whose content cell holds the given excerpt. */
  function menuOf(excerpt: string): HTMLButtonElement {
    const row = Array.from(host.querySelectorAll('tbody tr')).find(candidate =>
      (candidate.textContent ?? '').includes(excerpt),
    );
    const trigger = row?.querySelector<HTMLButtonElement>('generic-dropdown button');
    if (!trigger) throw new Error(`Row menu of "${excerpt}" not rendered`);
    return trigger;
  }

  /** Menu entries of the last dropdown that was opened, read from the overlay. */
  function openMenu(excerpt: string): string[] {
    menuOf(excerpt).click();
    fixture.detectChanges();
    return Array.from(document.querySelectorAll('.tpi-action-dropdown-item'), el =>
      (el.textContent ?? '').trim(),
    );
  }

  function clickMenuItem(label: string): void {
    const item = Array.from(
      document.querySelectorAll<HTMLButtonElement>('.tpi-action-dropdown-item'),
    ).find(candidate => candidate.textContent?.trim() === label);
    if (!item) throw new Error(`Menu item "${label}" not rendered`);
    item.click();
    fixture.detectChanges();
  }

  /** Opens the detail row of the first row and returns it. */
  function openDetail(): HTMLElement | null {
    const toggle = host.querySelector<HTMLButtonElement>('tbody tr .row-toggle');
    if (!toggle) throw new Error('Row toggle not rendered');
    toggle.click();
    fixture.detectChanges();
    return host.querySelector('.tpi-table-detail-row');
  }

  it('names every column in the order the three tabs share: date and person first', () => {
    show([report()]);

    expect(headers()).toEqual(['Fecha', 'Quién reportó', 'Contenido', 'Motivo', 'Acciones']);
  });

  it('lets the moderator sort the data columns, not the actions', () => {
    show([report()]);

    const sortable = Array.from(host.querySelectorAll('table.tpi-data thead th'))
      .filter(th => th.querySelector('button') !== null)
      .map(th => th.textContent?.trim());
    expect(sortable).toEqual(['Fecha', 'Quién reportó', 'Contenido', 'Motivo']);
  });

  it('gives the table an accessible name that tells which tab is being read', () => {
    show([report({ status: 'RESOLVED' })], 'RESOLVED');

    expect(host.querySelector('table.tpi-data caption')?.textContent).toContain(
      'Reportes en estado Resuelto',
    );
  });

  it('shows the excerpt, its kind, the reason and the status of each report', () => {
    show([report({ reason: 'OFFENSIVE' })]);

    expect(host.textContent).toContain('texto reportado');
    expect(host.textContent).toContain('Pregunta');
    expect(host.textContent).toContain('Ofensivo');
  });

  it('names the kind of a reported comment', () => {
    show([report({ targetType: 'COMMENT', targetId: 'comment-1', targetPostId: 'post-1' })]);

    expect(host.textContent).toContain('Comentario');
  });

  it('paints the status badge with the tone of each status, green for resolved', () => {
    show(
      [
        report({
          id: 'report-1',
          status: 'RESOLVED',
          targetHidden: true,
          targetExcerpt: 'resuelto',
        }),
        report({ id: 'report-2', status: 'PENDING', targetExcerpt: 'pendiente' }),
        report({ id: 'report-3', status: 'DISMISSED', targetExcerpt: 'desestimado' }),
      ],
      'RESOLVED',
    );

    // Single expand: each toggle opens its own detail and closes the previous one.
    const classes = Array.from(
      host.querySelectorAll<HTMLButtonElement>('tbody tr .row-toggle'),
    ).map(toggle => {
      toggle.click();
      fixture.detectChanges();
      return host.querySelector('.tpi-table-detail-row .detail-facts .tpi-badge')?.className ?? '';
    });

    expect(classes.length).toBe(3);
    expect(classes[0]).toContain('tpi-badge-success');
    expect(classes[1]).toContain('tpi-badge-gold');
    expect(classes[2]).not.toContain('tpi-badge-success');
    expect(classes[2]).not.toContain('tpi-badge-gold');
  });

  it('dates each report with the pattern and zone the admin configured', () => {
    show([report({ createdAt: '2026-10-19T14:05:00Z' })]);

    // Default settings: dd/MM/yyyy HH:mm in Córdoba (UTC-3).
    expect(host.textContent).toContain('19/10/2026 11:05');
  });

  it('falls back to the honest placeholder when the wire carries no excerpt', () => {
    show([report({ targetExcerpt: null })]);

    expect(host.textContent).toContain('El contenido ya no está disponible');
  });

  it('shows who reported the content, with their picture', () => {
    show([report({ reporterAvatarUrl: 'https://example.test/reporter.png' })]);

    const cell = reporterCells()[0];
    expect(cell.textContent).toContain('Denunciante 1');
    expect(cell.querySelector('generic-avatar img')?.getAttribute('src')).toBe(
      'https://example.test/reporter.png',
    );
  });

  it('shows the placeholder and no picture when the wire carries no reporter name', () => {
    show([
      report({ reporterDisplayName: null, reporterAvatarUrl: 'https://example.test/reporter.png' }),
    ]);

    // No name is invented in its place, and the raw user id is never shown as one.
    const cell = reporterCells()[0];
    expect(cell.textContent?.trim()).toBe('—');
    expect(cell.querySelector('generic-avatar')).toBeNull();
  });

  it('offers hide and dismiss on a pending report, and view on every one', () => {
    show([report({ status: 'PENDING' })]);

    expect(openMenu('texto reportado')).toEqual(['Ver hilo', 'Ocultar', 'Rechazar']);
  });

  it('offers restore on a resolved report whose content is hidden, so a wrong hide can be undone', () => {
    show([report({ status: 'RESOLVED', targetHidden: true })], 'RESOLVED');

    expect(openMenu('texto reportado')).toEqual(['Ver hilo', 'Restaurar']);
  });

  it('offers to hide again, not to restore, once the content of a resolved report was restored', () => {
    show([report({ status: 'RESOLVED', targetHidden: false })], 'RESOLVED');

    expect(openMenu('texto reportado')).toEqual(['Ver hilo', 'Ocultar']);
  });

  it('marks a resolved report whose content was restored, so the row tells it apart', () => {
    show(
      [
        report({
          id: 'report-1',
          status: 'RESOLVED',
          targetHidden: false,
          targetExcerpt: 'vuelto',
        }),
        report({ id: 'report-2', status: 'RESOLVED', targetHidden: true, targetExcerpt: 'oculto' }),
      ],
      'RESOLVED',
    );

    const rows = Array.from(host.querySelectorAll('tbody tr'));
    expect(rows[0].textContent).toContain('Restaurado');
    expect(rows[1].textContent).not.toContain('Restaurado');
    expect(openDetail()?.querySelector('.detail-content-state')?.textContent).toContain(
      'Restaurado',
    );
  });

  it('offers to dismiss and to restore a pending report whose content another decision hid', () => {
    show([report({ status: 'PENDING', targetHidden: true })]);

    expect(host.querySelector('tbody tr')?.textContent).toContain('Oculto');
    expect(openMenu('texto reportado')).toEqual(['Ver hilo', 'Rechazar', 'Restaurar']);
  });

  it('offers neither hide nor restore when the content no longer exists', () => {
    show([report({ status: 'PENDING', targetHidden: null, targetExcerpt: null })]);

    expect(openDetail()?.querySelector('.detail-content-state')?.textContent).toContain(
      'Ya no existe',
    );
    expect(openMenu('El contenido ya no está disponible')).toEqual(['Ver hilo', 'Rechazar']);
  });

  it('offers hide on a dismissed report whose content is shown, and no dismiss', () => {
    show([report({ status: 'DISMISSED' })], 'DISMISSED');

    expect(openMenu('texto reportado')).toEqual(['Ver hilo', 'Ocultar']);
  });

  it('keeps only the thread action when the reader may not decide', () => {
    fixture.componentRef.setInput('canDecide', false);
    show([report({ status: 'PENDING' })]);

    expect(openMenu('texto reportado')).toEqual(['Ver hilo']);
  });

  it('reports the picked action together with the report it belongs to', () => {
    const item = report({ id: 'report-9', status: 'PENDING' });
    show([item]);

    openMenu('texto reportado');
    clickMenuItem('Ocultar');

    expect(picked).toEqual([{ action: 'hide', item }]);
  });

  it('reports the thread action without touching the tray', () => {
    show([report({ status: 'PENDING' })]);

    openMenu('texto reportado');
    clickMenuItem('Ver hilo');

    expect(picked.map(event => event.action)).toEqual(['view']);
  });

  it('shows a skeleton instead of the table while the first page is loading', () => {
    fixture.componentRef.setInput('loading', true);
    show([]);

    expect(host.querySelector('generic-skeleton')).not.toBeNull();
    expect(host.querySelector('[role="status"]')?.getAttribute('aria-label')).toBe(
      'Cargando los reportes del curso',
    );
    expect(host.querySelector('generic-table')).toBeNull();
  });

  it('keeps the rows already read on screen while the next page loads', () => {
    show([report()]);
    fixture.componentRef.setInput('loading', true);
    fixture.detectChanges();

    expect(host.querySelector('generic-table')).not.toBeNull();
    expect(host.querySelector('generic-skeleton')).toBeNull();
  });

  it('explains an empty tab with GenericEmptyState using the message of the status', () => {
    show([], 'DISMISSED');

    const empty = host.querySelector('generic-empty-state');
    expect(empty).not.toBeNull();
    expect(empty?.textContent).toContain('No hay reportes rechazados');
    expect(empty?.textContent).toContain('Los reportes que rechaces van a quedar listados acá.');
  });

  it('quotes the description of the report in the expandable row detail', () => {
    show([report({ description: 'insultos reiterados' })]);

    // With the toggle column on, a row opens from its own toggle, not from the row body.
    const toggle = host.querySelector<HTMLButtonElement>('tbody tr .row-toggle');
    if (!toggle) throw new Error('Row toggle not rendered');
    toggle.click();
    fixture.detectChanges();

    const detail = host.querySelector('.tpi-table-detail-row');
    expect(detail?.textContent).toContain('insultos reiterados');
    expect(detail?.textContent).toContain('Descripción del reporte');
  });

  it('shows why the decision was taken in the detail of a resolved report', () => {
    show(
      [
        report({
          status: 'RESOLVED',
          resolutionNotes: 'Repetía la respuesta del hilo de punteros.',
          reviewedAt: '2026-10-18T10:30:00Z',
        }),
      ],
      'RESOLVED',
    );

    const toggle = host.querySelector<HTMLButtonElement>('tbody tr .row-toggle');
    if (!toggle) throw new Error('Row toggle not rendered');
    toggle.click();
    fixture.detectChanges();

    const detail = host.querySelector('.tpi-table-detail-row');
    expect(detail?.textContent).toContain('Motivo de la decisión');
    expect(detail?.textContent).toContain('Repetía la respuesta del hilo de punteros.');
    expect(detail?.textContent).toContain('Revisado el');
  });

  it('hides the decision block when the backend sent no resolution notes', () => {
    show([report({ status: 'PENDING', resolutionNotes: null })]);

    const toggle = host.querySelector<HTMLButtonElement>('tbody tr .row-toggle');
    if (!toggle) throw new Error('Row toggle not rendered');
    toggle.click();
    fixture.detectChanges();

    const detail = host.querySelector('.tpi-table-detail-row');
    expect(detail?.textContent).not.toContain('Motivo de la decisión');
    expect(detail?.textContent).not.toContain('Revisado el');
  });

  it('cuts a long excerpt with three dots in the row and keeps it whole in the detail', () => {
    const excerpt = 'palabra '.repeat(40).trim();
    show([report({ targetExcerpt: excerpt })]);

    const row = host.querySelector('tbody tr')?.textContent ?? '';
    expect(row).toContain('palabra palabra palabra');
    expect(row).toContain('...');
    expect(row).not.toContain(excerpt);

    const detail = openDetail();
    expect(detail?.querySelector('.detail-quote')?.textContent?.trim()).toBe(excerpt);
  });

  it('cuts a single word with no spaces in the row and keeps it whole in the detail', () => {
    const excerpt = 'x'.repeat(200);
    show([report({ targetExcerpt: excerpt })]);

    const row = host.querySelector('tbody tr')?.textContent ?? '';
    expect(row).toContain('x'.repeat(80) + '...');
    expect(row).not.toContain('x'.repeat(81));

    const detail = openDetail();
    expect(detail?.querySelector('.detail-quote')?.textContent?.trim()).toBe(excerpt);
  });

  it('shows a short excerpt in the row as it is, with no dots', () => {
    show([report({ targetExcerpt: 'texto corto' })]);

    const row = host.querySelector('tbody tr')?.textContent ?? '';
    expect(row).toContain('texto corto');
    expect(row).not.toContain('...');
  });

  it('shows the last modification right below the reason of the decision', () => {
    show(
      [
        report({
          status: 'RESOLVED',
          resolutionNotes: 'Repetía la respuesta del hilo de punteros.',
          reviewedAt: '2026-10-18T10:30:00Z',
          lastModifiedAt: '2026-10-20T09:15:00Z',
        }),
      ],
      'RESOLVED',
    );

    const text = openDetail()?.textContent ?? '';
    expect(text).toContain('Última modificación');
    expect(text.indexOf('Última modificación')).toBeGreaterThan(
      text.indexOf('Motivo de la decisión'),
    );
  });

  it('shows the last modification even when the report has no decision reason', () => {
    show([report({ status: 'PENDING', lastModifiedAt: '2026-10-20T09:15:00Z' })]);

    expect(openDetail()?.textContent).toContain('Última modificación');
  });

  it('hides the last modification when the backend did not send it', () => {
    show([report({ lastModifiedAt: null }), report({ id: 'report-2' })]);

    expect(openDetail()?.textContent).not.toContain('Última modificación');
  });

  it('shows the author of the audited content, with their picture, in the row detail', () => {
    show([
      report({
        targetAuthorDisplayName: 'Ana Torres',
        targetAuthorAvatarUrl: 'https://example.test/author.png',
      }),
    ]);

    const detail = openDetail();
    expect(detail?.textContent).toContain('Autor del contenido');
    expect(detail?.textContent).toContain('Ana Torres');
    expect(detail?.querySelector('.person generic-avatar img')?.getAttribute('src')).toBe(
      'https://example.test/author.png',
    );
  });

  it('falls back to the placeholder when the audited content has no author', () => {
    show([
      report({
        targetAuthorUserId: null,
        targetAuthorDisplayName: null,
        targetAuthorAvatarUrl: null,
      }),
    ]);

    const detail = openDetail();
    expect(detail?.textContent).toContain('Autor del contenido');
    expect(detail?.querySelector('.person generic-avatar')).toBeNull();
  });

  it('names the moderator who took the decision in the detail of a resolved report', () => {
    show(
      [
        report({
          status: 'RESOLVED',
          reviewedAt: '2026-10-18T10:30:00Z',
          reviewedByUserId: 'user-9',
          reviewedByDisplayName: 'Lic. Marta Sosa',
        }),
      ],
      'RESOLVED',
    );

    const detail = openDetail();
    expect(detail?.textContent).toContain('Revisado por');
    expect(detail?.textContent).toContain('Lic. Marta Sosa');
  });

  it('does not invent a reviewer while the report is pending', () => {
    show([report({ status: 'PENDING' })]);

    expect(openDetail()?.textContent).not.toContain('Revisado por');
  });
});
