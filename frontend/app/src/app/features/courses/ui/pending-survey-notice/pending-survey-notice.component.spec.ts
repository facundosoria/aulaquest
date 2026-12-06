import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { PendingSurvey } from '../../data-access/survey.models';
import { PendingSurveyNoticeComponent } from './pending-survey-notice.component';

const daysAgo = (days: number): string =>
  new Date(Date.now() - days * 24 * 60 * 60 * 1000).toISOString();

function survey(archivedAt: string): PendingSurvey {
  return {
    surveyId: 's-1',
    cohortId: 'cohort-9',
    subjectName: 'Análisis de Datos',
    title: 'Encuesta',
    description: '',
    archivedAt,
  };
}

describe('PendingSurveyNoticeComponent', () => {
  let fixture: ComponentFixture<PendingSurveyNoticeComponent>;

  function render(pending: PendingSurvey | null): HTMLElement {
    fixture.componentRef.setInput('survey', pending);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  function dismissButton(host: HTMLElement): HTMLButtonElement | null {
    return host.querySelector<HTMLButtonElement>('.actions button');
  }

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [PendingSurveyNoticeComponent],
      providers: [provideSpanishI18n(), provideRouter([])],
    }).compileComponents();
    fixture = TestBed.createComponent(PendingSurveyNoticeComponent);
  });

  it('shows nothing without a pending survey', () => {
    expect(render(null).querySelector('generic-callout')).toBeNull();
  });

  it('reminds how many days are left, with a link to answer', () => {
    const host = render(survey(daysAgo(2)));

    expect(host.textContent).toContain('Tenés una encuesta pendiente de Análisis de Datos.');
    expect(host.textContent).toContain('te quedan 3 días para responderla');
    expect(host.querySelector('a')?.getAttribute('href')).toBe('/courses/cohort-9/survey');
  });

  it('says it is the last day in singular', () => {
    expect(render(survey(daysAgo(4.5))).textContent).toContain('hoy es el último día');
  });

  it('can be hidden within the grace period', () => {
    const host = render(survey(daysAgo(1)));

    dismissButton(host)?.click();
    fixture.detectChanges();

    expect(host.querySelector('generic-callout')).toBeNull();
  });

  it('is neutral and does not enforce anything without an archive date', () => {
    const host = render({ ...survey(daysAgo(1)), archivedAt: null });

    expect(host.textContent).toContain('Es anónima.');
    expect(host.textContent).not.toContain('obligatoria');
    expect(host.textContent).not.toContain('te quedan');
    expect(fixture.componentInstance.overdue()).toBe(false);
    expect(dismissButton(host)).not.toBeNull();
  });

  it('stays, mandatory and without a hide button, once the period is over', () => {
    const host = render(survey(daysAgo(8)));

    expect(host.textContent).toContain('obligatoria');
    expect(dismissButton(host)).toBeNull();
    expect(fixture.componentInstance.overdue()).toBe(true);
  });
});
