import { ComponentFixture, TestBed } from '@angular/core/testing';
import { it } from 'vitest';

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
import {
  CalibrationRunSummary,
  CalibrationTolerance,
  toVerdictView,
} from '../../data-access/calibration-verdict.models';
import { CalibrationAlertBannerComponent } from './calibration-alert-banner.component';

const TOLERANCE: CalibrationTolerance = { average: 5, dimension: 10 };

const FAILED_RUN: CalibrationRunSummary = {
  runId: 'run-2',
  state: 'FAILED',
  maeFinal: 6.2,
  maxIndividualError: 12,
  finishedAt: '2026-10-04T18:00:00Z',
};

describe('CalibrationAlertBannerComponent (#284)', () => {
  let fixture: ComponentFixture<CalibrationAlertBannerComponent>;
  let settings: SystemSettingsStub;

  beforeEach(async () => {
    settings = createSystemSettingsStub();
    await TestBed.configureTestingModule({
      imports: [CalibrationAlertBannerComponent],
      providers: [provideSwitchableI18n(), { provide: SystemSettingsService, useValue: settings }],
    }).compileComponents();

    fixture = TestBed.createComponent(CalibrationAlertBannerComponent);
  });

  function host(): HTMLElement {
    return fixture.nativeElement as HTMLElement;
  }

  function show(run: CalibrationRunSummary | null): void {
    fixture.componentRef.setInput('view', toVerdictView(run, TOLERANCE, spanishI18n(), 'es-AR'));
    fixture.detectChanges();
  }

  it('raises an alert with every crossed limit while the evaluator is out of tolerance', () => {
    show(FAILED_RUN);

    const alert = host().querySelector('[role="alert"]');
    expect(alert?.textContent).toContain('Evaluador fuera de tolerancia');
    expect(alert?.textContent).toContain('Error promedio: 6,2 puntos (máximo 5 puntos).');
    expect(alert?.textContent).toContain('Peor caso: 12 puntos (máximo 10 puntos).');
  });

  it('leaves no double space when the run reported no measure', () => {
    show({ ...FAILED_RUN, maeFinal: null, maxIndividualError: null });

    const details = fixture.componentInstance.details();
    expect(details).toBe(spanishI18n().t('admin.calibration.verdict.outOfToleranceBody'));
    expect(details.startsWith(' ')).toBe(false);
    expect(details).not.toContain('  ');
  });

  it('never says the model was switched: the admin does it', () => {
    show(FAILED_RUN);

    expect(host().textContent).toContain('El modelo sigue activo');
    expect(host().textContent).not.toMatch(/se conmut[oó] autom[aá]ticamente/i);
  });

  it('emits when the admin asks to review the reserve models', () => {
    show(FAILED_RUN);
    let asked = 0;
    fixture.componentInstance.reviewReserves.subscribe(() => asked++);

    const button = Array.from(host().querySelectorAll<HTMLButtonElement>('button')).find(
      candidate => (candidate.textContent ?? '').includes('Ver modelos de reserva'),
    );
    if (!button) {
      throw new Error('No "Ver modelos de reserva" button');
    }
    button.click();

    expect(asked).toBe(1);
  });

  it('renders the alert and crossed limits in English with SYS-04 number formatting', async () => {
    show(FAILED_RUN);
    await TestBed.inject(I18nPort).setLang('en');
    settings.settings.set({ ...DEFAULT_SYSTEM_SETTINGS, numberLocale: 'en-US' });
    fixture.detectChanges();

    const alert = host().querySelector('[role="alert"]')?.textContent ?? '';
    expect(alert).toContain('Evaluator out of tolerance.');
    expect(alert).toContain('Average error: 6.2 points (maximum 5 points).');
    expect(alert).toContain('Worst case: 12 points (maximum 10 points).');
    expect(alert).toContain('The model remains active');
    expect(host().textContent).toContain('See reserve models');
  });

  it.each<[string, CalibrationRunSummary | null]>([
    ['within tolerance', { ...FAILED_RUN, state: 'PASSED', maeFinal: 3, maxIndividualError: 6 }],
    ['calibrating', { ...FAILED_RUN, state: 'RUNNING', maeFinal: null, maxIndividualError: null }],
    ['never calibrated', null],
  ])('stays hidden while the evaluator is %s', (_case, run) => {
    show(run);

    expect(host().querySelector('generic-callout')).toBeNull();
  });
});
