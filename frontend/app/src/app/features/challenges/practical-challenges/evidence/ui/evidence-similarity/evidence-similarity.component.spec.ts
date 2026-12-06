import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';

import { provideSpanishI18n } from '../../../../../../core/i18n/i18n-testing';
import { EvidenceSimilarityComponent } from './evidence-similarity.component';

describe('EvidenceSimilarityComponent', () => {
  let fixture: ComponentFixture<EvidenceSimilarityComponent>;
  let http: HttpTestingController;
  const url = '/api/practical-challenge/assessment/attempts/a1/similarity';

  const settle = async (): Promise<void> => {
    for (let round = 0; round < 3; round++) {
      TestBed.tick();
      await new Promise<void>(resolve => setTimeout(resolve, 0));
    }
    fixture.detectChanges();
  };

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting(), provideSpanishI18n()],
    });
    fixture = TestBed.createComponent(EvidenceSimilarityComponent);
    http = TestBed.inject(HttpTestingController);
    fixture.componentRef.setInput('attemptId', 'a1');
  });
  afterEach(() => {
    try {
      http.verify({ ignoreCancelled: true });
    } finally {
      fixture.destroy();
      TestBed.resetTestingModule();
    }
  });

  const answer = async (body: object): Promise<HTMLElement> => {
    fixture.detectChanges();
    TestBed.tick();
    http.expectOne(url).flush(body);
    await settle();
    return fixture.nativeElement as HTMLElement;
  };

  it('always says it is a comparison to read and not an alert', async () => {
    const root = await answer({
      attemptId: 'a1',
      status: 'DONE',
      algorithmVersion: 'winnow-v1',
      pairs: [],
    });
    expect(root.querySelector('[role="note"]')?.textContent).toContain('no una alerta');
  });

  it('shows each pair with its percentage and the shared fragments side by side', async () => {
    const root = await answer({
      attemptId: 'a1',
      status: 'DONE',
      algorithmVersion: 'winnow-v1',
      pairs: [
        {
          otherAttemptId: 'a2',
          otherStudentId: 'ana',
          score: 0.826,
          computedAt: '2026-10-30T12:00:00Z',
          fragments: [
            {
              fileA: 'A.java',
              startLineA: 1,
              endLineA: 4,
              fileB: 'B.java',
              startLineB: 10,
              endLineB: 13,
              snippetA: 'int a = 1;',
              snippetB: null,
            },
          ],
        },
      ],
    });
    expect(root.textContent).toContain('Otro alumno del curso');
    expect(root.textContent).not.toContain('ana');
    expect(root.textContent).toContain('83 % de similitud');
    expect(root.textContent).toContain('1 fragmento coincidente');
    expect(root.textContent).toContain('Este intento');
    expect(root.textContent).toContain('El otro intento');
    expect(root.textContent).toContain('El texto de este fragmento no está disponible.');
  });

  it('names the other student from the roster of the course, never by id', async () => {
    fixture.componentRef.setInput('cohortId', 'c1');
    fixture.detectChanges();
    TestBed.tick();
    http.expectOne(url).flush({
      attemptId: 'a1',
      status: 'DONE',
      algorithmVersion: 'winnow-v1',
      pairs: [
        {
          otherAttemptId: 'a2',
          otherStudentId: 'u-ana',
          score: 0.5,
          computedAt: '2026-10-30T12:00:00Z',
          fragments: [],
        },
      ],
    });
    http
      .expectOne(request => request.url.includes('/course-cohorts/c1/participants'))
      .flush({
        page: 0,
        totalPages: 1,
        content: [{ userId: 'u-ana', fullName: 'Ana Pérez' }],
      });
    await settle();
    const text = (fixture.nativeElement as HTMLElement).textContent;
    expect(text).toContain('Ana Pérez');
    expect(text).not.toContain('u-ana');
  });

  it('explains what the comparison really looks at', async () => {
    const root = await answer({
      attemptId: 'a1',
      status: 'DONE',
      algorithmVersion: 'winnow-v1',
      pairs: [],
    });
    expect(root.textContent).toContain('Qué compara realmente');
    // winnow-v2 (33c7185084): only long stretches in the same order count, not the structure.
    expect(root.textContent).toContain(
      'Solo cuentan los tramos largos que coinciden en el mismo orden',
    );
    expect(root.textContent).not.toContain('coeficiente de Dice');
  });

  it("says an empty result does not prove the work is the student's own", async () => {
    const root = await answer({
      attemptId: 'a1',
      status: 'DONE',
      algorithmVersion: 'winnow-v1',
      pairs: [],
    });
    expect(root.textContent).toContain('No se encontraron entregas parecidas');
    expect(root.textContent).toContain('no prueba');
  });

  it('tells apart a comparison that never ran from one that found nothing', async () => {
    const root = await answer({
      attemptId: 'a1',
      status: 'NOT_REGISTERED',
      algorithmVersion: 'winnow-v1',
      pairs: [],
    });
    expect(root.textContent).toContain('Todavía no se comparó este intento');
    expect(root.textContent).not.toContain('No se encontraron entregas parecidas');
  });

  it('offers a retry when the read fails', async () => {
    fixture.detectChanges();
    TestBed.tick();
    http.expectOne(url).flush('boom', { status: 500, statusText: 'Server Error' });
    await settle();
    const root = fixture.nativeElement as HTMLElement;
    expect(root.textContent).toContain('No se pudo cargar esta información');
    expect(root.querySelector('generic-empty-state generic-button')).not.toBeNull();
  });

  const fragment = {
    fileA: 'A.java',
    startLineA: 1,
    endLineA: 4,
    fileB: 'B.java',
    startLineB: 10,
    endLineB: 13,
    snippetA: 'int a = 1;',
    snippetB: 'int b = 1;',
  };

  const pair = (
    otherAttemptId: string,
    otherStudentId: string,
    extra: Record<string, unknown> = {},
  ): Record<string, unknown> => ({
    otherAttemptId,
    otherStudentId,
    score: 0.9,
    computedAt: '2026-10-30T12:00:00Z',
    fragments: [],
    ...extra,
  });

  it('groupsThePairsOfOneStudentInOneCard', async () => {
    const root = await answer({
      attemptId: 'a1',
      status: 'DONE',
      algorithmVersion: 'winnow-v2',
      pairs: [
        pair('a2', 'u-fede', { otherAttemptOrdinal: 2 }),
        pair('a3', 'u-fede', { otherAttemptOrdinal: 1, score: 0.7 }),
      ],
    });

    expect(root.querySelectorAll('generic-card').length).toBe(1);
    const text = root.textContent ?? '';
    expect(text).toContain('Intento 1');
    expect(text).toContain('Intento 2');
    expect(text.indexOf('Intento 1')).toBeLessThan(text.indexOf('Intento 2'));
    // The card carries the highest score of the student.
    expect(text).toContain('90 % de similitud');
  });

  it('labelsEachSideWithStudentAndAttempt', async () => {
    fixture.componentRef.setInput('cohortId', 'c1');
    fixture.componentRef.setInput('ownerName', 'Docente Ejemplo');
    fixture.componentRef.setInput('attemptNumber', 2);
    fixture.detectChanges();
    TestBed.tick();
    http.expectOne(url).flush({
      attemptId: 'a1',
      status: 'DONE',
      algorithmVersion: 'winnow-v2',
      pairs: [pair('a2', 'u-alumno1', { otherAttemptOrdinal: 1, fragments: [fragment] })],
    });
    http
      .expectOne(request => request.url.includes('/course-cohorts/c1/participants'))
      .flush({
        page: 0,
        totalPages: 1,
        content: [{ userId: 'u-alumno1', fullName: 'Ramiro Reyna' }],
      });
    await settle();

    const text = (fixture.nativeElement as HTMLElement).textContent ?? '';
    expect(text).toContain('Ramiro Reyna · intento 1');
    expect(text).toContain('Docente Ejemplo · intento 2');
  });

  it('showsTheLevelAsWords', async () => {
    const root = await answer({
      attemptId: 'a1',
      status: 'DONE',
      algorithmVersion: 'winnow-v2',
      pairs: [
        pair('a2', 'u-1', { level: 'HIGH' }),
        pair('a3', 'u-2', { level: 'MEDIUM' }),
        pair('a4', 'u-3', { level: 'LOW' }),
      ],
    });

    const text = root.textContent ?? '';
    expect(text).toContain('Nivel: Alto');
    expect(text).toContain('Nivel: Medio');
    expect(text).toContain('Nivel: Bajo');
  });

  it('pluralizesFragments', async () => {
    const root = await answer({
      attemptId: 'a1',
      status: 'DONE',
      algorithmVersion: 'winnow-v2',
      pairs: [
        pair('a2', 'u-1', { fragments: [fragment] }),
        pair('a3', 'u-2', { fragments: [fragment, fragment] }),
      ],
    });

    const text = root.textContent ?? '';
    expect(text).toContain('1 fragmento coincidente');
    expect(text).toContain('2 fragmentos coincidentes');
  });
});
