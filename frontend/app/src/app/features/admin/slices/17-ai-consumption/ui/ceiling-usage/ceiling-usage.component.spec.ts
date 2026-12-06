import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';

import { GenericProgress, GenericStatusIcon } from '@2026-p4-fe/ui';

import { provideSpanishI18n } from '../../../../../../core/i18n/i18n-testing';

import { CeilingUsageComponent } from './ceiling-usage.component';

describe('CeilingUsageComponent', () => {
  let fixture: ComponentFixture<CeilingUsageComponent>;

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [CeilingUsageComponent],
      providers: [provideSpanishI18n()],
    });
    fixture = TestBed.createComponent(CeilingUsageComponent);
  });

  function render(usedPct: string, costUsd = '16.7500', ceilingUsd = '50.0000'): void {
    fixture.componentRef.setInput('usedPct', usedPct);
    fixture.componentRef.setInput('costUsd', costUsd);
    fixture.componentRef.setInput('ceilingUsd', ceilingUsd);
    fixture.detectChanges();
  }

  const element = (): HTMLElement => fixture.nativeElement as HTMLElement;

  it('offers no way to edit the ceiling, which llm-service does not expose yet', () => {
    // GIVEN a month with usage
    // WHEN the strip renders
    render('25.00');

    // THEN it only reports the usage: there is no edition control and no promise of one
    expect(element().querySelector('generic-button')).toBeNull();
    expect(element().textContent).not.toContain('Editar límite');
  });

  const progress = (): GenericProgress =>
    fixture.debugElement.query(By.directive(GenericProgress)).componentInstance as GenericProgress;
  // The icon of the level, not the "i" of the help beside the heading.
  const statusIcon = (): GenericStatusIcon =>
    fixture.debugElement.query(By.css('.level')).query(By.directive(GenericStatusIcon))
      .componentInstance as GenericStatusIcon;
  const levelText = (): string => element().querySelector('.level')?.textContent ?? '';

  it('fills the bar with the usage the service reports', () => {
    // GIVEN a month that used a quarter of its ceiling
    // WHEN the component renders
    render('25.50');

    // THEN
    expect(progress().value()).toBe(25.5);
    expect(progress().max()).toBe(100);
  });

  it('writes the cost of the month as its largest figure, in US dollars with two decimals', () => {
    // GIVEN a tiny cost and a big one
    // WHEN
    render('0.00', '0.1702');
    const tiny = element().querySelector('.cost-figure')?.textContent?.trim();
    fixture.componentRef.setInput('costUsd', '1234567.8900');
    fixture.detectChanges();
    const big = element().querySelector('.cost-figure')?.textContent?.trim();

    // THEN the cost is rounded to two decimals, and the thousands are grouped
    expect(tiny).toBe('US$ 0,17');
    expect(big).toBe('US$ 1.234.567,89');
    expect(element().querySelector('.cost-label')?.textContent).toContain('Costo del mes');
  });

  const LEVELS: readonly (readonly [string, string, string, string])[] = [
    ['0.00', 'success', 'success', 'Uso normal'],
    ['69.99', 'success', 'success', 'Uso normal'],
    ['70.00', 'gold', 'warning', 'Atención'],
    ['89.99', 'gold', 'warning', 'Atención'],
    ['90.00', 'danger', 'danger', 'Crítico'],
    ['99.99', 'danger', 'danger', 'Crítico'],
    ['100.00', 'danger', 'danger', 'Límite alcanzado o superado'],
  ];

  for (const [usedPct, barTone, iconTone, text] of LEVELS) {
    it(`shows ${usedPct} % as "${text}": the bar, the icon and the words agree`, () => {
      // GIVEN usage at the edge of a level
      // WHEN
      render(usedPct);

      // THEN the level is told by a word and an icon, never by the color of the bar alone
      expect(progress().tone()).toBe(barTone);
      expect(statusIcon().tone()).toBe(iconTone);
      expect(levelText()).toContain(text);
    });
  }

  it('writes the percentage in the language of the user', () => {
    // GIVEN
    // WHEN
    render('25.50');

    // THEN
    expect(element().textContent).toContain('25,5 %');
    expect(element().textContent).toContain('del límite');
  });

  it('writes the amounts exactly as the service sends them', () => {
    // GIVEN a cost and a ceiling with their four decimals
    // WHEN
    render('33.50', '16.7500', '50.0000');

    // THEN
    expect(element().textContent).toContain('US$ 16,75 de US$ 50,00');
  });

  it('never overflows the bar when the ceiling is exceeded, and still says how much was used', () => {
    // GIVEN a month 35 % over its ceiling
    // WHEN
    render('135.40', '67.7000', '50.0000');

    // THEN the words say the ceiling was passed and the name of the bar carries the amounts
    expect(progress().value()).toBe(100);
    expect(element().textContent).toContain('135,4 %');
    expect(levelText()).toContain('Límite alcanzado o superado');
    expect(progress().label()).toBe('Uso del límite mensual: US$ 67,70 de US$ 50,00');
  });

  it('says there is no data when the service sends no percentage', () => {
    // GIVEN a percentage that cannot be read
    // WHEN
    render('');

    // THEN there is no bar: an empty one would announce a usage of 0 %
    expect(fixture.debugElement.query(By.directive(GenericProgress))).toBeNull();
    expect(levelText()).toContain('Sin dato del límite');
    expect(element().textContent).toContain('—');
  });

  it('says there is no data when the percentage is negative, instead of calling it normal usage', () => {
    // GIVEN an anomaly of the service: a negative percentage
    // WHEN the block renders
    render('-5.00');

    // THEN
    expect(fixture.debugElement.query(By.directive(GenericProgress))).toBeNull();
    expect(levelText()).toContain('Sin dato del límite');
    expect(element().textContent).not.toContain('Uso normal');
  });

  it('names the bar by what it measures and by its amounts, not by the amounts alone', () => {
    // GIVEN a month with a cost and a ceiling
    // WHEN the block renders
    render('25.50', '12.7500', '50.0000');

    // THEN a screen reader on the bar hears the measure before the numbers
    expect(element().querySelector('generic-title')?.textContent).toContain(
      'Uso del límite mensual',
    );
    expect(progress().label()).toBe('Uso del límite mensual: US$ 12,75 de US$ 50,00');
    expect(element().querySelectorAll('.detail').length).toBe(0);
  });

  it('titles the block with a second-level heading, right under the title of the page', () => {
    // GIVEN a month that used a quarter of its ceiling
    // WHEN the block renders
    render('25.50');

    // THEN
    const heading = element().querySelector('[role="heading"]');
    expect(heading?.textContent).toContain('Uso del límite mensual');
    expect(heading?.getAttribute('aria-level')).toBe('2');
  });

  it('hides the decorative icon from screen readers, the words already carry the level', () => {
    // GIVEN
    // WHEN
    render('25.50');

    // THEN
    expect(element().querySelector('[aria-hidden="true"] generic-status-icon')).not.toBeNull();
  });

  it('has its help beside the heading, out of the heading itself', () => {
    // GIVEN / WHEN
    render('25.50');

    // THEN
    const button = element().querySelector<HTMLButtonElement>(
      'app-help-hint button[aria-haspopup]',
    );
    expect(button?.getAttribute('aria-label')).toBe('Ayuda: Uso del límite mensual');
    expect(button?.closest("h1, h2, h3, [role='heading']")).toBeNull();
  });
});
