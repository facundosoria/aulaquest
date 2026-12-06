import { ComponentFixture, TestBed } from '@angular/core/testing';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { BlockState } from '../../../../core/utils/block-state';
import {
  CohortSurveyComment,
  SURVEY_COMMENTS_SHUFFLE_NONCE,
  seededShuffle,
} from '../../data-access/cohort-survey-comments.models';
import { CohortSurveyCommentsComponent } from './cohort-survey-comments.component';

const QUESTION = '¿Qué mejorarías del curso?';

/** The random part of the seed, fixed so the order of every case is known. */
const NONCE = 'test-nonce';

const page = (prefix: string, length: number): CohortSurveyComment[] =>
  Array.from({ length }, (_, index) => ({
    text: `${prefix} ${index + 1}`,
    questionText: QUESTION,
  }));

interface RenderOptions {
  pages?: readonly (readonly CohortSurveyComment[])[];
  seed?: string;
  forbidden?: boolean;
  hasMore?: boolean;
  loadingMore?: boolean;
  moreFailed?: boolean;
}

describe('CohortSurveyCommentsComponent', () => {
  let fixture: ComponentFixture<CohortSurveyCommentsComponent>;
  let retries: number;
  let moreAsked: number;

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [CohortSurveyCommentsComponent],
      providers: [
        provideSpanishI18n(),
        { provide: SURVEY_COMMENTS_SHUFFLE_NONCE, useValue: NONCE },
      ],
    });
    fixture = TestBed.createComponent(CohortSurveyCommentsComponent);
    retries = 0;
    moreAsked = 0;
    fixture.componentInstance.retry.subscribe(() => retries++);
    fixture.componentInstance.loadMore.subscribe(() => moreAsked++);
  });

  function render(state: BlockState, options: RenderOptions = {}): HTMLElement {
    fixture.componentRef.setInput('state', state);
    fixture.componentRef.setInput('pages', options.pages ?? []);
    fixture.componentRef.setInput('seed', options.seed ?? 'cohort-1');
    fixture.componentRef.setInput('forbidden', options.forbidden ?? false);
    fixture.componentRef.setInput('hasMore', options.hasMore ?? false);
    fixture.componentRef.setInput('loadingMore', options.loadingMore ?? false);
    fixture.componentRef.setInput('moreFailed', options.moreFailed ?? false);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  const moreButton = (host: HTMLElement): HTMLButtonElement | null =>
    host.querySelector<HTMLButtonElement>('.more button');

  const drawnTexts = (host: HTMLElement): string[] =>
    Array.from(host.querySelectorAll('li.comment')).map(item => item.textContent?.trim() ?? '');

  it('render_loading_showsSkeletonsAndAnnouncesTheLoad', () => {
    // GIVEN / WHEN
    const host = render('loading');

    // THEN
    expect(host.querySelector('[aria-busy="true"] generic-skeleton')).not.toBeNull();
    expect(host.querySelector('[role="status"]')?.textContent).toContain(
      'Cargando comentarios de la encuesta...',
    );
  });

  it('render_comments_listsOnlyTheTextUnderItsQuestionWithTheAnonymityNotice', () => {
    // GIVEN / WHEN
    const host = render('ready', { pages: [page('Comentario', 3)] });

    // THEN
    expect(host.querySelector('h3')?.textContent).toContain('Comentarios de la encuesta');
    expect(host.textContent).toContain('Son anónimos: no se muestra quién los escribió.');
    expect(host.querySelector('.question')?.textContent).toContain(QUESTION);
    expect([...drawnTexts(host)].sort()).toEqual(['Comentario 1', 'Comentario 2', 'Comentario 3']);
    expect(host.querySelector('ul')?.getAttribute('aria-label')).toBe('Comentarios de los alumnos');
  });

  it('render_comments_followTheOrderOfTheSeedNotTheOrderOfArrival', () => {
    // GIVEN
    const first = page('Primera', 20);
    const second = page('Segunda', 5);

    // WHEN
    const host = render('ready', { pages: [first, second], seed: 'cohort-1' });

    // THEN: each page shuffled with the nonce, the cohort and its index, the second after the first
    const expected = [
      ...seededShuffle(first, `${NONCE}:cohort-1:0`),
      ...seededShuffle(second, `${NONCE}:cohort-1:1`),
    ].map(comment => comment.text);
    expect(drawnTexts(host)).toEqual(expected);
    expect(drawnTexts(host).slice(0, 20)).not.toEqual(first.map(comment => comment.text));
  });

  it('render_sameSeedTwice_drawsTheSameOrder', () => {
    // GIVEN
    const pages = [page('Comentario', 12)];
    const once = drawnTexts(render('ready', { pages, seed: 'cohort-9' }));

    // WHEN: the same pages arrive again (a new array, as after a reload)
    const again = drawnTexts(render('ready', { pages: [[...pages[0]]], seed: 'cohort-9' }));

    // THEN
    expect(again).toEqual(once);
  });

  it('render_hasMore_offersShowMoreThatEmitsAndMovesTheFocusToTheFirstNewComment', async () => {
    // GIVEN
    const first = page('Primera', 20);
    const host = render('ready', { pages: [first], hasMore: true });

    // WHEN
    moreButton(host)?.focus();
    moreButton(host)?.click();
    render('ready', { pages: [first], hasMore: true, loadingMore: true });

    // THEN: the button stays focusable but aria-disabled, says it is loading and keeps the focus
    expect(moreAsked).toBe(1);
    const busy = moreButton(host);
    expect(busy?.disabled).toBe(false);
    expect(busy?.getAttribute('aria-disabled')).toBe('true');
    expect(busy?.textContent).toContain('Cargando más comentarios...');
    expect(document.activeElement).toBe(busy);

    // WHEN: it is pressed again while the page loads
    busy?.click();

    // THEN: nothing more is asked
    expect(moreAsked).toBe(1);

    // WHEN: the last page arrives
    const second = page('Segunda', 3);
    render('ready', { pages: [first, second], hasMore: false });
    await fixture.whenStable();

    // THEN: no more button, and the focus is on the first comment of the new page
    expect(host.querySelector('.more')).toBeNull();
    const items = host.querySelectorAll<HTMLElement>('li.comment');
    expect(items.length).toBe(23);
    expect(document.activeElement).toBe(items[20]);
  });

  it('render_nextPageFails_movesTheFocusToTheRetryAndBackToShowMoreWhileItRetries', async () => {
    // GIVEN: "Ver más" pressed from the keyboard
    const first = page('Primera', 20);
    const host = render('ready', { pages: [first], hasMore: true });
    moreButton(host)?.focus();
    moreButton(host)?.click();
    render('ready', { pages: [first], hasMore: true, loadingMore: true });

    // WHEN: the page fails
    render('ready', { pages: [first], hasMore: true, moreFailed: true });
    await fixture.whenStable();

    // THEN: the focus is on the retry of the callout
    const retryButton = host.querySelector<HTMLButtonElement>('generic-callout button');
    expect(retryButton).not.toBeNull();
    expect(document.activeElement).toBe(retryButton);

    // WHEN: the retry is pressed and the page loads again
    retryButton?.click();
    render('ready', { pages: [first], hasMore: true, loadingMore: true });
    await fixture.whenStable();

    // THEN: the retry is gone and "Ver más" holds the focus
    expect(retries).toBe(1);
    expect(document.activeElement).toBe(moreButton(host));

    // WHEN: the page arrives
    render('ready', { pages: [first, page('Segunda', 2)], hasMore: false });
    await fixture.whenStable();

    // THEN
    expect(document.activeElement).toBe(host.querySelectorAll<HTMLElement>('li.comment')[20]);
  });

  it('render_nextPageEmpty_saysThereAreNoMoreAndFocusesThatNote', async () => {
    // GIVEN: exactly twenty comments, so "Ver más" is offered
    const first = page('Primera', 20);
    const host = render('ready', { pages: [first], hasMore: true });
    moreButton(host)?.focus();
    moreButton(host)?.click();
    render('ready', { pages: [first], hasMore: true, loadingMore: true });

    // WHEN: the next page comes back empty
    render('ready', { pages: [first, []], hasMore: false });
    await fixture.whenStable();

    // THEN: no button, the end is written and announced, and the focus is on it
    const end = host.querySelector<HTMLElement>('.end');
    expect(moreButton(host)).toBeNull();
    expect(end?.textContent).toContain('No hay más comentarios.');
    expect(host.querySelector('.content > [role="status"]')?.textContent).toContain(
      'No hay más comentarios.',
    );
    expect(document.activeElement).toBe(end);
    expect(drawnTexts(host).length).toBe(20);
  });

  it('render_cohortChangesWhileAPageIsPending_dropsThePendingFocus', async () => {
    // GIVEN: "Ver más" pressed on cohort 1
    const host = render('ready', { pages: [page('Primera', 20)], hasMore: true });
    moreButton(host)?.focus();
    moreButton(host)?.click();
    render('ready', { pages: [page('Primera', 20)], hasMore: true, loadingMore: true });

    // WHEN: the tab moves to cohort 2, whose first page is longer than the pending index
    render('ready', { pages: [page('Otra', 25)], seed: 'cohort-2', hasMore: false });
    await fixture.whenStable();

    // THEN: the focus is not moved into the comments of the other cohort
    const items = host.querySelectorAll<HTMLElement>('li.comment');
    expect(items.length).toBe(25);
    expect(document.activeElement).not.toBe(items[20]);

    // WHEN: cohort 2 later gets a second page
    render('ready', { pages: [page('Otra', 25), page('Más', 2)], seed: 'cohort-2' });
    await fixture.whenStable();

    // THEN: still nothing steals the focus
    expect(
      Array.from(host.querySelectorAll<HTMLElement>('li.comment')).includes(
        document.activeElement as HTMLElement,
      ),
    ).toBe(false);
  });

  it('render_lastPageNotFull_offersNoShowMore', () => {
    // GIVEN / WHEN
    const host = render('ready', { pages: [page('Comentario', 4)], hasMore: false });

    // THEN: a short first page never offered more, so there is no end to announce either
    expect(host.querySelector('.more')).toBeNull();
    expect(host.querySelector('.end')).toBeNull();
  });

  it('render_nextPageShort_saysThereAreNoMoreAndFocusesTheFirstNewComment', async () => {
    // GIVEN: twenty comments and "Ver más" pressed
    const first = page('Primera', 20);
    const host = render('ready', { pages: [first], hasMore: true });
    moreButton(host)?.focus();
    moreButton(host)?.click();
    render('ready', { pages: [first], hasMore: true, loadingMore: true });

    // WHEN: the next page brings 3, fewer than a full page
    const second = page('Segunda', 3);
    render('ready', { pages: [first, second], hasMore: false });
    await fixture.whenStable();

    // THEN: no button, the end is written and announced, and the keyboard is on the first new one
    const items = host.querySelectorAll<HTMLElement>('li.comment');
    expect(items.length).toBe(23);
    expect(moreButton(host)).toBeNull();
    expect(host.querySelector('.end')?.textContent).toContain('No hay más comentarios.');
    expect(host.querySelector('.content > [role="status"]')?.textContent).toContain(
      'No hay más comentarios.',
    );
    expect(document.activeElement).toBe(items[20]);
  });

  it('render_listEndedWithoutANewPage_saysThereAreNoMoreAndFocusesThatNote', async () => {
    // GIVEN: twenty comments and "Ver más" pressed
    const first = page('Primera', 20);
    const host = render('ready', { pages: [first], hasMore: true });
    moreButton(host)?.focus();
    moreButton(host)?.click();
    render('ready', { pages: [first], hasMore: true, loadingMore: true });

    // WHEN: Courses ends the list (a 404 on the next page) without a page to add
    render('ready', { pages: [first], hasMore: false });
    await fixture.whenStable();

    // THEN: the end is written and the focus does not stay on a button that is gone
    const end = host.querySelector<HTMLElement>('.end');
    expect(end?.textContent).toContain('No hay más comentarios.');
    expect(document.activeElement).toBe(end);
  });

  it('render_noComments_explainsWhenTheyAreShown', () => {
    // GIVEN / WHEN
    const host = render('ready', { pages: [[]] });

    // THEN
    expect(host.querySelector('generic-empty-state')?.textContent).toContain(
      'Los comentarios se muestran cuando la encuesta está cerrada y alcanza la cantidad mínima de respuestas.',
    );
    expect(host.querySelector('ul')).toBeNull();
    expect(host.textContent).toContain('Son anónimos');
  });

  it('render_error_offersARetryThatEmits', () => {
    // GIVEN
    const host = render('error');

    // WHEN
    host.querySelector<HTMLButtonElement>('app-error-state button')?.click();

    // THEN
    expect(host.textContent).toContain('No pudimos cargar los comentarios');
    expect(retries).toBe(1);
  });

  it('render_forbidden_explainsWhoSeesThemWithoutRetry', () => {
    // GIVEN / WHEN
    const host = render('error', { forbidden: true });

    // THEN
    expect(host.textContent).toContain('No tenés acceso a estos comentarios');
    expect(host.querySelector('app-error-state button')).toBeNull();
  });

  it('render_nextPageFailed_keepsTheCommentsAndOffersARetryInstead', () => {
    // GIVEN
    const host = render('ready', { pages: [page('Primera', 20)], hasMore: true, moreFailed: true });

    // WHEN
    host.querySelector<HTMLButtonElement>('generic-callout button')?.click();

    // THEN
    expect(drawnTexts(host).length).toBe(20);
    expect(host.querySelector('generic-callout')?.textContent).toContain(
      'No pudimos cargar más comentarios.',
    );
    expect(host.querySelector('.more')).toBeNull();
    expect(retries).toBe(1);
  });
});
