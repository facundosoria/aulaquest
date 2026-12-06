import { OverlayContainer } from '@angular/cdk/overlay';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, describe, expect, it } from 'vitest';

import { provideEnglishI18n, provideSpanishI18n } from '../../../../../../core/i18n/i18n-testing';
import { REPORT_EXPORT_FORMATS } from '../../../07-admin-dashboard-shell/services/report-export.models';
import { KpiExportRequest } from '../../data-access/kpi-dashboard.service';
import { KpiExportMenuComponent } from './kpi-export-menu.component';

describe('KpiExportMenuComponent', () => {
  let fixture: ComponentFixture<KpiExportMenuComponent>;

  function render(inputs: Record<string, unknown> = {}, english = false): HTMLElement {
    TestBed.configureTestingModule({
      imports: [KpiExportMenuComponent],
      providers: [english ? provideEnglishI18n() : provideSpanishI18n()],
    });
    fixture = TestBed.createComponent(KpiExportMenuComponent);
    for (const [name, value] of Object.entries(inputs)) {
      fixture.componentRef.setInput(name, value);
    }
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  afterEach(() => fixture?.destroy());

  const trigger = (host: HTMLElement): HTMLButtonElement =>
    host.querySelector<HTMLButtonElement>('generic-dropdown button')!;

  const openMenu = (host: HTMLElement): HTMLButtonElement[] => {
    trigger(host).click();
    fixture.detectChanges();
    return Array.from(
      TestBed.inject(OverlayContainer)
        .getContainerElement()
        .querySelectorAll<HTMLButtonElement>('[role="menuitem"]'),
    );
  };

  function requests(): KpiExportRequest[] {
    const emitted: KpiExportRequest[] = [];
    fixture.componentInstance.exportRequested.subscribe(request => emitted.push(request));
    return emitted;
  }

  it('says "Descargar" on its trigger, and "Download" in English', () => {
    expect(trigger(render()).textContent).toContain('Descargar');

    fixture.destroy();
    TestBed.resetTestingModule();
    expect(trigger(render({}, true)).textContent).toContain('Download');
  });

  it('offers the available formats of the export panel, in its order and with its labels', () => {
    const host = render({ courseId: 'C-1' });

    const labels = openMenu(host).map(item => item.textContent?.trim());

    expect(labels).toEqual(
      REPORT_EXPORT_FORMATS.filter(option => option.available).map(option => option.label),
    );
    expect(labels).toEqual(['CSV', 'PDF', 'Excel (XLSX)']);
  });

  it('asks for its course in the format picked', () => {
    const host = render({ courseId: 'C-1' });
    const emitted = requests();

    openMenu(host)
      .find(item => item.textContent?.includes('PDF'))!
      .click();

    expect(emitted).toEqual([{ courseId: 'C-1', format: 'PDF' }]);
  });

  it('asks for the platform when it has no course', () => {
    render();
    const emitted = requests();

    fixture.componentInstance.pick({ id: 'XLSX', label: 'Excel (XLSX)' });

    expect(emitted).toEqual([{ courseId: null, format: 'XLSX' }]);
  });

  it('disables every format and says it is downloading while its file is on the way', () => {
    const host = render({ courseId: 'C-1', downloading: true });
    const emitted = requests();

    expect(trigger(host).textContent).toContain('Descargando…');
    expect(fixture.componentInstance.items().every(item => item.disabled)).toBe(true);
    fixture.componentInstance.pick({ id: 'CSV', label: 'CSV' });

    expect(emitted).toEqual([]);
  });

  it('disables every format while another download runs', () => {
    render({ courseId: 'C-1', disabled: true });
    const emitted = requests();

    fixture.componentInstance.pick({ id: 'CSV', label: 'CSV' });

    expect(fixture.componentInstance.items().every(item => item.disabled)).toBe(true);
    expect(emitted).toEqual([]);
  });
});
