import { provideSystemSettingsTesting } from '../../../../../core/config/system-settings/system-settings.testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';

import { I18nPort } from '../../../../../core/i18n';
import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';

import { Telemetry } from '../../data-access/attempt-feedback.rules';
import { RunTelemetryComponent } from './run-telemetry.component';

const telemetry = (overrides: Partial<Telemetry>): Telemetry => ({
  testsPassed: 8,
  testsTotal: 10,
  failedCases: [],
  avgExecutionTimeMs: 120,
  avgRamKb: 2048,
  timedOutCount: 2,
  ...overrides,
});

describe('RunTelemetryComponent', () => {
  let fixture: ComponentFixture<RunTelemetryComponent>;
  let component: RunTelemetryComponent;
  let host: HTMLElement;
  let i18n: I18nPort;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [RunTelemetryComponent],
      providers: [provideSystemSettingsTesting(), provideSpanishI18n()],
    }).compileComponents();

    fixture = TestBed.createComponent(RunTelemetryComponent);
    component = fixture.componentInstance;
    host = fixture.nativeElement as HTMLElement;
    i18n = TestBed.inject(I18nPort);
    fixture.componentRef.setInput('telemetry', telemetry({}));
    fixture.detectChanges();
  });

  it('renders the tests, time, memory and timeouts of the run', () => {
    expect(component.readings().map(reading => reading.id)).toEqual([
      'tests',
      'time',
      'ram',
      'timeouts',
    ]);
    expect(component.readings()[0].value).toBe(
      i18n.t('practicalReview.telemetry.testsValue', { passed: 8, total: 10 }),
    );
    expect(component.readings()[1].value).toBe(
      i18n.t('practicalReview.telemetry.milliseconds', { value: '120' }),
    );
    expect(component.readings()[2].value).toBe(
      i18n.t('practicalReview.telemetry.megabytes', { value: '2' }),
    );
    expect(component.readings()[3].value).toBe('2');
    expect(host.querySelectorAll('[data-reading]').length).toBe(4);
    expect(host.textContent).toContain(i18n.t('practicalReview.telemetry.testsNote'));
  });

  it('reports memory in kilobytes below one megabyte', () => {
    fixture.componentRef.setInput('telemetry', telemetry({ avgRamKb: 1023 }));
    fixture.detectChanges();

    expect(component.readings().find(reading => reading.id === 'ram')?.value).toBe(
      i18n.t('practicalReview.telemetry.kilobytes', { value: '1.023' }),
    );
  });

  it('reports memory in megabytes from 1024 kilobytes', () => {
    fixture.componentRef.setInput('telemetry', telemetry({ avgRamKb: 1024 }));
    fixture.detectChanges();

    expect(component.readings().find(reading => reading.id === 'ram')?.value).toBe(
      i18n.t('practicalReview.telemetry.megabytes', { value: '1' }),
    );
  });

  it('does not show tests unless both counts are known', () => {
    fixture.componentRef.setInput('telemetry', telemetry({ testsTotal: null }));
    fixture.detectChanges();

    expect(component.readings().some(reading => reading.id === 'tests')).toBe(false);
    expect(host.textContent).not.toContain(i18n.t('practicalReview.telemetry.testsNote'));
  });

  it('omits every measurement that the correction did not send', () => {
    fixture.componentRef.setInput(
      'telemetry',
      telemetry({
        testsPassed: null,
        testsTotal: null,
        avgExecutionTimeMs: null,
        avgRamKb: null,
        timedOutCount: null,
      }),
    );
    fixture.detectChanges();

    expect(component.readings()).toEqual([]);
    expect(host.textContent?.trim()).toBe('');
  });

  it('lists the cases that failed', () => {
    fixture.componentRef.setInput(
      'telemetry',
      telemetry({ failedCases: ['suma de pares', 'borde vacío'] }),
    );
    fixture.detectChanges();

    expect(host.querySelector('.failed-title')?.textContent).toContain(
      i18n.t('practicalReview.telemetry.failedCases', { count: 2 }),
    );
    expect(Array.from(host.querySelectorAll('.case')).map(item => item.textContent)).toEqual([
      'suma de pares',
      'borde vacío',
    ]);
  });
});
