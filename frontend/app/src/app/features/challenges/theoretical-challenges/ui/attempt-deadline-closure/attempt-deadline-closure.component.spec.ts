import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { expect, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import {
  AttemptDeadlineClosureComponent,
  DeadlineClosurePhase,
} from './attempt-deadline-closure.component';

describe('AttemptDeadlineClosureComponent', () => {
  let fixture: ComponentFixture<AttemptDeadlineClosureComponent>;
  let element: HTMLElement;

  const render = (
    phase: DeadlineClosurePhase,
    inputs: { courseLink?: string | null; canViewResult?: boolean } = {},
  ): void => {
    fixture = TestBed.createComponent(AttemptDeadlineClosureComponent);
    fixture.componentRef.setInput('phase', phase);
    fixture.componentRef.setInput('attemptsLink', '/attempts');
    fixture.componentRef.setInput('courseLink', inputs.courseLink ?? null);
    fixture.componentRef.setInput('canViewResult', inputs.canViewResult ?? false);
    fixture.detectChanges();
    element = fixture.nativeElement as HTMLElement;
  };

  const title = (): string => element.querySelector('.closure-title')?.textContent?.trim() ?? '';

  const buttonLabelled = (text: string): HTMLElement | undefined =>
    [...element.querySelectorAll<HTMLElement>('generic-button, a[genericButton]')].find(button =>
      button.textContent?.includes(text),
    );

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [AttemptDeadlineClosureComponent],
      providers: [provideSpanishI18n(), provideRouter([])],
    });
  });

  afterEach(() => {
    fixture?.destroy();
    vi.restoreAllMocks();
  });

  it('says the time is up and that the answers saved before the deadline are being submitted', () => {
    render('closingSubmit');

    expect(title()).toBe('Se terminó el tiempo');
    expect(element.textContent).toContain(
      'Estamos entregando las respuestas que guardaste antes del plazo.',
    );
    expect(buttonLabelled('Volver a consultar')).toBeUndefined();
  });

  it('says the attempt is being closed without a submission when the engine closes it', () => {
    render('closingClose');

    expect(title()).toBe('Se terminó el tiempo');
    expect(element.textContent).toContain('Estamos cerrando tu intento sin entrega.');
  });

  it('says it is still confirming the closing, and asks again on retry', () => {
    render('confirming');
    const retry = vi.fn();
    fixture.componentInstance.retry.subscribe(retry);

    expect(title()).toBe('Confirmando el cierre');
    const button = buttonLabelled('Volver a consultar');
    expect(button).toBeDefined();
    button?.click();

    expect(retry).toHaveBeenCalledTimes(1);
  });

  it('says the attempt was submitted, and that the result is still being graded under review', () => {
    render('underReview');

    expect(title()).toBe('Tu intento se entregó');
    expect(element.textContent).toContain('Tu resultado todavía está en corrección.');
  });

  it('offers the result of a graded attempt, and hides the offer once it is open', () => {
    render('graded', { canViewResult: true });
    const viewResult = vi.fn();
    fixture.componentInstance.viewResult.subscribe(viewResult);

    expect(title()).toBe('Tu intento se entregó');
    buttonLabelled('Ver resultado')?.click();
    expect(viewResult).toHaveBeenCalledTimes(1);

    fixture.componentRef.setInput('canViewResult', false);
    fixture.detectChanges();
    expect(buttonLabelled('Ver resultado')).toBeUndefined();
  });

  it('says the attempt was closed without a submission, with no grade', () => {
    render('closed');

    expect(title()).toBe('El intento se cerró sin entrega');
    expect(element.textContent).toContain(
      'Empezaste este intento y se terminó el tiempo antes de entregarlo. Quedó cerrado sin entrega: tus respuestas no se corrigen y el intento no tiene nota.',
    );
  });

  it('offers the course when there is one, and always the list of attempts', () => {
    render('closed', { courseLink: '/courses/c1/general' });

    expect(buttonLabelled('Volver al curso')).toBeDefined();
    expect(buttonLabelled('Volver a mis intentos')).toBeDefined();
  });

  it('leaves out the course when the attempt has none', () => {
    render('closed');

    expect(buttonLabelled('Volver al curso')).toBeUndefined();
    expect(buttonLabelled('Volver a mis intentos')).toBeDefined();
  });

  it('moves the focus to its title, so the screen is announced', () => {
    render('closingSubmit');

    fixture.componentInstance.focus();

    expect(document.activeElement).toBe(element.querySelector('.closure-title'));
  });
});
