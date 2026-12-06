import { provideHttpClient } from '@angular/common/http';
import {
  HttpTestingController,
  provideHttpClientTesting,
  TestRequest,
} from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { environment } from '../../../../../environments/environment';
import { RegionalFormatService } from '../../../../core/format';
import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { CourseChallengeCalibration } from '../../data-access/course-challenges.models';
import { CourseChallengesSectionComponent } from './course-challenges-section.component';

const HUB = ['/courses', 'c1', 'ai-consumption', 'calibration'];

const wire = (over: Partial<CourseChallengeCalibration>): CourseChallengeCalibration => ({
  challenge_id: 'r',
  governing: 'INHERITS',
  course_calibration_newer: false,
  copilot_session_active: false,
  ...over,
});

const CHALLENGES: CourseChallengeCalibration[] = [
  wire({ challenge_id: 'hereda' }),
  wire({ challenge_id: 'propia', governing: 'OWN', calibration_run_id: 'run-1', state: 'PASSED' }),
  wire({
    challenge_id: 'congelada',
    governing: 'FROZEN',
    frozen_at: '2026-10-20T14:30:00Z',
  }),
  wire({ challenge_id: 'nueva', governing: 'OWN', course_calibration_newer: true }),
  wire({ challenge_id: 'sesion', copilot_session_active: true }),
];
const TITLES = {
  data: [
    { challengeId: 'hereda', title: 'Calculadora' },
    { challengeId: 'propia', title: 'Parser' },
    { challengeId: 'congelada', title: 'Cajero' },
    { challengeId: 'nueva', title: 'Cola' },
    { challengeId: 'sesion', title: 'Árbol' },
  ],
};

