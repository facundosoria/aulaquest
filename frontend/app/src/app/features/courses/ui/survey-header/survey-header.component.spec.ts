import { ComponentFixture, TestBed } from '@angular/core/testing';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { SurveyHeaderComponent } from './survey-header.component';

describe('SurveyHeaderComponent', () => {
  let fixture: ComponentFixture<SurveyHeaderComponent>;
  let host: HTMLElement;

  function render(props: { surveyTitle?: string; title?: string; subjectName?: string }): void {
    if (props.surveyTitle !== undefined)
      fixture.componentRef.setInput('surveyTitle', props.surveyTitle);
    if (props.title !== undefined) fixture.componentRef.setInput('title', props.title);
    if (props.subjectName !== undefined)
      fixture.componentRef.setInput('subjectName', props.subjectName);
    fixture.detectChanges();
  }

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [SurveyHeaderComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();

    fixture = TestBed.createComponent(SurveyHeaderComponent);
    host = fixture.nativeElement as HTMLElement;
  });

  it('renders institution branding and subject name', () => {
    render({ subjectName: 'Programación IV' });

    const branding = host.querySelector('.institution-branding');
    expect(branding).not.toBeNull();

    const subjectVal = host.querySelector('.meta-value');
    expect(subjectVal?.textContent?.trim()).toBe('Programación IV');
  });

  it('prioritizes surveyTitle over title', () => {
    render({ surveyTitle: 'Encuesta Diagnóstica', title: 'Título Secundario' });

    const titleEl = host.querySelector('.survey-main-title');
    expect(titleEl?.textContent?.trim()).toBe('Encuesta Diagnóstica');
  });

  it('falls back to title when surveyTitle is empty', () => {
    render({ surveyTitle: '', title: 'Título Alternativo' });

    const titleEl = host.querySelector('.survey-main-title');
    expect(titleEl?.textContent?.trim()).toBe('Título Alternativo');
  });

  it('falls back to i18n default when both surveyTitle and title are empty', () => {
    render({ surveyTitle: '', title: '' });

    const titleEl = host.querySelector('.survey-main-title');
    expect(titleEl?.textContent?.trim()).toBeTruthy();
  });

  it('renders anonymity guarantee callout', () => {
    render({});

    const callout = host.querySelector('generic-callout');
    expect(callout).not.toBeNull();
    expect(callout?.getAttribute('tone')).toBe('info');
  });
});
