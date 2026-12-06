import { ComponentFixture, TestBed } from '@angular/core/testing';

import {
  DEFAULT_SYSTEM_SETTINGS,
  SystemSettingsService,
} from '../../../../../../core/config/system-settings';
import {
  SystemSettingsStub,
  createSystemSettingsStub,
} from '../../../../../../core/config/system-settings/system-settings.testing';
import { I18nPort } from '../../../../../../core/i18n';
import { provideSwitchableI18n, spanishI18n } from '../../../../../../core/i18n/i18n-testing';
import { CalibrationTolerance, toVerdictView } from '../../data-access/calibration-verdict.models';
import { CalibrationVerdictComponent } from './calibration-verdict.component';

const TOLERANCE: CalibrationTolerance = { average: 5, dimension: 10 };

describe('CalibrationVerdictComponent (#284)', () => {
  let fixture: ComponentFixture<CalibrationVerdictComponent>;
  let settings: SystemSettingsStub;

  beforeEach(async () => {
    settings = createSystemSettingsStub();
    await TestBed.configureTestingModule({
      imports: [CalibrationVerdictComponent],
      providers: [provideSwitchableI18n(), { provide: SystemSettingsService, useValue: settings }],
    }).compileComponents();

    fixture = TestBed.createComponent(CalibrationVerdictComponent);
  });

  function host(): HTMLElement {
    return fixture.nativeElement as HTMLElement;
  }

  it('shows the verdict, what it means and each error next to its PAR-14 limit', () => {
    fixture.componentRef.setInput(
      'view',
      toVerdictView(
        {
          runId: 'run-1',
          state: 'PASSED',
          maeFinal: 4.2,
          maxIndividualError: 8,
          finishedAt: '2026-10-04T18:00:00Z',
        },
        TOLERANCE,
        spanishI18n(),
        'es-AR',
      ),
    );
    fixture.detectChanges();

    expect(host().querySelector('generic-badge')?.textContent).toContain('Dentro de tolerancia');
    expect(host().textContent).toContain('cumple PAR-14');
    const measures = Array.from(host().querySelectorAll('.measure')).map(
      measure => measure.textContent ?? '',
    );
    expect(measures[0]).toContain('Error promedio');
    expect(measures[0]).toContain('4,2 puntos');
    expect(measures[0]).toContain('máximo 5 puntos');
    expect(host().textContent).not.toContain('supera el límite');
  });

  it('says in words which limit was crossed, not only with the color', () => {
    fixture.componentRef.setInput(
      'view',
      toVerdictView(
        {
          runId: 'run-2',
          state: 'FAILED',
          maeFinal: 6.2,
          maxIndividualError: 9,
          finishedAt: '2026-10-04T18:00:00Z',
        },
        TOLERANCE,
        spanishI18n(),
        'es-AR',
      ),
    );
    fixture.detectChanges();

    const exceeded = host().querySelectorAll('.measure.exceeded');
    expect(exceeded.length).toBe(1);
    expect(exceeded[0].textContent).toContain('Error promedio');
    expect(exceeded[0].textContent).toContain('supera el límite');
  });

  it('shows no measures for an evaluator that was never calibrated', () => {
    fixture.componentRef.setInput('view', toVerdictView(null, TOLERANCE, spanishI18n(), 'es-AR'));
    fixture.detectChanges();

    expect(host().querySelector('generic-badge')?.textContent).toContain('Sin calibrar');
    expect(host().querySelector('dl')).toBeNull();
  });

  it('renders in English and formats numbers with SYS-04 when the language and locale change', async () => {
    fixture.componentRef.setInput(
      'view',
      toVerdictView(
        {
          runId: 'run-2',
          state: 'FAILED',
          maeFinal: 6.2,
          maxIndividualError: 9,
          finishedAt: '2026-10-04T18:00:00Z',
        },
        TOLERANCE,
        spanishI18n(),
        'es-AR',
      ),
    );
    await TestBed.inject(I18nPort).setLang('en');
    settings.settings.set({ ...DEFAULT_SYSTEM_SETTINGS, numberLocale: 'en-US' });
    fixture.detectChanges();

    expect(host().querySelector('#calibration-verdict-title')?.textContent).toContain(
      'Active evaluator calibration',
    );
    expect(host().querySelector('generic-badge')?.textContent).toContain('Out of tolerance');
    expect(host().textContent).toContain('The model remains active');
    const exceeded = host().querySelector('.measure.exceeded')?.textContent ?? '';
    expect(exceeded).toContain('Average error');
    expect(exceeded).toContain('6.2 points');
    expect(exceeded).toContain('maximum 5 points');
    expect(exceeded).toContain('exceeds the limit');
  });
});
