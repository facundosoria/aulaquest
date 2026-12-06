import { ComponentFixture, TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it } from 'vitest';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { HelpManualReport } from '../../../data-access/help-manuals.models';
import { HelpManualReportComponent } from './help-manual-report.component';

// i18n-exempt: test data mirrors the Spanish texts the backend writes in the report
const report = (overrides: Partial<HelpManualReport> = {}): HelpManualReport => ({
  publishedFeatures: 49,
  skippedFeatures: 2,
  imageCount: 9,
  warningCount: 1,
  entries: [
    {
      severity: 'SKIPPED',
      code: 'FEATURE_WITHOUT_BLOCKS',
      featureNumber: '1.1',
      featureTitle: 'Acceso al curso', // i18n-exempt: backend text
      message: 'No tiene ninguno de los cinco apartados del molde.', // i18n-exempt: backend text
      line: 9,
    },
    {
      severity: 'SKIPPED',
      code: 'FEATURE_NUMBER_INVALID',
      featureNumber: null,
      featureTitle: 'Abrir el roadmap', // i18n-exempt: backend text
      message: 'El título no empieza con un número de funcionalidad.', // i18n-exempt: backend text
      line: null,
    },
    {
      severity: 'WARNING',
      code: 'IMAGE_MISSING',
      featureNumber: '2.3',
      featureTitle: 'Subir una entrega', // i18n-exempt: backend text
      message: 'La imagen no viene en el paquete.', // i18n-exempt: backend text
      line: 120,
    },
  ],
  ...overrides,
});

describe('HelpManualReportComponent', () => {
  function render(value: HelpManualReport): HTMLElement {
    const fixture: ComponentFixture<HelpManualReportComponent> =
      TestBed.createComponent(HelpManualReportComponent);
    fixture.componentRef.setInput('report', value);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [HelpManualReportComponent],
      providers: [provideSpanishI18n()],
    });
  });

  it('shows the totals: published, skipped, warnings and images', () => {
    const text = render(report()).querySelector('.summary')?.textContent ?? '';
    expect(text).toContain('49');
    expect(text).toContain('2');
    expect(text).toContain('9');
  });

  it('lists every entry with its number, title and reason (AC-5)', () => {
    const entries = Array.from(render(report()).querySelectorAll('.entry'));

    expect(entries).toHaveLength(3);
    expect(entries[0].textContent).toContain('1.1');
    expect(entries[0].textContent).toContain('Acceso al curso');
    expect(entries[0].textContent).toContain('No tiene ninguno de los cinco apartados del molde.');
    expect(entries[1].querySelector('.entry-number')).toBeNull();
    expect(entries[1].textContent).toContain('Abrir el roadmap');
    expect(entries[2].textContent).toContain('La imagen no viene en el paquete.');
  });

  it('names the kind of each entry in text, not only by color', () => {
    const entries = Array.from(render(report()).querySelectorAll('.entry'));
    expect(entries[0].textContent).toContain('Omitida');
    expect(entries[2].textContent).toContain('Aviso');
  });

  it('says everything was published when there is nothing to list', () => {
    const root = render(report({ skippedFeatures: 0, warningCount: 0, entries: [] }));
    expect(root.querySelector('.entry')).toBeNull();
    expect(root.querySelector('.all-published')).not.toBeNull();
  });

  it('warns that the list is cut when there are more entries than shown', () => {
    expect(render(report({ skippedFeatures: 400 })).querySelector('.truncated')).not.toBeNull();
    expect(render(report()).querySelector('.truncated')).toBeNull();
  });
});
