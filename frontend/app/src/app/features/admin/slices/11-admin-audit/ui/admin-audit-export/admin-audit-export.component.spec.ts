import { OverlayContainer } from '@angular/cdk/overlay';
import { ComponentFixture, TestBed } from '@angular/core/testing';

import { provideSpanishI18n } from '../../../../../../core/i18n/i18n-testing';
import { AuditExportFormat, MAX_EXPORT_ROWS } from '../../data-access/admin-audit.models';
import { AdminAuditExportComponent } from './admin-audit-export.component';

describe('AdminAuditExportComponent', () => {
  let fixture: ComponentFixture<AdminAuditExportComponent>;
  let requested: AuditExportFormat[];

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [AdminAuditExportComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();
    fixture = TestBed.createComponent(AdminAuditExportComponent);
    requested = [];
    fixture.componentInstance.exportRequested.subscribe(format => requested.push(format));
  });

  function host(): HTMLElement {
    return fixture.nativeElement as HTMLElement;
  }

  /** Entries of the open kit menu, which renders in a CDK overlay outside the component. */
  function menuItems(): HTMLButtonElement[] {
    return Array.from(
      TestBed.inject(OverlayContainer)
        .getContainerElement()
        .querySelectorAll<HTMLButtonElement>('[role="menuitem"]'),
    );
  }

  function pickFormat(label: string): void {
    host().querySelector<HTMLButtonElement>('generic-dropdown button')?.click();
    fixture.detectChanges();
    menuItems()
      .find(item => item.textContent?.trim() === label)
      ?.click();
    fixture.detectChanges();
  }

  it('render_enabled_showsOneExportMenuAndNamesTheCap', () => {
    // GIVEN / WHEN
    fixture.detectChanges();

    // THEN
    expect(host().querySelector('generic-dropdown')?.textContent).toContain('Exportar');
    expect(host().querySelector('[role=group]')?.getAttribute('aria-label')).toContain(
      `JSON y CSV hasta ${MAX_EXPORT_ROWS} registros`,
    );
  });

  it('formats_withoutPdf_offersOnlyJsonAndCsv', () => {
    // GIVEN a source the Backoffice has no PDF report for
    fixture.componentRef.setInput('formats', ['json', 'csv']);
    fixture.detectChanges();

    // WHEN
    host().querySelector<HTMLButtonElement>('generic-dropdown button')?.click();
    fixture.detectChanges();

    // THEN
    expect(menuItems().map(item => item.textContent?.trim())).toEqual(['JSON', 'CSV']);
  });

  it('pick_eachFormat_emitsItsOwnFormat', () => {
    // GIVEN
    fixture.detectChanges();

    // WHEN
    pickFormat('CSV');
    pickFormat('JSON');
    pickFormat('PDF');

    // THEN
    expect(requested).toEqual(['csv', 'json', 'pdf']);
  });

  it('render_disabled_showsADisabledButtonInsteadOfTheMenu', () => {
    // GIVEN / WHEN
    fixture.componentRef.setInput('disabled', true);
    fixture.detectChanges();

    // THEN
    expect(host().querySelector('generic-dropdown')).toBeNull();
    expect(host().querySelector<HTMLButtonElement>('generic-button button')?.disabled).toBe(true);
  });

  it('request_enabled_emitsThePickedFormat', () => {
    // GIVEN
    fixture.detectChanges();

    // WHEN
    fixture.componentInstance.request('json');
    fixture.componentInstance.request('csv');

    // THEN
    expect(requested).toEqual(['json', 'csv']);
  });

  it('request_disabled_emitsNothing', () => {
    // GIVEN
    fixture.componentRef.setInput('disabled', true);
    fixture.detectChanges();

    // WHEN
    fixture.componentInstance.request('csv');

    // THEN
    expect(requested).toEqual([]);
  });

  it('request_whileExporting_emitsNothingAndShowsProgress', () => {
    // GIVEN
    fixture.componentRef.setInput('exporting', true);
    fixture.detectChanges();

    // WHEN
    fixture.componentInstance.request('json');

    // THEN
    expect(requested).toEqual([]);
    expect(host().querySelector('generic-button')?.textContent?.trim()).toBe('Exportando…');
  });
});