describe('CourseChallengesSectionComponent', () => {
  let fixture: ComponentFixture<CourseChallengesSectionComponent>;
  let http: HttpTestingController;
  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const cards = (): HTMLElement[] => [...host().querySelectorAll<HTMLElement>('.challenge')];
  const card = (name: string): HTMLElement =>
    cards().find(item => item.querySelector('.challenge-name')?.textContent?.trim() === name)!;

  const create = (canAuthor = true): void => {
    fixture = TestBed.createComponent(CourseChallengesSectionComponent);
    fixture.componentRef.setInput('courseId', 'c1');
    fixture.componentRef.setInput('hubLink', HUB);
    fixture.componentRef.setInput('canAuthor', canAuthor);
    fixture.detectChanges();
  };
  const challengesRequest = (): TestRequest =>
    http.expectOne('/api/llm/courses/c1/calibration/challenges');
  const titlesRequest = (): TestRequest =>
    http.expectOne(`${environment.apiUrl}/roadmap/courses/c1/challenges`);
  const answer = async (): Promise<void> => {
    challengesRequest().flush({ challenges: CHALLENGES });
    titlesRequest().flush(TITLES);
    await fixture.whenStable();
    fixture.detectChanges();
  };

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [CourseChallengesSectionComponent],
      providers: [
        provideSpanishI18n(),
        provideRouter([]),
        provideHttpClient(),
        provideHttpClientTesting(),
      ],
    });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('shows a loading state until the server answers', async () => {
    create();
    expect(host().querySelector('[aria-busy="true"]')).not.toBeNull();
    expect(cards()).toHaveLength(0);
    await answer();
    expect(host().querySelector('[aria-busy="true"]')).toBeNull();
  });

  it('lists each challenge by name, in the language of the teacher', async () => {
    create();
    await answer();
    expect(host().querySelector('h3')?.textContent).toContain('Desafíos del curso');
    expect(cards().map(item => item.querySelector('.challenge-name')?.textContent?.trim())).toEqual(
      ['Árbol', 'Cajero', 'Calculadora', 'Cola', 'Parser'],
    );
  });

  it('says whose calibration grades each challenge', async () => {
    create();
    await answer();
    expect(card('Calculadora').querySelector('.governing')?.textContent).toContain(
      'Usa la calibración del curso',
    );
    expect(card('Parser').querySelector('.governing')?.textContent).toContain(
      'Tiene calibración propia',
    );
    expect(card('Cajero').querySelector('.governing')?.textContent).toContain(
      'Congelada desde el primer intento (no cambia aunque recalibres)',
    );
  });

  it('explains on a frozen challenge that a new calibration does not replace the frozen one', async () => {
    create();
    await answer();
    expect(card('Cajero').querySelector('.note')?.textContent).toContain(
      'no reemplaza a la que ya calificó a los alumnos',
    );
    expect(card('Parser').querySelector('.note')).toBeNull();
  });

  it('says when a frozen challenge was frozen, with the date format of the panel', async () => {
    create();
    await answer();
    const regional = TestBed.inject(RegionalFormatService);
    const frozenAt = card('Cajero').querySelector('.frozen-at')?.textContent?.trim();
    expect(frozenAt).toBe(`Congelada el ${regional.dateTime('2026-10-20T14:30:00Z')}`);
    for (const name of ['Calculadora', 'Parser', 'Cola', 'Árbol']) {
      expect(card(name).querySelector('.frozen-at')).toBeNull();
    }
  });

  it('shows no date for a frozen challenge whose date the server did not send', async () => {
    create();
    challengesRequest().flush({
      challenges: [wire({ challenge_id: 'congelada', governing: 'FROZEN', frozen_at: null })],
    });
    titlesRequest().flush(TITLES);
    await fixture.whenStable();
    fixture.detectChanges();
    expect(card('Cajero').querySelector('.note')).not.toBeNull();
    expect(card('Cajero').querySelector('.frozen-at')).toBeNull();
  });

  it('warns only when the course rubric is newer, and changes nothing by itself', async () => {
    create();
    await answer();
    expect(card('Cola').textContent).toContain(
      'La rúbrica del curso es más nueva que la de este desafío',
    );
    for (const name of ['Calculadora', 'Parser', 'Cajero', 'Árbol']) {
      expect(card(name).textContent).not.toContain('más nueva');
    }
    http.expectNone(() => true);
  });

  it('opens the assistant on that challenge', async () => {
    create();
    await answer();
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    const action = card('Parser').querySelector<HTMLButtonElement>('.challenge-action')!;
    expect(action.textContent).toContain('Calibrar con el asistente');
    action.click();
    expect(navigate).toHaveBeenCalledWith([...HUB, 'assistant'], {
      queryParams: { challengeId: 'propia' },
    });
  });

  it('continues the conversation when the challenge already has an open session', async () => {
    create();
    await answer();
    const action = card('Árbol').querySelector<HTMLButtonElement>('.challenge-action')!;
    expect(action.textContent).toContain('Continuar con el asistente');
    expect(card('Árbol').textContent).toContain('Conversación en curso');
    expect(card('Parser').textContent).not.toContain('Continuar con el asistente');
  });

  it('does not offer the assistant without write access', async () => {
    create(false);
    await answer();
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    const action = card('Parser').querySelector<HTMLButtonElement>('.challenge-action')!;
    expect(action.disabled).toBe(true);
    action.click();
    expect(navigate).not.toHaveBeenCalled();
  });

  it('calls a challenge nobody names "Desafío sin nombre"', async () => {
    create();
    challengesRequest().flush({ challenges: [wire({ challenge_id: 'x' })] });
    titlesRequest().flush({ data: [] });
    await fixture.whenStable();
    fixture.detectChanges();
    expect(card('Desafío sin nombre')).toBeDefined();
  });

  it('still lists the challenges, unnamed, when Roadmap fails', async () => {
    create();
    challengesRequest().flush({ challenges: [wire({ challenge_id: 'x' })] });
    titlesRequest().flush(null, { status: 503, statusText: 'Service Unavailable' });
    await fixture.whenStable();
    fixture.detectChanges();
    expect(cards()).toHaveLength(1);
    expect(host().textContent).not.toContain('No pudimos cargar');
  });

  it('says the course has no challenges yet', async () => {
    create();
    challengesRequest().flush({ challenges: [] });
    titlesRequest().flush({ data: [] });
    await fixture.whenStable();
    fixture.detectChanges();
    expect(host().textContent).toContain('Este curso todavía no tiene desafíos');
    expect(cards()).toHaveLength(0);
  });

  it('shows its own failure and asks again on retry', async () => {
    create();
    challengesRequest().flush({ code: 'X' }, { status: 500, statusText: 'Server Error' });
    titlesRequest().flush({ data: [] });
    await fixture.whenStable();
    fixture.detectChanges();
    expect(host().textContent).toContain('No pudimos cargar los desafíos del curso');
    expect(host().textContent).not.toContain('Este curso todavía no tiene desafíos');

    const retry = [...host().querySelectorAll<HTMLButtonElement>('button')].find(button =>
      button.textContent?.includes('Reintentar'),
    )!;
    retry.click();
    TestBed.tick();
    challengesRequest().flush({ challenges: CHALLENGES });
    await fixture.whenStable();
    fixture.detectChanges();
    expect(cards()).toHaveLength(5);
  });
});
