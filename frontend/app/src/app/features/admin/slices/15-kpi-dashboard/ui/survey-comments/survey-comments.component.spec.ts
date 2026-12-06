import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { GenericPagination, GenericViewToggle } from '@2026-p4-fe/ui';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import { provideSpanishI18n } from '../../../../../../core/i18n/i18n-testing';
import { DEFAULT_PAGE_SIZE_STORAGE_KEY } from '../../../../../../core/pagination';
import { DEFAULT_VIEW_MODE_STORAGE_KEY } from '../../../../../../core/utils/persisted-view-mode.util';
import { SurveyComment } from '../../data-access/survey-comments.models';
import {
  SURVEY_COMMENTS_PAGE_SIZE_KEY,
  SURVEY_COMMENTS_VIEW_KEY,
  SurveyCommentsComponent,
} from './survey-comments.component';

const QUESTION = '¿Qué mejorarías de la cursada?';

const COMMENTS: SurveyComment[] = [
  { questionText: QUESTION, text: 'Más ejemplos en clase.' },
  { questionText: QUESTION, text: 'Los trabajos prácticos estuvieron muy bien.' },
];

const manyComments = (count: number): SurveyComment[] =>
  Array.from({ length: count }, (_, index) => ({
    questionText: QUESTION,
    text: `Opinión ${index + 1}`,
  }));

