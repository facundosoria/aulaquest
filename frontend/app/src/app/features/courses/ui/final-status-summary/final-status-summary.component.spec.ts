import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { FinalStatusSummaryComponent } from './final-status-summary.component';

describe('FinalStatusSummaryComponent', () => {
  let fixture: ComponentFixture<FinalStatusSummaryComponent>;

  function render(inputs: {
    missing: number | null;
    total?: number;
    link?: string[] | null;
  }): HTMLElement {
    fixture.componentRef.setInput('missing', inputs.missing);
    fixture.componentRef.setInput('total', inputs.total ?? 0);
    fixture.componentRef.setInput('link', inputs.link ?? null);
    fixture.componentRef.setInput('linkQueryParams', inputs.link ? { finalStatus: 'open' } : null);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      providers: [provideSpanishI18n(), provideRouter([])],
      imports: [FinalStatusSummaryComponent],
    }).compileComponents();
    fixture = TestBed.createComponent(FinalStatusSummaryComponent);
  });

  it('says how many students still lack the status', () => {
    const host = render({ missing: 3, total: 25 });

    expect(host.textContent).toContain('faltan 3 de 25 alumnos');
    expect(host.querySelector('[role="status"]')).toBeTruthy();
  });

  it('speaks in singular for one missing student, and for a single student', () => {
    expect(render({ missing: 1, total: 5 }).textContent).toContain('falta 1 de 5 alumnos');
    expect(render({ missing: 1, total: 1 }).textContent).toContain('falta la del único alumno');
    expect(render({ missing: 0, total: 1 }).textContent).toContain(
      'Situación final cargada para el único alumno.',
    );
  });

  it('has the help of the final academic status beside the count', () => {
    const host = render({ missing: 2, total: 5 });

    const labels = [...host.querySelectorAll('app-help-hint button')].map(button =>
      button.getAttribute('aria-label'),
    );
    expect(labels).toEqual(['Ayuda: Situación académica final']);
  });

  it('says when every student has it', () => {
    const host = render({ missing: 0, total: 25 });

    expect(host.textContent).toContain('Situación final cargada para los 25 alumnos.');
  });

  it('does not claim a count it does not know', () => {
    const host = render({ missing: null });

    expect(host.textContent).toContain(
      'No pudimos saber cuántos alumnos tienen la situación final cargada.',
    );
  });

  it('acts through a button when it has no link', () => {
    const acted: unknown[] = [];
    fixture.componentInstance.act.subscribe(() => acted.push(true));
    const host = render({ missing: 1, total: 2 });

    host.querySelector<HTMLButtonElement>('.action button')?.click();

    expect(acted.length).toBe(1);
    expect(host.querySelector('a')).toBeNull();
  });

  it('links to the given page with its query parameters', () => {
    const host = render({ missing: 1, total: 2, link: ['/courses', 'cohort-1', 'grades'] });

    expect(host.querySelector('a')?.getAttribute('href')).toBe(
      '/courses/cohort-1/grades?finalStatus=open',
    );
    expect(host.querySelector('a')?.textContent?.trim()).toBe('Cargar situación final');
  });
});
