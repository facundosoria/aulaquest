import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import { GenericSelect } from '@2026-p4-fe/ui';

import { provideSpanishI18n } from '../../../../../../core/i18n/i18n-testing';
import { ReportExportFormat } from '../../../07-admin-dashboard-shell/services/report-export.models';
import { ReportDownloadBarComponent, ReportDownloadState } from './report-download-bar.component';

describe('ReportDownloadBarComponent', () => {
  let fixture: ComponentFixture<ReportDownloadBarComponent>;
  let downloadRequested: ReturnType<typeof vi.fn<(format: ReportExportFormat) => void>>;
  let readyDownloadRequested: ReturnType<typeof vi.fn<() => void>>;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [ReportDownloadBarComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();

    fixture = TestBed.createComponent(ReportDownloadBarComponent);
    downloadRequested = vi.fn<(format: ReportExportFormat) => void>();
    readyDownloadRequested = vi.fn<() => void>();
    fixture.componentInstance.downloadRequested.subscribe(downloadRequested);
    fixture.componentInstance.readyDownloadRequested.subscribe(readyDownloadRequested);
    fixture.detectChanges();
  });

  const setState = (state: ReportDownloadState): void => {
    fixture.componentRef.setInput('state', state);
    fixture.detectChanges();
  };

  const button = (): HTMLButtonElement =>
    (fixture.nativeElement as HTMLElement).querySelector<HTMLButtonElement>(
      'generic-button button',
    )!;

  const pickFormat = (value: string): void => {
    fixture.debugElement
      .query(By.directive(GenericSelect))
      .triggerEventHandler('valueChange', value);
    fixture.detectChanges();
  };

  const liveRegion = (): string =>
    (fixture.nativeElement as HTMLElement).querySelector('[role="status"]')?.textContent?.trim() ??
    '';

  it('idle_click_asksForCsvByDefault', () => {
    expect(button().textContent).toContain('Descargar reporte');
    expect(button().disabled).toBe(false);

    button().click();

    expect(downloadRequested).toHaveBeenCalledExactlyOnceWith('CSV');
    expect(readyDownloadRequested).not.toHaveBeenCalled();
  });

  it('formatPicked_click_asksForThatFormat', () => {
    pickFormat('PDF');
    button().click();

    expect(downloadRequested).toHaveBeenCalledExactlyOnceWith('PDF');
  });

  it('formatPicked_unknownValue_keepsTheLastOne', () => {
    pickFormat('XLSX');
    pickFormat('DOCX');
    button().click();

    expect(downloadRequested).toHaveBeenCalledExactlyOnceWith('XLSX');
  });

  it('generating_disablesTheButtonAndAnnouncesIt', () => {
    setState('generating');

    expect(button().disabled).toBe(true);
    expect(button().textContent).toContain('Generando…');
    expect(liveRegion()).toContain('Estamos generando el archivo');

    button().click();

    expect(downloadRequested).not.toHaveBeenCalled();
  });

  it('downloading_disablesTheButton', () => {
    setState('downloading');

    expect(button().disabled).toBe(true);
    expect(button().textContent).toContain('Descargando…');
    expect(liveRegion()).toBe('');
  });

  it('ready_click_savesTheFileInsteadOfAskingForAnother', () => {
    setState('ready');

    expect(button().disabled).toBe(false);
    expect(button().textContent).toContain('Descargar ahora');

    button().click();

    expect(readyDownloadRequested).toHaveBeenCalledOnce();
    expect(downloadRequested).not.toHaveBeenCalled();
  });

  it('ready_formatChanged_asksForTheNewFormatInsteadOfSavingTheReadyOne', () => {
    setState('ready');
    expect(button().textContent).toContain('Descargar ahora');

    pickFormat('XLSX');
    expect(button().textContent).toContain('Descargar reporte');

    button().click();

    expect(downloadRequested).toHaveBeenCalledExactlyOnceWith('XLSX');
    expect(readyDownloadRequested).not.toHaveBeenCalled();
  });

  it('hint_saysTheFileHoldsEveryRowWithoutTheSearchNorTheFilters', () => {
    expect((fixture.nativeElement as HTMLElement).textContent).toContain(
      'todas las filas del reporte, sin la búsqueda ni los filtros de la tabla',
    );
  });

  it('saved_announcesTheEndOfTheDownloadInTheLiveRegion', () => {
    // GIVEN a bar that is idle and has not saved anything
    expect(liveRegion()).toBe('');

    // WHEN the section says the last file was saved
    fixture.componentRef.setInput('saved', true);
    fixture.detectChanges();

    // THEN the region says so, once it is back to idle
    expect(liveRegion()).toBe('Listo, se descargó el archivo.');
  });

  it('saved_whileAnotherFileIsBeingGenerated_announcesTheGenerationNotTheSave', () => {
    // GIVEN
    fixture.componentRef.setInput('saved', true);
    setState('generating');

    // WHEN / THEN
    expect(liveRegion()).toContain('Estamos generando el archivo');
    expect(liveRegion()).not.toContain('descargó');
  });

  it('error_showsItInACallout', () => {
    expect((fixture.nativeElement as HTMLElement).querySelector('generic-callout')).toBeNull();

    fixture.componentRef.setInput('error', 'No pudimos completar la solicitud.');
    fixture.detectChanges();

    const callout = (fixture.nativeElement as HTMLElement).querySelector('generic-callout');
    expect(callout?.textContent).toContain('No pudimos completar la solicitud.');
  });
});