describe('SurveyCommentsComponent', () => {
  let fixture: ComponentFixture<SurveyCommentsComponent>;

  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const text = (): string => host().textContent ?? '';
  const button = (label: string): HTMLButtonElement | undefined =>
    Array.from(host().querySelectorAll<HTMLButtonElement>('button')).find(candidate =>
      (candidate.textContent ?? '').includes(label),
    );
  const toggleButtons = (): HTMLButtonElement[] =>
    Array.from(host().querySelectorAll<HTMLButtonElement>('generic-view-toggle button'));
  const pagination = (): GenericPagination | null =>
    (fixture.debugElement.query(By.directive(GenericPagination))?.componentInstance as
      GenericPagination | undefined) ?? null;

  /** Mounts the block in the state given; the rest stays as an idle block that already loaded. */
  function setup(state: {
    comments?: SurveyComment[];
    hasError?: boolean;
    loaded?: boolean;
  }): void {
    fixture = TestBed.createComponent(SurveyCommentsComponent);
    fixture.componentRef.setInput('comments', state.comments ?? []);
    fixture.componentRef.setInput('hasError', state.hasError ?? false);
    fixture.componentRef.setInput('loaded', state.loaded ?? true);
    fixture.detectChanges();
  }

  beforeEach(async () => {
    localStorage.clear();
    await TestBed.configureTestingModule({
      imports: [SurveyCommentsComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();
  });

  afterEach(() => {
    localStorage.clear();
  });

  it('shows each comment as a card item in cards view by default', () => {
    setup({ comments: COMMENTS });

    const items = Array.from(host().querySelectorAll('.comment-card-item .comment-text')).map(
      item => item.textContent?.trim(),
    );
    expect(items).toEqual([
      'Más ejemplos en clase.',
      'Los trabajos prácticos estuvieron muy bien.',
    ]);
    expect(host().querySelectorAll('generic-list-item')).toHaveLength(0);
  });

  it('keeps each answer associated with its own question in cards and list views', () => {
    const comments = [
      { questionText: 'Question A', text: 'Answer A' },
      { questionText: 'Question B', text: 'Answer B' },
    ];
    setup({ comments });
    for (const [index, item] of Array.from(
      host().querySelectorAll('.comment-card-item'),
    ).entries()) {
      expect(item.textContent).toContain(comments[index].questionText);
      expect(item.textContent).toContain(comments[index].text);
    }
    toggleButtons()[1].click();
    fixture.detectChanges();
    for (const [index, item] of Array.from(
      host().querySelectorAll('generic-list-item'),
    ).entries()) {
      expect(item.textContent).toContain(comments[index].questionText);
      expect(item.textContent).toContain(comments[index].text);
    }
  });

  it('switches between cards and list views and remembers the choice', () => {
    setup({ comments: COMMENTS });

    const [, listButton] = toggleButtons();
    listButton?.click();
    fixture.detectChanges();

    expect(fixture.componentInstance.viewMode()).toBe('list');
    expect(localStorage.getItem(SURVEY_COMMENTS_VIEW_KEY)).toBe('list');
    expect(host().querySelectorAll('.comment-card-item')).toHaveLength(0);
    expect(
      Array.from(host().querySelectorAll('generic-list-item')).map(row =>
        row.textContent?.replace(QUESTION, '').trim(),
      ),
    ).toEqual(['Más ejemplos en clase.', 'Los trabajos prácticos estuvieron muy bien.']);

    const [cardsButton] = toggleButtons();
    cardsButton?.click();
    fixture.detectChanges();

    expect(fixture.componentInstance.viewMode()).toBe('cards');
    expect(host().querySelectorAll('.comment-card-item')).toHaveLength(2);
  });

  it('initializes the view mode from the System Settings default when no local override is stored', () => {
    localStorage.setItem(DEFAULT_VIEW_MODE_STORAGE_KEY, 'list');

    setup({ comments: COMMENTS });

    expect(fixture.componentInstance.viewMode()).toBe('list');
    expect(host().querySelectorAll('generic-list-item')).toHaveLength(2);
    expect(fixture.debugElement.query(By.directive(GenericViewToggle))).not.toBeNull();
  });

  it('synchronizes list view page size with the System Settings default limit', () => {
    localStorage.setItem(DEFAULT_VIEW_MODE_STORAGE_KEY, 'list');
    localStorage.setItem(DEFAULT_PAGE_SIZE_STORAGE_KEY, '20');

    setup({ comments: manyComments(25) });

    expect(fixture.componentInstance.pageSize()).toBe(20);
    expect(host().querySelectorAll('generic-list-item')).toHaveLength(20);
    expect(pagination()).not.toBeNull();

    pagination()?.page.set(1);
    fixture.detectChanges();

    expect(fixture.componentInstance.page()).toBe(1);
    expect(host().querySelectorAll('generic-list-item')).toHaveLength(5);
  });

  it('persists page size changes per view and resets to page 0', () => {
    localStorage.setItem(DEFAULT_VIEW_MODE_STORAGE_KEY, 'list');

    setup({ comments: manyComments(30) });

    pagination()?.page.set(1);
    fixture.detectChanges();
    expect(fixture.componentInstance.page()).toBe(1);

    pagination()?.pageSize.set(20);
    fixture.detectChanges();

    expect(fixture.componentInstance.pageSize()).toBe(20);
    expect(fixture.componentInstance.page()).toBe(0);
    expect(localStorage.getItem(`tpi.pageSize.${SURVEY_COMMENTS_PAGE_SIZE_KEY}.list`)).toBe('20');
    expect(host().querySelectorAll('generic-list-item')).toHaveLength(20);
  });

  it('shows the paginator when a custom small page size splits items under the default threshold', () => {
    localStorage.setItem(DEFAULT_VIEW_MODE_STORAGE_KEY, 'list');
    localStorage.setItem(DEFAULT_PAGE_SIZE_STORAGE_KEY, '5');

    setup({ comments: manyComments(8) });

    expect(fixture.componentInstance.pageSize()).toBe(5);
    expect(host().querySelectorAll('generic-list-item')).toHaveLength(5);
    expect(pagination()).not.toBeNull();
  });

  it('keeps the paginator hidden when everything fits on the default page', () => {
    setup({ comments: COMMENTS });

    expect(pagination()).toBeNull();
  });

  for (const size of [30, 100]) {
    it(`includes a configured ${size}-row page size in the real selector options`, () => {
      localStorage.setItem(DEFAULT_VIEW_MODE_STORAGE_KEY, 'list');
      localStorage.setItem(DEFAULT_PAGE_SIZE_STORAGE_KEY, String(size));
      setup({ comments: manyComments(size + 1) });
      expect(pagination()?.pageSizeOptions()).toContain(size);
      expect(host().querySelectorAll('generic-list-item')).toHaveLength(size);
    });
  }

  it('changes pages using the rendered next button', () => {
    localStorage.setItem(DEFAULT_VIEW_MODE_STORAGE_KEY, 'list');
    localStorage.setItem(DEFAULT_PAGE_SIZE_STORAGE_KEY, '10');
    setup({ comments: manyComments(15) });
    const next = host().querySelector<HTMLButtonElement>(
      'generic-pagination button[aria-label="Página siguiente"]',
    );
    expect(next).not.toBeNull();
    next?.click();
    fixture.detectChanges();
    expect(fixture.componentInstance.page()).toBe(1);
    expect(host().querySelectorAll('generic-list-item')).toHaveLength(5);
  });

  it('names the question on each comment so shuffled answers remain attributable', () => {
    setup({ comments: COMMENTS });

    expect(text().split(QUESTION)).toHaveLength(COMMENTS.length + 1);
  });

  it('restores the approved warning that free text can identify its author', () => {
    setup({ comments: COMMENTS });

    expect(host().querySelector('[aria-level="2"]')?.textContent).toContain('Opiniones');
    expect(text()).toContain('Las opiniones son anónimas');
    expect(text()).toContain('orden aleatorio');
    expect(text()).toContain('los textos pueden identificar a quien los escribió');
  });

  it('shows a placeholder while the comments are on their way, and no list', () => {
    setup({ loaded: false });

    expect(host().querySelector('.comment-card-item')).toBeNull();
    expect(host().querySelector('generic-list-item')).toBeNull();
    expect(host().querySelector('[aria-busy="true"]')).not.toBeNull();
    expect(text()).toContain('Cargando opiniones');
  });

  it('explains why there is nothing when the response came empty', () => {
    setup({ comments: [], loaded: true });

    expect(text()).toContain('Todavía no hay opiniones');
    expect(text()).toContain('cuando la encuesta cierra');
  });

  it('offers a retry when loading failed, and asks for it', () => {
    setup({ hasError: true, loaded: false });
    let retried = 0;
    fixture.componentInstance.retry.subscribe(() => retried++);

    expect(text()).toContain('No se pudieron cargar las opiniones');
    button('Reintentar')?.click();

    expect(retried).toBe(1);
  });

  describe('retry after error', () => {
    /** Loading failed, and the person asks again: the button goes away while the retry loads. */
    async function retryFromError(): Promise<void> {
      document.body.appendChild(host());
      setup({ hasError: true, loaded: false });
      button('Reintentar')?.click();
      fixture.componentRef.setInput('hasError', false);
      fixture.detectChanges();
      await fixture.whenStable();
    }

    it('moves focus to the first comment and announces the loaded count when retry succeeds', async () => {
      await retryFromError();

      fixture.componentRef.setInput('comments', COMMENTS);
      fixture.componentRef.setInput('loaded', true);
      fixture.detectChanges();
      await fixture.whenStable();

      expect(document.activeElement).toBe(host().querySelectorAll('.comment-card-item')[0]);
      expect(host().querySelector('.tpi-sr-only[role="status"]')?.textContent).toContain(
        'Opiniones cargadas: 2',
      );
      host().remove();
    });

    it('moves the focus to the block when the retry succeeds with no comments', async () => {
      await retryFromError();

      fixture.componentRef.setInput('loaded', true);
      fixture.detectChanges();
      await fixture.whenStable();

      expect(document.activeElement).toBe(host().querySelector('.survey-comments'));
      host().remove();
    });

    it('keeps no pending focus when the retry fails again, so a later load does not steal it', async () => {
      await retryFromError();
      fixture.componentRef.setInput('hasError', true);
      fixture.detectChanges();
      await fixture.whenStable();

      fixture.componentRef.setInput('hasError', false);
      fixture.componentRef.setInput('comments', COMMENTS);
      fixture.componentRef.setInput('loaded', true);
      fixture.detectChanges();
      await fixture.whenStable();

      expect(document.activeElement).toBe(document.body);
      host().remove();
    });
  });

  it('moves focus to the comments region when changing page', async () => {
    document.body.appendChild(host());
    setup({ comments: manyComments(15) });

    pagination()?.page.set(1);
    fixture.detectChanges();
    await fixture.whenStable();

    expect(document.activeElement).toBe(host().querySelector('.survey-comments'));
    host().remove();
  });

  it('reports the loaded count and limit without claiming recency when loading was cut', () => {
    setup({ comments: COMMENTS });
    expect(text()).not.toContain('1000 más recientes');

    fixture.componentRef.setInput('truncated', true);
    fixture.detectChanges();

    expect(text()).toContain('Se cargaron 2');
    expect(text()).toContain('1000');
    expect(text()).not.toContain('más recientes');
  });

  it('shows the upstream total separately from the loaded count when truncated', () => {
    setup({ comments: COMMENTS });
    fixture.componentRef.setInput('truncated', true);
    fixture.componentRef.setInput('reportedTotal', 1500);
    fixture.detectChanges();
    expect(text()).toContain('Se cargaron 2');
    expect(text()).toContain('Total informado por Cursos: 1500');
  });

  it('leaves the focus alone when the comments change without the person asking for a page', async () => {
    document.body.appendChild(host());
    setup({ comments: COMMENTS });

    fixture.componentRef.setInput('comments', [
      ...COMMENTS,
      { questionText: QUESTION, text: 'Más tiempo para el trabajo final.' },
    ]);
    fixture.detectChanges();
    await fixture.whenStable();

    expect(document.activeElement).toBe(document.body);
    host().remove();
  });
});
