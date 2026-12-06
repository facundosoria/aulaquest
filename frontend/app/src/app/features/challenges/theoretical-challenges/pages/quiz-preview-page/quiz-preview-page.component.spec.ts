import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import {
  BreadcrumbService,
  PageCrumb,
  ParentCrumb,
} from '../../../../../core/layout/breadcrumb/breadcrumb.service';
import { HttpErrorResponse } from '@angular/common/http';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { ActivatedRoute, convertToParamMap, provideRouter } from '@angular/router';
import { it, vi } from 'vitest';
import { ApiError } from '../../../../../core/models/problem-details.model';

import { TeacherContent } from '../../data-access/content-catalog.models';
import { TeacherContentViewService } from '../../data-access/teacher-content-view.service';
import { TheoryQuestionViewComponent } from '../../ui/theory-question-view/theory-question-view.component';
import { QuizPreviewPageComponent } from './quiz-preview-page.component';

describe('QuizPreviewPageComponent', () => {
  const contentValue = signal<TeacherContent | undefined>(undefined);
  const contentLoading = signal(false);
  const contentError = signal<Error | undefined>(undefined);

  const viewFn = vi.fn();

  const serviceStub = {
    content: {
      value: contentValue,
      isLoading: contentLoading,
      error: contentError,
      reload: vi.fn(),
    },
    view: viewFn,
  };

  const render = (): {
    fixture: ComponentFixture<QuizPreviewPageComponent>;
    component: QuizPreviewPageComponent;
  } => {
    // We must provide the bound input `contentId` via componentRef.setInput
    const fixture = TestBed.createComponent(QuizPreviewPageComponent);
    fixture.componentRef.setInput('contentId', 'c123');
    fixture.detectChanges();
    return { fixture, component: fixture.componentInstance };
  };

  beforeEach(() => {
    contentValue.set(undefined);
    contentLoading.set(false);
    contentError.set(undefined);
    viewFn.mockClear();
    serviceStub.content.reload.mockClear();

    TestBed.configureTestingModule({
      providers: [
        provideSpanishI18n(),
        provideRouter([]),
        { provide: TeacherContentViewService, useValue: serviceStub },
      ],
    });
  });

  it('renders questions via TheoryQuestionViewComponent and hides correct answers (vista previa sin clave)', () => {
    // Arrange: Mock backend response containing a multiple choice question (the payload comes with NO correct answer from the backend side usually, but we test that we pass it transparently to the view)
    contentValue.set({
      contentId: 'c123',
      questions: [
        {
          itemVersionId: 42,
          type: 'MULTIPLE_CHOICE',
          statement: 'Cuanto es 2+2?',
          points: 100,
          payload: { options: ['3', '4', '5'] },
          criterion: null,
        },
      ],
    });

    // Act
    const { fixture } = render();

    // Assert
    expect(viewFn).toHaveBeenCalledWith('c123');

    // Verify it renders the question component
    const questionViews = fixture.debugElement.queryAll(By.directive(TheoryQuestionViewComponent));
    expect(questionViews.length).toBe(1);

    const questionInstance = questionViews[0].componentInstance as TheoryQuestionViewComponent;
    expect(questionInstance.statement()).toBe('Cuanto es 2+2?');
    expect(questionInstance.type()).toBe('MULTIPLE_CHOICE');

    // We expect the payload is passed verbatim to the child component
    // The requirement "vista previa sin clave" implies the child component doesn't get correct answers,
    // and that the payload is passed as is from the backend (which also strips it).
    expect(questionInstance.payload()).toEqual({ options: ['3', '4', '5'] });
  });

  it('shows every option that scores in a weighted question, with its weight', () => {
    contentValue.set({
      contentId: 'c123',
      questions: [
        {
          itemVersionId: 42,
          type: 'MULTIPLE_CHOICE',
          statement: 'Cuanto es 2+2?',
          points: 100,
          payload: { options: ['3', '4', '5'] },
          criterion: { correctIndex: 0, weights: [50, 50, 0] },
        },
        {
          itemVersionId: 43,
          type: 'MULTIPLE_CHOICE',
          statement: 'Importada',
          points: 100,
          payload: { options: ['a', 'b', 'c'] },
          criterion: { weights: [0, 100, 0] },
        },
      ],
    });
    const { fixture, component } = render();
    component.showKey.set(true);
    fixture.detectChanges();

    const keys = (fixture.nativeElement as HTMLElement).querySelectorAll('.answer-key');
    expect(keys[0].textContent).toContain('3 (50 %)');
    expect(keys[0].textContent).toContain('4 (50 %)');
    expect(keys[0].textContent).not.toContain('5 (');
    expect(keys[1].textContent).toContain('b (100 %)');
    expect(keys[1].querySelector('.answer-key-none')).toBeNull();
  });

  it('hides the keys by default and shows each one, or none, with the switch on', () => {
    contentValue.set({
      contentId: 'c123',
      questions: [
        {
          itemVersionId: 42,
          type: 'MULTIPLE_CHOICE',
          statement: 'Cuanto es 2+2?',
          points: 100,
          payload: { options: ['3', '4', '5'] },
          criterion: { correctIndex: 1 },
        },
        {
          itemVersionId: 43,
          type: 'SHORT_ANSWER',
          statement: 'Capital de Francia?',
          points: 0,
          payload: null,
          criterion: null,
        },
      ],
    });
    const { fixture, component } = render();
    const host = fixture.nativeElement as HTMLElement;

    expect(component.showKey()).toBe(false);
    expect(host.querySelector('.answer-key')).toBeNull();
    expect(host.textContent).toContain('Así lo va a ver el alumno');

    component.showKey.set(true);
    fixture.detectChanges();

    const keys = host.querySelectorAll('.answer-key');
    expect(keys.length).toBe(2);
    expect(keys[0].textContent).toContain('4');
    expect(keys[1].querySelector('.answer-key-none')?.textContent).toContain(
      'Sin clave disponible',
    );
    expect(host.textContent).toContain('Vista del profesor');
  });

  it('says the content has no questions instead of an empty page', () => {
    contentValue.set({ contentId: 'c123', questions: [] });

    const { fixture } = render();
    const empty = (fixture.nativeElement as HTMLElement).querySelector('generic-empty-state');

    expect(empty?.textContent).toContain('Sin preguntas');
    expect(empty?.textContent).toContain('Este contenido todavía no tiene preguntas para mostrar.');
    expect((fixture.nativeElement as HTMLElement).querySelector('.questions')).toBeNull();
  });

  it('does not say the content is empty while it has questions or has not answered yet', () => {
    const { fixture } = render();
    const host = fixture.nativeElement as HTMLElement;

    expect(host.querySelector('generic-empty-state')).toBeNull();

    contentValue.set({
      contentId: 'c123',
      questions: [
        {
          itemVersionId: 42,
          type: 'MULTIPLE_CHOICE',
          statement: 'Cuanto es 2+2?',
          points: 100,
          payload: { options: ['3', '4', '5'] },
          criterion: null,
        },
      ],
    });
    fixture.detectChanges();

    expect(host.querySelector('generic-empty-state')).toBeNull();
  });

  it('shows a contextual error without inferring the cause of an unknown load failure', () => {
    contentError.set(new Error('Not found'));
    const { fixture } = render();

    const callout = (fixture.nativeElement as HTMLElement).querySelector('generic-callout');
    expect(callout).toBeTruthy();
    expect(callout?.textContent).toContain('No pudimos cargar la vista previa. Volvé a intentar.');
  });

  it.each([
    [403, 'No tenés permiso para abrir la vista previa'],
    [404, 'no está disponible para abrir su vista previa'],
    [500, 'No pudimos cargar la vista previa'],
  ])(
    'explains a resource cause with status %s without exposing its diagnostic text',
    (status, expected) => {
      contentError.set(
        new Error('Resource failed', {
          cause: new HttpErrorResponse({ status, error: { detail: 'SQL exception secret-id' } }),
        }),
      );
      const { fixture } = render();
      const message = (fixture.nativeElement as HTMLElement).textContent ?? '';
      expect(message).toContain(expected);
      expect(message).not.toContain('SQL exception');
      expect(message).not.toContain('no es tuyo');
    },
  );

  it('lets the reader retry the failed preview query', () => {
    contentError.set(new Error('Resource failed'));
    const { fixture } = render();
    const retry = [...(fixture.nativeElement as HTMLElement).querySelectorAll('button')].find(
      button => button.textContent?.includes('Reintentar'),
    );
    expect(retry).toBeTruthy();
    retry?.click();
    expect(serviceStub.content.reload).toHaveBeenCalledTimes(1);
  });

  it('reads an interceptor error wrapped by the resource without exposing its unavailable resource', () => {
    contentError.set(
      new Error('Resource failed', {
        cause: new ApiError(
          {
            type: 'about:blank',
            title: 'Internal missing resource',
            status: 404,
            detail: 'SQL exception secret-id',
            instance: '',
            requestId: '',
          },
          null,
        ),
      }),
    );
    const { fixture } = render();
    const message = (fixture.nativeElement as HTMLElement).textContent ?? '';
    expect(message).toContain('no está disponible para abrir su vista previa');
    expect(message).not.toContain('SQL exception');
    expect(message).not.toContain('secret-id');
    expect(message).not.toContain('Internal missing resource');
  });

  describe('points in the scale of the content (HU71, CA5)', () => {
    const withPoints = (gradeScale?: 10 | 100): TeacherContent => ({
      contentId: 'c123',
      questions: [
        {
          itemVersionId: 42,
          type: 'TRUE_FALSE',
          statement: 'Java compila a bytecode',
          points: 25,
          payload: {},
          criterion: null,
        },
      ],
      gradeScale,
    });

    const shownText = (fixture: ComponentFixture<QuizPreviewPageComponent>): string =>
      (fixture.nativeElement as HTMLElement).textContent?.replace(/\s+/g, ' ') ?? '';

    it('shows each question on 10 when the professor chose a scale of 10', () => {
      contentValue.set(withPoints(10));

      expect(shownText(render().fixture)).toContain('2,50 pts');
    });

    it('shows each question on 100 for a content without a scale (CA3)', () => {
      contentValue.set(withPoints());

      expect(shownText(render().fixture)).toContain('25,00 pts');
    });
  });

  it('says how many questions each student gets when the quiz draws them', () => {
    contentValue.set({
      contentId: 'c123',
      questions: [3, 4, 5].map(itemVersionId => ({
        itemVersionId,
        type: 'TRUE_FALSE',
        statement: `Pregunta ${itemVersionId}`,
        points: 10,
        payload: {},
        criterion: null,
        drawRule: 1,
      })),
      drawRules: [{ rule: 1, drawCount: 2 }],
    });

    const { fixture } = render();

    expect(
      (fixture.nativeElement as HTMLElement).querySelector('.draw-note')?.textContent,
    ).toContain('Se sortean 2 de 3 preguntas por alumno.');
  });

  it('says nothing about a draw for a quiz of fixed questions', () => {
    contentValue.set({
      contentId: 'c123',
      questions: [
        {
          itemVersionId: 3,
          type: 'TRUE_FALSE',
          statement: 'Fija',
          points: 100,
          payload: {},
          criterion: null,
        },
      ],
    });

    const { fixture } = render();

    expect((fixture.nativeElement as HTMLElement).querySelector('.draw-note')).toBeNull();
  });

  describe('the way back', () => {
    const cohortId = '80673be8-e9a8-4e93-a833-1228df0cfb4c';

    /** Renders the page as the link that brought the professor here made it, and answers its parent crumb. */
    function crumbFor(query: Record<string, string>): PageCrumb | null | undefined {
      TestBed.configureTestingModule({
        providers: [
          {
            provide: ActivatedRoute,
            useValue: { snapshot: { queryParamMap: convertToParamMap(query) } },
          },
        ],
      });
      let parent: (() => ParentCrumb) | undefined;
      vi.spyOn(TestBed.inject(BreadcrumbService), 'bindParentCrumb').mockImplementation(answer => {
        parent = answer;
      });
      const fixture = TestBed.createComponent(QuizPreviewPageComponent);
      fixture.componentRef.setInput('contentId', 'c123');
      for (const key of ['challengeId', 'from']) {
        if (query[key]) fixture.componentRef.setInput(key, query[key]);
      }
      fixture.detectChanges();
      return parent?.() as PageCrumb | null | undefined;
    }

    it('goes back to the history of the quiz it was opened from, with its course', () => {
      const crumb = crumbFor({ from: 'history', challengeId: 'ch-1', courseCohortId: cohortId });

      expect(crumb?.label).toBe('Historial del cuestionario');
      expect(crumb?.path).toBe(`/challenges/theoretical/history/ch-1?courseCohortId=${cohortId}`);
    });

    it('goes back to the editor when the editor opened it', () => {
      const crumb = crumbFor({ from: 'editor', challengeId: 'ch-1', courseCohortId: cohortId });

      expect(crumb?.label).toBe('Mi cuestionario');
      expect(crumb?.path).toBe(
        `/challenges/theoretical/authoring/ch-1?edit=1&courseCohortId=${cohortId}`,
      );
    });

    it('keeps the route crumb when the link says nothing about where it came from', () => {
      expect(crumbFor({})).toBeNull();
    });

    it('keeps the route crumb when the origin is not one the page knows', () => {
      expect(crumbFor({ from: 'elsewhere', challengeId: 'ch-1' })).toBeNull();
    });
  });
});
