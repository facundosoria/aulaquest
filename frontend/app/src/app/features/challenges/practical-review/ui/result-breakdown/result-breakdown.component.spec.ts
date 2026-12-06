import { vi } from 'vitest';
import { provideSystemSettingsTesting } from '../../../../../core/config/system-settings/system-settings.testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { RubricWeightSliderComponent } from '../../../practical-challenges/ui/rubric-weight-slider/rubric-weight-slider.component';
import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { GenericButton, GenericConfirmModal, GenericInput, GenericTextarea } from '@2026-p4-fe/ui';
import {
  RectificationDraft,
  RectificationPublicationRequest,
} from '../../data-access/code-review.models';
import {
  BreakdownComponent,
  BreakdownRow,
  ResultBreakdown,
} from '../../data-access/attempt-feedback.rules';
import { ResultBreakdownComponent } from './result-breakdown.component';

const row = (patch: Partial<BreakdownRow>): BreakdownRow => ({
  id: 'CORRECTNESS',
  dimension: 'CORRECTNESS',
  label: null,
  description: null,
  grader: 'automatic',
  measuredBy: 'SANDBOX',
  state: 'graded',
  weight: 50,
  configuredWeight: null,
  score: 50,
  contribution: 25,
  minimum: 60,
  belowMinimum: true,
  cappedByCorrectness: false,
  testsPassed: 7,
  testsTotal: 14,
  failedCases: ['overweight', 'negative weight'],
  suites: [],
  components: [],
  avgExecutionTimeMs: null,
  avgRamKb: null,
  timedOutCount: null,
  summaries: [],
  feedback: null,
  scoringGuidance: null,
  feedbackLanguage: null,
  findings: [],
  styleChecks: null,
  ...patch,
});

const breakdown: ResultBreakdown = {
  kind: 'dimensions',
  total: 41.5,
  passingThreshold: null,
  thresholdInclusive: false,
  minimumsMet: false,
  rows: [
    row({}),
    row({
      id: 'STYLE',
      dimension: 'STYLE',
      measuredBy: 'STATIC',
      weight: 20,
      score: 70,
      contribution: 0,
      minimum: null,
      belowMinimum: false,
      cappedByCorrectness: true,
      testsPassed: null,
      testsTotal: null,
      failedCases: [],
      findings: [
        { severity: 'WARNING', message: 'Long method', file: 'Calc.java', line: 18 },
        { severity: 'INFO', message: 'One' },
        { severity: 'INFO', message: 'Two' },
        { severity: 'INFO', message: 'Three' },
        { severity: 'INFO', message: 'Four' },
      ],
      styleChecks: [],
    }),
    row({
      id: 'PERFORMANCE',
      dimension: 'PERFORMANCE',
      state: 'pending',
      weight: 30,
      score: null,
      contribution: null,
      minimum: null,
      belowMinimum: false,
      testsPassed: null,
      testsTotal: null,
      failedCases: [],
    }),
  ],
};

describe('ResultBreakdownComponent', () => {
  let fixture: ComponentFixture<ResultBreakdownComponent>;
  let component: ResultBreakdownComponent;
  let host: HTMLElement;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [ResultBreakdownComponent],
      providers: [provideSystemSettingsTesting(), provideSpanishI18n()],
    }).compileComponents();
    fixture = TestBed.createComponent(ResultBreakdownComponent);
    component = fixture.componentInstance;
    host = fixture.nativeElement as HTMLElement;
    fixture.componentRef.setInput('breakdown', breakdown);
    fixture.detectChanges();
    await fixture.whenStable();
  });

  it('sizes the feedback textarea to its text, between 2 and 16 rows', () => {
    expect(component.feedbackRows('Short note')).toBe(2);
    expect(component.feedbackRows(`${'a'.repeat(200)}\n\n${'b'.repeat(100)}`)).toBe(6);
    expect(component.feedbackRows('x'.repeat(5000))).toBe(16);
  });

  it('renders one row per evaluation with its weight, score and contribution', () => {
    const [correctness, style, performance] = component.views();
    expect(correctness.name).toBe('Correctitud');
    expect(correctness.weightText).toBe('50 %');
    expect(correctness.scoreText).toBe('50 / 100');
    expect(correctness.contributionText).toBe('25');
    expect(style.contributionText).toBe('0');
    expect(performance.stateText).toBe('Pendiente');
    expect(host.textContent).toContain('Bajo el mínimo');
  });

  it('has no XP column: the table only has the evaluation, the weight, the score and the contribution', () => {
    fixture.componentRef.setInput('breakdown', { ...breakdown, kind: 'criteria' });
    fixture.detectChanges();

    const headers = Array.from(host.querySelectorAll('thead th')).map(th =>
      th.textContent?.replace(/\s+/g, ' ').trim(),
    );
    expect(headers.length).toBeLessThanOrEqual(4);
    expect(host.querySelector('.xp-cell, .xp-value, .xp-missing, col.w-xp')).toBeNull();
    expect(host.querySelector('tfoot')?.textContent).not.toContain('XP');
    expect(host.querySelector('.detail-row')?.textContent ?? '').not.toContain('XP');
  });

  it('offers to comment the code from a finding only when the page says it can', () => {
    const style = component.views().find(view => view.id === 'STYLE')!;
    fixture.componentRef.setInput('teacherPreview', true);
    fixture.detectChanges();
    component.toggle(style.id);
    fixture.detectChanges();
    expect(host.querySelector('.comment-code')).toBeNull();

    fixture.componentRef.setInput('codeCommentable', true);
    fixture.detectChanges();
    expect(host.querySelector('.comment-code')).toBeNull();
    expect(host.textContent).not.toContain('Agregar comentario en el código');

    component.startEditingAll();
    component.toggleStudentPreview(style.id);
    fixture.detectChanges();
    const requests: unknown[] = [];
    component.codeCommentRequest.subscribe(request => requests.push(request));
    const link = host.querySelector<HTMLButtonElement>('.comment-code');
    expect(link?.textContent).toContain('Comentar en el código');
    link?.click();
    expect(requests).toEqual([{ path: 'Calc.java', line: 18 }]);
    expect(host.textContent).not.toContain('Agregar comentario en el código');
  });

  it('appends the link of the picked inline comment to the feedback text of the row', () => {
    fixture.componentRef.setInput('breakdown', { ...breakdown, kind: 'criteria' });
    fixture.componentRef.setInput('teacherPreview', true);
    fixture.componentRef.setInput('editableFeedbackIds', [breakdown.rows[0].id]);
    fixture.componentRef.setInput('codeComments', [
      { path: 'src/Main.java', startLine: 12, endLine: 14, body: 'Falta validar.', draft: false },
    ]);
    fixture.detectChanges();
    const view = component.views()[0];
    component.startEditingAll();
    component.changePreview(view.id, { feedback: 'Explicación' });
    expect(component.codeCommentItems()[0].label).toContain('Main.java · L12–14');

    component.addCodeCommentLink(view.id, component.codeCommentItems()[0]);
    expect(component.effectiveFeedback(view.id)).toBe(
      'Explicación\n[Ver comentario · Main.java L12](code://src/Main.java#L12-L14)',
    );
  });

  it('flags the publication when an explanation links a draft inline comment', () => {
    const comment = { path: 'src/Main.java', startLine: 12, endLine: 14, body: 'x', draft: true };
    fixture.componentRef.setInput('breakdown', { ...breakdown, kind: 'criteria' });
    fixture.componentRef.setInput('teacherPreview', true);
    fixture.componentRef.setInput('editableFeedbackIds', [breakdown.rows[0].id]);
    fixture.componentRef.setInput('codeComments', [comment]);
    fixture.detectChanges();
    const view = component.views()[0];
    component.startEditingAll();
    component.changePreview(view.id, { feedback: '[Ver](code://src/Main.java#L12-L14)' });
    component.saveAllPreviews();
    expect(component.publishLinksDraftComments()).toBe(true);

    fixture.componentRef.setInput('codeComments', [{ ...comment, draft: false }]);
    expect(component.publishLinksDraftComments()).toBe(false);
  });

  it('renders a link in a feedback text as a button that opens the comment, or as text', () => {
    const withLink = {
      ...breakdown,
      rows: breakdown.rows.map((item, index) =>
        index === 0
          ? { ...item, feedback: 'Mirá [Ver comentario](code://src/Main.java#L12-L14) ahora' }
          : item,
      ),
    };
    fixture.componentRef.setInput('breakdown', withLink);
    fixture.componentRef.setInput('codeViewable', true);
    fixture.detectChanges();
    component.toggle(component.views()[0].id);
    fixture.detectChanges();
    const opened: unknown[] = [];
    component.codeCommentOpen.subscribe(request => opened.push(request));
    const link = host.querySelector<HTMLButtonElement>('app-code-comment-card button');
    expect(link?.textContent).toContain('Main.java');
    link?.click();
    expect(opened).toEqual([{ path: 'src/Main.java', line: 12 }]);

    fixture.componentRef.setInput('codeViewable', false);
    fixture.detectChanges();
    expect(host.querySelector('app-code-comment-card')).toBeNull();
    expect(host.querySelector('.line-text')?.textContent).toContain('Ver comentario');
  });

  it('previews a criterion score without changing the source', () => {
    fixture.componentRef.setInput('breakdown', { ...breakdown, kind: 'criteria' });
    fixture.componentRef.setInput('teacherPreview', true);
    fixture.componentRef.setInput('editableFeedbackIds', [breakdown.rows[0].id]);
    fixture.detectChanges();
    const view = component.views()[0];
    component.startEditingAll();
    component.changeContributionText(view, '10');
    component.changePreview(view.id, { feedback: 'Preview only' });
    expect(component.previewNumbers(view)).toEqual({ score: '20' });
    expect(component.breakdown().rows[0].contribution).toBe(25);
    component.saveAllPreviews();
    expect(component.isEditingSession()).toBe(false);

    // The saved row shows its edited figures, flagged as not published; the source stays as it was.
    const saved = component.views()[0];
    expect(saved.unpublished).toBe(true);
    expect(saved.row.contribution).toBe(10);
    expect(saved.row.score).toBe(20);
    expect(component.breakdown().rows[0].contribution).toBe(25);
    fixture.detectChanges();
    expect((fixture.nativeElement as HTMLElement).textContent).toContain('Sin publicar');

    // Editing it again starts from the saved values and still previews the score.
    component.startEditingAll();
    expect(component.editingRow(saved.id)?.feedback).toBe('Preview only');
    expect(component.previewNumbers(saved)).toEqual({ score: '20' });
    component.changeContributionText(saved, '51');
    expect(component.previewNumbers(view)).toBeNull();
  });

  it('opens the first editable row when the review session starts', () => {
    fixture.componentRef.setInput('breakdown', { ...breakdown, kind: 'criteria' });
    fixture.componentRef.setInput('teacherPreview', true);
    fixture.componentRef.setInput('editableFeedbackIds', [breakdown.rows[0].id]);
    fixture.detectChanges();
    const view = component.views()[0];
    expect(component.isOpen(view.id)).toBe(false);
    component.startEditingAll();
    expect(component.isOpen(view.id)).toBe(true);
  });

  it('shows the edited row below as the student will read it, updated on every change', () => {
    fixture.componentRef.setInput('breakdown', { ...breakdown, kind: 'criteria' });
    fixture.componentRef.setInput('teacherPreview', true);
    fixture.componentRef.setInput('editableFeedbackIds', [breakdown.rows[0].id]);
    fixture.detectChanges();
    const view = component.views()[0];
    component.startEditingAll();
    component.changePreview(view.id, { feedback: 'Explicación nueva para el alumno' });
    component.changeContributionText(view, '40');
    fixture.detectChanges();

    const preview = component.studentPreviewFor(view.id);
    expect(preview?.row.score).toBe(80);
    expect(preview?.row.belowMinimum).toBe(false);
    expect(preview?.contributionText).toBe('40');
    expect(preview?.lines.some(line => line.text === 'Explicación nueva para el alumno')).toBe(
      true,
    );
    // The source row is never changed by the preview.
    expect(component.breakdown().rows[0].contribution).toBe(25);

    const host = fixture.nativeElement as HTMLElement;
    component.toggleStudentPreview(view.id);
    fixture.detectChanges();
    const shown = host.querySelector('.student-view.is-preview');
    expect(shown?.textContent).toContain('Explicación nueva para el alumno');
    expect(shown?.textContent).toContain('80');

    // An invalid contribution keeps the current figures and still shows the edited text.
    component.changeContributionText(view, '999');
    expect(component.studentPreviewFor(view.id)?.row.contribution).toBe(25);
    component.editingRows.set(new Map());
    expect(component.studentPreviewFor(view.id)).toBeNull();
  });

  it('keeps the student preview hidden while editing until the toggle is clicked', () => {
    fixture.componentRef.setInput('breakdown', { ...breakdown, kind: 'criteria' });
    fixture.componentRef.setInput('teacherPreview', true);
    fixture.componentRef.setInput('editableFeedbackIds', [breakdown.rows[0].id]);
    fixture.detectChanges();
    component.startEditingAll();
    fixture.detectChanges();
    const host = fixture.nativeElement as HTMLElement;
    expect(host.querySelector('.student-view.is-preview')).toBeNull();
    host.querySelector<HTMLElement>('.preview-student-toggle button')?.click();
    fixture.detectChanges();
    expect(host.querySelector('.student-view.is-preview')).not.toBeNull();
  });

  it('marks the achievement a criterion without its own minimum needs for the attempt to pass', () => {
    // Total 41.5, of which this row adds 25: the others add 16.5. Passing at 60 needs 43.5 more,
    // that is 87 of this criterion's 50 points of weight.
    fixture.componentRef.setInput('breakdown', {
      ...breakdown,
      kind: 'criteria',
      passingThreshold: 60,
      thresholdInclusive: true,
      rows: [row({ minimum: null, belowMinimum: false }), ...breakdown.rows.slice(1)],
    });
    fixture.componentRef.setInput('teacherPreview', true);
    fixture.detectChanges();
    const view = component.views()[0];
    component.startEditingAll();
    fixture.detectChanges();

    expect(component.passingMark(view)?.value).toBe(87);
    const bar = fixture.debugElement.query(By.css('.preview-bar'))
      .componentInstance as RubricWeightSliderComponent;
    expect(bar.marker()).toBe(87);
    expect(bar.markerLabel()).toContain('87');
    expect(component.previewBelowMinimum(view)).toBe(true);
    component.changeScore(view, 90);
    expect(component.previewBelowMinimum(view)).toBe(false);

    // A threshold the others already reach marks nothing.
    fixture.componentRef.setInput('breakdown', {
      ...breakdown,
      kind: 'criteria',
      passingThreshold: 10,
      rows: [row({ minimum: null, belowMinimum: false }), ...breakdown.rows.slice(1)],
    });
    expect(component.passingMark(component.views()[0])).toBeNull();
  });

  it('cancels right away without changes and asks before losing them', () => {
    fixture.componentRef.setInput('breakdown', { ...breakdown, kind: 'criteria' });
    fixture.componentRef.setInput('teacherPreview', true);
    fixture.componentRef.setInput('editableFeedbackIds', [breakdown.rows[0].id]);
    fixture.detectChanges();
    const view = component.views()[0];

    component.startEditingAll();
    component.cancelEditingSession();
    expect(component.cancelOpen()).toBe(false);
    expect(component.isEditingSession()).toBe(false);

    component.startEditingAll();
    component.changePreview(view.id, { feedback: 'Cambio sin guardar' });
    component.cancelEditingSession();
    expect(component.cancelOpen()).toBe(true);
    expect(component.isEditingSession()).toBe(true);

    component.confirmCancelSession();
    expect(component.cancelOpen()).toBe(false);
    expect(component.isEditingSession()).toBe(false);
    expect(component.savedPreviews().has(view.id)).toBe(false);
  });

  it('moves the achievement with the rubric bar and recalculates the contribution', () => {
    fixture.componentRef.setInput('breakdown', { ...breakdown, kind: 'criteria' });
    fixture.componentRef.setInput('teacherPreview', true);
    fixture.componentRef.setInput('editableFeedbackIds', [breakdown.rows[0].id]);
    fixture.detectChanges();
    const view = component.views()[0];
    // The slider lives in the open row.
    component.startEditingAll();
    fixture.detectChanges();

    const slider = fixture.debugElement.query(By.directive(RubricWeightSliderComponent));
    expect(slider).not.toBeNull();
    const bar = slider.componentInstance as RubricWeightSliderComponent;
    // Contribution 25 of a weight of 50 is an achievement of 50, under the minimum of 60 marked on the bar.
    expect(bar.value()).toBe(50);
    expect(bar.marker()).toBe(60);
    expect(component.previewBelowMinimum(view)).toBe(true);
    expect(component.scoreDescription(view)).toContain('60');

    bar.valueChange.emit(83);
    expect(component.editingRow(view.id)?.contributionText).toBe('41.5');
    expect(component.previewScore(view)).toBe(83);
    expect(component.previewNumbers(view)?.score).toBe('83');
    expect(component.previewBelowMinimum(view)).toBe(false);

    // The exact box takes a typed value, with a comma as decimal separator too; empty is invalid.
    component.changeScoreText(view, '72,5');
    expect(component.editingRow(view.id)?.contributionText).toBe('36.25');
    component.changeScoreText(view, '');
    expect(component.scoreError(view)).not.toBe('');
    component.saveAllPreviews();
    expect(component.isEditingSession()).toBe(true);
    expect(component.savedPreviews().has(view.id)).toBe(false);
  });

  it('names grading-plan rows without a label through the criterion dictionary', () => {
    const plan = (id: string): BreakdownRow =>
      row({ id, dimension: null, label: id, state: 'graded', weight: 10, score: 80 });
    fixture.componentRef.setInput('breakdown', {
      ...breakdown,
      rows: [plan('short_functions'), plan('correctness'), plan('deteccion_de_la_palabra_bombazo')],
    });
    fixture.detectChanges();
    expect(component.views().map(view => view.name)).toEqual([
      'Funciones cortas y simples',
      'Correctitud',
      'Deteccion de la palabra bombazo',
    ]);
  });

  it('tells clean code from a dimension that was not measured and shows the analysis metrics', () => {
    const staticRow = (patch: Partial<BreakdownRow>): BreakdownRow =>
      row({
        measuredBy: 'STATIC',
        minimum: null,
        belowMinimum: false,
        testsPassed: null,
        testsTotal: null,
        failedCases: [],
        ...patch,
      });
    fixture.componentRef.setInput('breakdown', {
      ...breakdown,
      rows: [
        staticRow({
          id: 'COMPLEXITY',
          dimension: 'COMPLEXITY',
          cyclomaticComplexity: 6,
          maxNestingDepth: 2,
          issueCount: 0,
        }),
        staticRow({ id: 'STYLE', dimension: 'STYLE', issueCount: 0 }),
        staticRow({ id: 'PERFORMANCE', dimension: 'PERFORMANCE', issueCount: null }),
      ],
    });
    fixture.detectChanges();
    const [complexity, style, notMeasured] = component.views();
    expect(complexity.lines.map(line => line.text)).toEqual([
      'Complejidad ciclomática (promedio por función): 6 · Anidamiento máximo: 2.',
      'Sin hallazgos de complejidad.',
    ]);
    expect(style.lines.map(line => line.text)).toEqual([
      'Sin problemas en los controles de estilo.',
    ]);
    expect(notMeasured.lines).toEqual([]);
  });

  it('explains a visible row without a usable score with the reason of the back', () => {
    // A not applicable row or one with weight 0 is not drawn at all, so the reason is for the rows that are:
    // a dimension that is completed but could not be scored, as when the code could not be parsed.
    fixture.componentRef.setInput('breakdown', {
      ...breakdown,
      rows: [
        row({
          id: 'COMPLEXITY',
          dimension: 'COMPLEXITY',
          state: 'graded',
          score: null,
          reason: 'PARSE_FAILURE',
          testsPassed: null,
          testsTotal: null,
          failedCases: [],
        }),
        row({ id: 'STYLE', dimension: 'STYLE', reason: null }),
      ],
    });
    fixture.detectChanges();
    const [explained, plain] = component.views();
    expect(explained.reasonText).toBe(
      'No pudimos leer todo el código entregado para analizarlo, por eso esta evaluación puede ser parcial o no tener puntaje.',
    );
    expect(explained.lines).toEqual([]);
    expect(plain.reasonText).toBeNull();
  });

  it('uses the description of the back for "what is evaluated" and the dictionary as the fallback', () => {
    fixture.componentRef.setInput('breakdown', {
      ...breakdown,
      rows: [
        row({ id: 'STYLE', dimension: 'STYLE', description: 'Se revisan nombres y literales.' }),
        row({ id: 'COMPLEXITY', dimension: 'COMPLEXITY', description: null }),
      ],
    });
    fixture.detectChanges();
    const [fromBack, fallback] = component.views();
    expect(fromBack.description).toBe('Se revisan nombres y literales.');
    expect(fallback.description).not.toBeNull();
    expect(fallback.description).not.toBe('Se revisan nombres y literales.');
  });

  it('labels missing numbers as unavailable and never styles them as zero', () => {
    fixture.componentRef.setInput('breakdown', {
      ...breakdown,
      total: null,
      rows: [
        row({
          id: 'design',
          dimension: null,
          label: 'Design',
          state: 'unavailable',
          weight: null,
          score: null,
          contribution: null,
          minimum: null,
          belowMinimum: false,
        }),
      ],
    });
    fixture.detectChanges();
    expect(host.querySelector('tbody')?.textContent).toContain('No disponible');
    expect(host.querySelector('.contrib.zero')).toBeNull();
    expect(host.querySelector('.mini')).toBeNull();
  });

  it('hides not-applicable and zero-weight rows but keeps a weighted zero-contribution row', () => {
    fixture.componentRef.setInput('breakdown', {
      ...breakdown,
      rows: [
        row({
          id: 'not-applicable',
          state: 'notApplicable',
          weight: 20,
          score: null,
          contribution: null,
        }),
        row({ id: 'zero-weight', weight: 0, score: 100, contribution: 0 }),
        row({ id: 'zero-contribution', weight: 30, score: 0, contribution: 0 }),
      ],
    });
    fixture.detectChanges();

    expect(component.views().map(view => view.id)).toEqual(['zero-contribution']);
    expect(host.querySelectorAll('tbody tr.row').length).toBe(1);
    expect(host.querySelector('tbody tr[data-row-id="not-applicable"]')).toBeNull();
    expect(host.querySelector('tbody tr[data-row-id="zero-weight"]')).toBeNull();
  });

  it('shows row evidence only for the row selected by the parent', () => {
    fixture.componentRef.setInput('selectionControlled', true);
    fixture.detectChanges();
    expect(host.querySelector('.eval-detail')).toBeNull();
    fixture.componentRef.setInput('selectedRowId', 'CORRECTNESS');
    fixture.detectChanges();
    const text = host.textContent ?? '';
    expect(host.querySelector('.row-toggle')?.getAttribute('aria-expanded')).toBe('true');
    expect(text).toContain('7 de 14 casos de prueba superados.');
    expect(text).toContain('No pasaron: overweight, negative weight.');
    expect(text).toContain('50 × 50 % = 25 puntos');
    expect(text).toContain('60 / 100 para que sumen las demás evaluaciones');
    expect(text).toContain('Ejecutando tu código con casos de prueba');
    // The criterion description lives in "Qué se evalúa", not as a repeated fact.
    expect(component.views()[0].facts.find(fact => fact.label === 'Criterio')).toBeUndefined();
    expect(text).toContain('Qué se evalúa');
    expect(component.views()[0].description).toBeTruthy();
  });

  it('explains a row the correctness minimum leaves out, and keeps long evidence one click away', () => {
    const style = component.views()[1];
    expect(style.facts.find(fact => fact.label === 'Aporta')?.value).toBe(
      'No suma porque la correctitud quedó por debajo de su mínimo.',
    );
    expect(style.lines[0].text).toBe('Long method');
    expect(style.lines[0].location).toBe('Calc.java · línea 18');
    expect(component.visibleLines(style).length).toBe(4);
    expect(component.hiddenCount(style)).toBe(1);
    component.showAll('STYLE');
    expect(component.visibleLines(style).length).toBe(5);
  });

  it('shows the total in the footer and the column headers', () => {
    const text = host.textContent ?? '';
    expect(host.querySelector('tfoot')?.textContent).toContain('Calidad técnica');
    expect(host.querySelector('tfoot')?.textContent).toContain('41,5');
    expect(text).toContain('Puntaje que aporta');
    expect(host.querySelectorAll('thead th').length).toBe(4);
  });

  it('toggles one row at a time from its name button', () => {
    fixture.componentRef.setInput('selectionControlled', true);
    fixture.detectChanges();
    const toggles = host.querySelectorAll<HTMLButtonElement>('.row-toggle');
    const style = host.querySelector<HTMLButtonElement>('tr[data-row-id="STYLE"] .row-toggle')!;
    const emitted: (string | null)[] = [];
    component.rowToggled.subscribe(id => emitted.push(id));
    expect(toggles[0].getAttribute('aria-expanded')).toBe('false');
    style.click();
    fixture.detectChanges();
    expect(emitted.at(-1)).toBe('STYLE');
    fixture.componentRef.setInput('selectedRowId', 'STYLE');
    fixture.detectChanges();
    expect(style.getAttribute('aria-expanded')).toBe('true');
    expect(toggles[0].getAttribute('aria-expanded')).toBe('false');
    style.click();
    fixture.detectChanges();
    expect(emitted.at(-1)).toBeNull();
  });

  it('orders the rows by weight, biggest first, then as every kit table does', () => {
    const order = (): (string | null)[] =>
      Array.from(host.querySelectorAll<HTMLElement>('tr.row')).map(row =>
        row.getAttribute('data-row-id'),
      );
    const weights = (): number[] => component.sortedViews().map(view => view.row.weight ?? -1);
    expect(weights()).toEqual([...weights()].sort((a, b) => b - a));
    expect(order()).toEqual(component.sortedViews().map(view => view.id));
    expect(host.querySelector('th:first-child .sort-button')).toBeNull();
    host.querySelector<HTMLButtonElement>('th .sort-button')!.click();
    fixture.detectChanges();
    expect(host.querySelector('th[aria-sort]')?.getAttribute('aria-sort')).toBe('ascending');
    expect(weights()).toEqual([...weights()].sort((a, b) => a - b));
    component.sortBy('weight');
    fixture.detectChanges();
    expect(weights()).toEqual([...weights()].sort((a, b) => b - a));
  });

  it('tones a row and its detail red under its minimum and green once it meets it', () => {
    fixture.componentRef.setInput('selectionControlled', true);
    fixture.componentRef.setInput('selectedRowId', 'CORRECTNESS');
    fixture.detectChanges();
    expect(component.views()[0].tone).toBe('danger');
    expect(host.querySelector('.eval-detail.is-fail')).not.toBeNull();
    expect(component.views()[1].tone).toBeNull();
    const [correctness, ...rest] = breakdown.rows;
    fixture.componentRef.setInput('breakdown', {
      ...breakdown,
      rows: [{ ...correctness, score: 80, belowMinimum: false }, ...rest],
    });
    fixture.detectChanges();
    expect(component.views()[0].tone).toBe('success');
  });

  /** One evaluation of a run that was graded per component. */
  const part = (patch: Partial<BreakdownComponent>): BreakdownComponent => ({
    id: 'api',
    state: 'scored',
    earned: 0,
    max: 0,
    suites: [],
    ...patch,
  });

  const withComponents = (...components: BreakdownComponent[]): void => {
    fixture.componentRef.setInput('breakdown', {
      ...breakdown,
      rows: [
        row({
          components,
          suites: [],
          testsPassed: null,
          testsTotal: null,
          failedCases: [],
          belowMinimum: false,
        }),
      ],
    });
    fixture.detectChanges();
    component.toggle(component.views()[0].id);
    fixture.detectChanges();
  };

  it('shows the result of every component with the points it earned and its maximum', () => {
    withComponents(
      part({
        id: 'api',
        earned: 10,
        max: 10,
        suites: [{ id: 'api-basic', approved: true, earned: 10, max: 10 }],
      }),
      part({ id: 'worker', earned: 2, max: 5 }),
    );

    const items = host.querySelectorAll<HTMLElement>('.component');
    expect(items.length).toBe(2);
    expect(items[0].textContent).toContain('api');
    expect(items[0].textContent).toContain('Suite api-basic');
    expect(items[0].textContent).toContain('10 de 10 puntos');
    expect(items[1].textContent).toContain('worker');
    expect(items[1].textContent).toContain('2 de 5 puntos');
  });

  it('shows a compile failure on its own component while the rest keep their score', () => {
    withComponents(
      part({ id: 'api', earned: 10, max: 10 }),
      part({ id: 'worker', state: 'failedCompile', earned: 0, max: 5 }),
    );

    const items = host.querySelectorAll<HTMLElement>('.component');
    expect(items[0].textContent).toContain('10 de 10 puntos');
    expect(items[0].textContent).not.toContain('No compiló');
    expect(items[1].textContent).toContain('No compiló');
    expect(items[1].textContent).toContain('0 de 5 puntos');
    expect((host.textContent ?? '').match(/No compiló/g)?.length).toBe(1);
  });

  it('says a component without hidden tests does not score, never that it failed to compile', () => {
    withComponents(
      part({ id: 'api', state: 'doesNotScore' }),
      part({ id: 'web', state: 'doesNotScore' }),
    );

    const text = host.textContent ?? '';
    expect(text.match(/No puntúa/g)?.length).toBe(2);
    expect(text).not.toContain('No compiló');
  });

  it('shows a component that timed out or ran out of memory in its own state', () => {
    withComponents(
      part({ id: 'slow', state: 'timedOut' }),
      part({ id: 'heavy', state: 'outOfMemory' }),
    );

    const text = host.textContent ?? '';
    expect(text).toContain('Agotó el tiempo');
    expect(text).toContain('Sin memoria');
    expect(text).not.toContain('No compiló');
  });

  it('draws a vertical minimum marker on the score bar', () => {
    fixture.componentRef.setInput('breakdown', {
      kind: 'criteria',
      total: 55,
      passingThreshold: 60,
      thresholdInclusive: true,
      minimumsMet: false,
      rows: [
        row({
          id: 'c1',
          dimension: null,
          label: 'C1',
          score: 40,
          minimum: 60,
          belowMinimum: true,
          contribution: 20,
        }),
        row({
          id: 'c2',
          dimension: null,
          label: 'C2',
          score: 70,
          minimum: 60,
          belowMinimum: false,
          contribution: 35,
        }),
      ],
    });
    fixture.detectChanges();

    const markers = host.querySelectorAll<HTMLElement>('.mini-min');
    expect(markers.length).toBe(2);
    expect(markers[0].style.left).toBe('60%');
  });

  it('scrolls to and focuses the criterion row for an explicit criterion navigation', () => {
    const originalScroll = HTMLElement.prototype.scrollIntoView;
    const scrollCalls: unknown[] = [];
    HTMLElement.prototype.scrollIntoView = function (
      options?: boolean | ScrollIntoViewOptions,
    ): void {
      scrollCalls.push(options);
    };
    try {
      fixture.componentRef.setInput('breakdown', {
        kind: 'criteria',
        total: 80,
        passingThreshold: 60,
        thresholdInclusive: true,
        minimumsMet: true,
        rows: [
          row({ id: 'c1', dimension: null, label: 'C1' }),
          row({ id: 'c2', dimension: null, label: 'C2' }),
        ],
      });
      fixture.componentRef.setInput('selectionControlled', true);
      fixture.componentRef.setInput('selectedRowId', 'c2');
      fixture.detectChanges();
      expect(scrollCalls.length).toBe(0);

      fixture.componentRef.setInput('focusRowRequest', { id: 'c2', seq: 1 });
      fixture.detectChanges();

      expect(scrollCalls.length).toBe(1);
      expect((scrollCalls[0] as ScrollIntoViewOptions).block).toBe('start');
      expect(document.activeElement).toBe(host.querySelector('tr[data-row-id="c2"] .row-toggle'));
    } finally {
      HTMLElement.prototype.scrollIntoView = originalScroll;
    }
  });

  it('opens a collapsed row and focuses its toggle when a focus request arrives', () => {
    fixture.componentRef.setInput('breakdown', {
      kind: 'criteria',
      total: 80,
      passingThreshold: 60,
      thresholdInclusive: true,
      minimumsMet: true,
      rows: [
        row({ id: 'c1', dimension: null, label: 'C1' }),
        row({ id: 'c2', dimension: null, label: 'C2' }),
      ],
    });
    fixture.detectChanges();
    const expanded = (id: string): string | null =>
      host
        .querySelector<HTMLElement>(`tr[data-row-id="${id}"] .row-toggle`)!
        .getAttribute('aria-expanded');
    expect(expanded('c2')).toBe('false');

    fixture.componentRef.setInput('focusRowRequest', { id: 'c2', seq: 1 });
    fixture.detectChanges();

    expect(expanded('c2')).toBe('true');
    expect(document.activeElement).toBe(host.querySelector('tr[data-row-id="c2"] .row-toggle'));
  });

  it('opens the requested row inside an editing session without closing others', () => {
    fixture.componentRef.setInput('breakdown', {
      kind: 'criteria',
      total: 80,
      passingThreshold: 60,
      thresholdInclusive: true,
      minimumsMet: true,
      rows: [
        row({ id: 'c1', dimension: null, label: 'C1' }),
        row({ id: 'c2', dimension: null, label: 'C2' }),
      ],
    });
    fixture.detectChanges();
    const expanded = (id: string): string | null =>
      host
        .querySelector<HTMLElement>(`tr[data-row-id="${id}"] .row-toggle`)!
        .getAttribute('aria-expanded');
    component.startEditingAll();
    fixture.detectChanges();
    const before = expanded('c1');

    fixture.componentRef.setInput('focusRowRequest', { id: 'c2', seq: 1 });
    fixture.detectChanges();

    expect(expanded('c2')).toBe('true');
    expect(expanded('c1')).toBe(before);
  });

  it('shows Qué se evalúa and Cómo sumar más puntaje for automatic and LLM criteria and hides missing ones', () => {
    fixture.componentRef.setInput('breakdown', {
      kind: 'criteria',
      total: 80,
      passingThreshold: 60,
      thresholdInclusive: true,
      minimumsMet: true,
      rows: [
        row({
          id: 'auto_tests',
          dimension: null,
          label: 'Casos de prueba',
          grader: 'automatic',
          description: 'Verifica la salida para entradas límite.',
          scoringGuidance: 'Agregá manejo de listas vacías.',
          feedback: null,
          feedbackLanguage: null,
        }),
        row({
          id: 'llm_quality',
          dimension: null,
          label: 'Claridad del código',
          grader: 'ai',
          description: 'Nombres expresivos y funciones cortas.',
          scoringGuidance: 'Extraé el ciclo interno a un helper.',
          feedback: 'Good naming overall.',
          feedbackLanguage: 'en',
        }),
        row({
          id: 'legacy_row',
          dimension: null,
          label: 'Legado',
          grader: 'ai',
          description: null,
          scoringGuidance: null,
          feedback: 'Comentario legado.',
          feedbackLanguage: null,
        }),
      ],
    });
    fixture.componentRef.setInput('selectionControlled', true);

    fixture.componentRef.setInput('selectedRowId', 'auto_tests');
    fixture.detectChanges();
    let detailText = host.querySelector('.detail-row')?.textContent ?? '';
    expect(detailText).toContain('Qué se evalúa');
    expect(detailText).toContain('Verifica la salida para entradas límite.');
    expect(detailText).toContain('Cómo sumar más puntaje');
    expect(detailText).toContain('Agregá manejo de listas vacías.');
    expect(detailText).not.toContain('Explicación en');

    fixture.componentRef.setInput('selectedRowId', 'llm_quality');
    fixture.detectChanges();
    detailText = host.querySelector('.detail-row')?.textContent ?? '';
    expect(detailText).toContain('Qué se evalúa');
    expect(detailText).toContain('Nombres expresivos y funciones cortas.');
    expect(detailText).toContain('Cómo sumar más puntaje');
    expect(detailText).toContain('Extraé el ciclo interno a un helper.');
    expect(detailText).toContain('Explicación en inglés');

    fixture.componentRef.setInput('selectedRowId', 'legacy_row');
    fixture.detectChanges();
    detailText = host.querySelector('.detail-row')?.textContent ?? '';
    expect(detailText).not.toContain('Qué se evalúa');
    expect(detailText).not.toContain('Cómo sumar más puntaje');
    expect(detailText).not.toContain('Explicación en');
  });

  it('hides the language note when feedbackLanguage matches the active UI language', () => {
    fixture.componentRef.setInput('breakdown', {
      kind: 'criteria',
      total: 90,
      passingThreshold: 60,
      thresholdInclusive: true,
      minimumsMet: true,
      rows: [
        row({
          id: 'llm_es',
          dimension: null,
          label: 'Claridad',
          grader: 'ai',
          feedback: 'Buen trabajo.',
          feedbackLanguage: 'es',
        }),
      ],
    });
    fixture.componentRef.setInput('selectionControlled', true);
    fixture.componentRef.setInput('selectedRowId', 'llm_es');
    fixture.detectChanges();

    expect(host.querySelector('.detail-row')?.textContent).not.toContain('Explicación en');
  });
  it('says the AI is still grading a pending criterion instead of a score', () => {
    fixture.componentRef.setInput('breakdown', {
      kind: 'criteria',
      total: 60,
      passingThreshold: 60,
      thresholdInclusive: true,
      minimumsMet: null,
      provisional: true,
      rows: [
        row({
          id: 'design',
          dimension: null,
          label: 'Design',
          grader: 'ai',
          state: 'aiPending',
          score: null,
          contribution: null,
          weight: 40,
          minimum: null,
          belowMinimum: false,
          testsPassed: null,
          testsTotal: null,
          failedCases: [],
        }),
      ],
    });
    fixture.detectChanges();

    expect(host.querySelector('.note.pending')?.textContent).toContain(
      'La IA todavía está corrigiendo este criterio',
    );
  });

  it('tells when the AI tries a pending criterion again', () => {
    fixture.componentRef.setInput('breakdown', {
      kind: 'criteria',
      total: 60,
      passingThreshold: 60,
      thresholdInclusive: true,
      minimumsMet: null,
      provisional: true,
      rows: [
        row({
          id: 'design',
          dimension: null,
          label: 'Design',
          grader: 'ai',
          state: 'aiPending',
          score: null,
          contribution: null,
          weight: 40,
          minimum: null,
          belowMinimum: false,
          nextAttemptAt: '2026-11-17T15:00:00Z',
        }),
        row({
          id: 'quality',
          dimension: null,
          label: 'Quality',
          grader: 'ai',
          state: 'aiPending',
          score: null,
          contribution: null,
          weight: 20,
          minimum: null,
          belowMinimum: false,
          nextAttemptAt: null,
        }),
      ],
    });
    fixture.detectChanges();

    const hints = Array.from(host.querySelectorAll('.next-attempt'));
    expect(hints.length).toBe(1);
    const hint = hints[0]?.textContent ?? '';
    expect(hint).toContain('Próximo intento:');
    expect(/\d{2}:\d{2}/.test(hint)).toBe(true);
  });

  it('shows one or two strengths and improvements per criterion', () => {
    fixture.componentRef.setInput('breakdown', {
      kind: 'criteria',
      total: 90,
      passingThreshold: 60,
      thresholdInclusive: true,
      minimumsMet: true,
      rows: [
        row({
          id: 'design',
          dimension: null,
          label: 'Design',
          grader: 'ai',
          strengths: ['Nombres claros', 'Funciones cortas'],
          improvements: ['Extraé el ciclo interno'],
        }),
      ],
    });
    fixture.componentRef.setInput('selectionControlled', true);
    fixture.componentRef.setInput('selectedRowId', 'design');
    fixture.detectChanges();

    const detail = host.querySelector('.detail-row')?.textContent ?? '';
    expect(detail).toContain('Lo que está bien');
    expect(detail).toContain('Nombres claros');
    expect(detail).toContain('Funciones cortas');
    expect(detail).toContain('Qué mejorar');
    expect(detail).toContain('Extraé el ciclo interno');
  });

  describe('grade rectification publishing contract', () => {
    const criteriaBreakdown: ResultBreakdown = {
      kind: 'criteria',
      total: 65,
      passingThreshold: 60,
      thresholdInclusive: true,
      minimumsMet: true,
      rows: [
        row({
          id: 'c1',
          dimension: null,
          label: 'Diseño',
          grader: 'ai',
          weight: 33.33,
          score: 80,
          contribution: 26.66,
          minimum: 60,
          belowMinimum: false,
        }),
        row({
          id: 'c2',
          dimension: null,
          label: 'Tests determinísticos',
          grader: 'automatic',
          weight: 3,
          score: 50,
          contribution: 1.5,
          minimum: 50,
          belowMinimum: false,
        }),
        row({
          id: 'c3',
          dimension: null,
          label: 'No aplicable',
          grader: 'ai',
          state: 'notApplicable',
          weight: 0,
          score: null,
          contribution: null,
          minimum: null,
          belowMinimum: false,
        }),
      ],
    };

    const emitted: (RectificationDraft | null)[] = [];

    beforeEach(() => {
      emitted.length = 0;
      component.draftChange.subscribe(draft => emitted.push(draft));
      fixture.componentRef.setInput('breakdown', criteriaBreakdown);
      fixture.componentRef.setInput('teacherPreview', true);
      fixture.componentRef.setInput('expectedRevision', 4);
      fixture.detectChanges();
    });

    it('validates score boundaries (0 and 100 valid; negatives, >100, >2 decimals, NaN and empty invalid without clamping)', () => {
      const view = component.views()[0];
      component.startEditingAll();
      fixture.detectChanges();

      const scoreInput = fixture.debugElement.query(By.css('[data-invalid-score-id]'))
        .componentInstance as GenericInput;

      for (const valid of ['0', '100', '83.33']) {
        scoreInput.value.set(valid);
        fixture.detectChanges();
        expect(component.scoreError(view)).toBe('');
        expect(scoreInput.error()).toBe('');
      }

      for (const invalid of ['-0.01', '100.001', '25.123', 'abc', '']) {
        scoreInput.value.set(invalid);
        fixture.detectChanges();
        expect(component.editingRow(view.id)?.scoreText).toBe(invalid);
        expect(component.scoreError(view)).not.toBe('');
        expect(scoreInput.error()).not.toBe('');
        component.saveAllPreviews();
        expect(component.isEditingSession()).toBe(true);
        expect(component.savedPreviews().has(view.id)).toBe(false);
      }
    });

    it('preserves canonical score 83.33 with small weights (3 and 33.33) without round-trip drift', () => {
      const [c1, c2] = component.views();
      component.startEditingAll();
      component.changeScoreText(c1, '83.33');
      component.changeScoreText(c2, '83.33');
      component.saveAllPreviews();
      fixture.detectChanges();

      expect(emitted.at(-1)).toEqual({
        scores: {
          kind: 'criteria',
          criteria: [
            { criterionId: 'c1', score: 83.33 },
            { criterionId: 'c2', score: 83.33 },
          ],
        },
        expectedRevision: 4,
        criterionFeedback: {},
        estimatedScore: 30.27,
        belowMinimum: false,
        editingOpen: false,
        invalid: false,
      });
    });

    it('computes and emits 2-decimal score when editing contribution, without feedback in payload', () => {
      const [, c2] = component.views();
      component.startEditingAll();
      component.changePreview(c2.id, { feedback: 'Borrador local no incluido en nota' });
      component.changeContributionText(c2, '1'); // 1 / 3 * 100 = 33.33
      component.saveAllPreviews();
      fixture.detectChanges();

      expect(emitted.at(-1)).toEqual({
        scores: {
          kind: 'criteria',
          criteria: [{ criterionId: 'c2', score: 33.33 }],
        },
        expectedRevision: 4,
        criterionFeedback: {},
        estimatedScore: 27.66,
        belowMinimum: true,
        editingOpen: false,
        invalid: false,
      });
    });

    it('turns the primary button of the session into "Publicar rectificación", enabled once something changed', () => {
      const view = component.views()[0];
      component.startEditingAll();
      fixture.detectChanges();

      const primary = (): GenericButton =>
        fixture.debugElement.queryAll(By.css('.criterion-actions generic-button'))[1]
          .componentInstance as GenericButton;
      expect(host.querySelector('.rectification-publish')).toBeNull();
      expect(host.textContent).not.toContain(
        'Guardá o cancelá la edición abierta antes de publicar.',
      );
      expect(host.textContent).not.toContain('Cambiar solo la nota total');
      expect(host.querySelector('.criterion-actions')?.textContent).toMatch(
        /Publicar rectificación|rectification\.publishAction/,
      );
      expect(primary().disabled()).toBe(true);

      component.changeScoreText(view, '90');
      fixture.detectChanges();
      expect(primary().disabled()).toBe(false);
    });

    it('opens the confirmation with everything edited in the session and publishes the criteria', () => {
      const requests: RectificationPublicationRequest[] = [];
      component.publicationRequested.subscribe(request => requests.push(request));
      const [c1] = component.views();
      component.startEditingAll();
      component.changeScoreText(c1, '92');
      fixture.detectChanges();

      component.requestPublish();
      fixture.detectChanges();
      expect(component.publishOpen()).toBe(true);
      expect(component.isEditingSession()).toBe(false);
      expect(component.publishHasScores()).toBe(true);
      expect(component.publishSummary().length).toBeGreaterThan(0);

      component.publishRectification({ reason: 'Faltaba un caso', minimumsWaived: false });
      expect(component.publishOpen()).toBe(false);
      expect(requests).toEqual([
        {
          adjustment: {
            reason: 'Faltaba un caso',
            expectedRevision: 4,
            criteria: [{ criterionId: 'c1', score: 92 }],
          },
          criterionFeedback: {},
        },
      ]);

      component.publishRectification({ reason: 'Con dispensa', minimumsWaived: true });
      expect(requests[1]?.adjustment).toEqual({
        reason: 'Con dispensa',
        expectedRevision: 4,
        minimumsWaived: true,
        criteria: [{ criterionId: 'c1', score: 92 }],
      });
    });

    it('gives the session back with its edits when the confirmation is cancelled', () => {
      const requests: RectificationPublicationRequest[] = [];
      component.publicationRequested.subscribe(request => requests.push(request));
      const [c1] = component.views();
      component.startEditingAll();
      component.changeScoreText(c1, '92');

      component.requestPublish();
      component.cancelPublish();

      expect(component.publishOpen()).toBe(false);
      expect(component.isEditingSession()).toBe(true);
      expect(component.savedPreviews().size).toBe(0);
      expect(component.editingRows().get(c1.id)?.scoreText).toBe('92');
      expect(requests.length).toBe(0);
    });

    it('does not open the confirmation while a score is invalid', () => {
      const [c1] = component.views();
      component.startEditingAll();
      component.changeScoreText(c1, 'abc');

      component.requestPublish();

      expect(component.publishOpen()).toBe(false);
      expect(component.isEditingSession()).toBe(true);
    });

    it('turns the total row into the final grade input, which follows the criteria live', () => {
      const [c1] = component.views();
      component.startEditingAll();
      fixture.detectChanges();

      const input = (): HTMLInputElement | null =>
        host.querySelector<HTMLInputElement>('tfoot .final-grade input');
      expect(input()).not.toBeNull();
      expect(host.querySelector('tfoot .final-grade')?.textContent).toMatch(
        /Nota final|finalLabel/,
      );
      expect(component.directMode()).toBe(false);
      const before = component.finalInputText();

      component.changeScoreText(c1, '10');
      fixture.detectChanges();
      expect(component.finalInputText()).not.toBe(before);
      expect(input()?.value).toBe(component.finalInputText());
    });

    it('typing another final grade locks the criteria and publishes the global grade', () => {
      const requests: RectificationPublicationRequest[] = [];
      component.publicationRequested.subscribe(request => requests.push(request));
      const [c1] = component.views();
      component.startEditingAll();
      component.changeScoreText(c1, '10');

      component.onFinalInput('88,5');
      fixture.detectChanges();

      expect(component.directMode()).toBe(true);
      expect(component.directFinal()).toBe(88.5);
      expect(component.canEditScore(c1.row)).toBe(false);
      expect(Number(component.editingRows().get(c1.id)?.scoreText)).toBe(c1.row.score ?? 0);
      expect(component.estimatedTotalNumber()).toBe(88.5);
      expect(host.querySelector('tfoot .final-grade .hint')).toBeNull();
      const finalInput = host.querySelector<HTMLInputElement>('tfoot .final-grade input');
      const describedByIds = (finalInput?.getAttribute('aria-describedby') ?? '').split(/\s+/);
      expect(describedByIds).toContain(component.finalGradeHelpId);
      expect(host.querySelector(`#${component.finalGradeHelpId}`)?.textContent?.trim()).toContain(
        'reemplaza el cálculo por criterios',
      );

      component.requestPublish();
      expect(component.publishOpen()).toBe(true);
      expect(component.publishHasScores()).toBe(true);
      component.publishRectification({ reason: 'No estoy de acuerdo', minimumsWaived: true });

      expect(requests).toEqual([
        {
          adjustment: null,
          globalGrade: { quality: 88.5, reason: 'No estoy de acuerdo', minimumsWaived: true },
          criterionFeedback: {},
        },
      ]);
      // Preserved if publication fails; editing session & controls remain open for retry until rectificationReset.
      expect(component.directMode()).toBe(true);
      expect(component.directFinalText()).toBe('88,5');
      expect(component.isEditingSession()).toBe(true);
      fixture.detectChanges();
      expect(host.querySelector<HTMLInputElement>('tfoot .final-grade input')?.value).toBe('88,5');
      expect(host.querySelector('.rectification-footer .criterion-actions')).not.toBeNull();
      fixture.componentRef.setInput('rectificationReset', 1);
      fixture.detectChanges();
      expect(component.directMode()).toBe(false);
      expect(component.isEditingSession()).toBe(false);
    });

    it('starts the final grade in the direct mode with the grade in force when it is a global grade', () => {
      const requests: RectificationPublicationRequest[] = [];
      component.publicationRequested.subscribe(request => requests.push(request));
      fixture.componentRef.setInput('globalGrade', 75);
      fixture.detectChanges();

      component.startEditingAll();
      fixture.detectChanges();

      expect(component.directMode()).toBe(true);
      expect(component.finalInputText()).toBe('75');
      expect(host.querySelector<HTMLInputElement>('tfoot .final-grade input')?.value).toBe('75');
      expect(host.querySelector('tfoot .final-grade .hint')).toBeNull();
      expect(host.textContent).not.toContain('Nota final cargada a mano');
      expect(host.textContent).not.toContain('Volver a calcular por criterios');
      expect(component.sessionChanged()).toBe(false);
      expect(host.querySelectorAll('tbody tr.row input').length).toBe(0);
      expect(host.querySelectorAll('tbody tr.row app-rubric-weight-slider').length).toBe(0);
      const miniBars = host.querySelectorAll<HTMLElement>('.mini.is-editable[role="slider"]');
      expect(miniBars.length).toBe(2);
      // The criterion controls stay usable in direct mode; touching one returns to the criteria.
      expect(
        Array.from(miniBars).every(
          el => el.getAttribute('aria-disabled') !== 'true' && el.hasAttribute('tabindex'),
        ),
      ).toBe(true);

      // Typing the same grade publishes nothing; a different one does.
      component.onFinalInput('80');
      expect(component.sessionChanged()).toBe(true);
      component.requestPublish();
      component.publishRectification({ reason: 'Otra vez', minimumsWaived: false });
      expect(requests[0]?.globalGrade).toEqual({ quality: 80, reason: 'Otra vez' });
    });

    it('shows the score controls in direct mode and leaves it when a criterion score changes', () => {
      fixture.componentRef.setInput('globalGrade', 75);
      fixture.detectChanges();
      component.startEditingAll();
      fixture.detectChanges();

      expect(component.directMode()).toBe(true);
      const detail = host.querySelector('.detail-row');
      expect(detail?.querySelector('app-rubric-weight-slider')).not.toBeNull();
      expect(detail?.querySelector('generic-input')).not.toBeNull();

      component.changeScore(component.views()[0], 40);
      fixture.detectChanges();
      expect(component.directMode()).toBe(false);
    });

    it('implicitly returns from the grade in force to criteria calculation on clear or typing criteria total', () => {
      fixture.componentRef.setInput('globalGrade', 75);
      fixture.detectChanges();
      component.startEditingAll();
      fixture.detectChanges();

      const criteriaTotal = component.criteriaTotalNumber();
      expect(criteriaTotal).not.toBeNull();
      expect(criteriaTotal).not.toBe(75);

      component.onFinalInput(String(criteriaTotal));
      fixture.detectChanges();

      expect(component.directMode()).toBe(false);
      expect(component.canEditScore(component.views()[0].row)).toBe(true);
      expect(component.finalInputText()).not.toBe('75');
      const miniBars = host.querySelectorAll<HTMLElement>('.mini.is-editable[role="slider"]');
      expect(
        Array.from(miniBars).every(
          el => !el.hasAttribute('aria-disabled') && el.getAttribute('tabindex') === '0',
        ),
      ).toBe(true);
    });

    it('keeps the final grade by criteria when no global grade is in force', () => {
      component.startEditingAll();
      expect(component.directMode()).toBe(false);
    });

    it('implicitly returns to criteria calculation when clearing Nota final, also after editing criteria', () => {
      const [c1] = component.views();
      component.startEditingAll();
      component.changeScoreText(c1, '60');
      const criteriaBeforeDirect = component.criteriaTotalNumber();
      expect(criteriaBeforeDirect).not.toBeNull();
      component.onFinalInput('12');
      expect(component.directMode()).toBe(true);

      component.onFinalInput('');
      fixture.detectChanges();

      expect(component.directMode()).toBe(false);
      expect(component.canEditScore(c1.row)).toBe(true);
      expect(component.finalInputText()).not.toBe('12');
      expect(component.estimatedTotalNumber()).not.toBe(12);
    });

    it('does not switch to the direct mode when the typed grade is the estimate itself', () => {
      component.startEditingAll();
      const estimate = String(component.estimatedTotalNumber());

      component.onFinalInput(estimate);

      expect(component.directMode()).toBe(false);
    });

    it('does not open the confirmation with an invalid typed grade', () => {
      component.startEditingAll();
      component.onFinalInput('150');
      fixture.detectChanges();

      expect(component.finalInputError()).not.toBe('');
      component.requestPublish();
      expect(component.publishOpen()).toBe(false);
    });

    it('reports belowMinimum=true in draft when any applicable criterion (even unedited) is below minimum, and false otherwise', () => {
      // Unedited c2 has score 50 >= minimum 50. Edit c1 to 55 < minimum 60 -> belowMinimum=true.
      const [c1, c2] = component.views();
      component.startEditingAll();
      component.changeScoreText(c1, '55');
      component.saveAllPreviews();
      fixture.detectChanges();

      expect(emitted.at(-1)?.belowMinimum).toBe(true);

      // Now raise c1 to 70 (>= 60), while unedited c2 is already below its minimum (e.g. 40 < 50).
      fixture.componentRef.setInput('breakdown', {
        ...criteriaBreakdown,
        rows: [
          criteriaBreakdown.rows[0],
          { ...criteriaBreakdown.rows[1], score: 40, belowMinimum: true },
        ],
      });
      component.startEditingAll();
      component.changeScoreText(c1, '70');
      component.saveAllPreviews();
      fixture.detectChanges();

      expect(emitted.at(-1)?.belowMinimum).toBe(true);

      // When all criteria meet their own minimums (even if global passingThreshold is not met), belowMinimum=false.
      fixture.componentRef.setInput('breakdown', {
        ...criteriaBreakdown,
        passingThreshold: 95,
        rows: [
          { ...criteriaBreakdown.rows[0], minimum: 60 },
          { ...criteriaBreakdown.rows[1], score: 60, minimum: 50, belowMinimum: false },
        ],
      });
      component.startEditingAll();
      component.changeScoreText(c2, '60');
      component.saveAllPreviews();
      fixture.detectChanges();

      expect(emitted.at(-1)?.belowMinimum).toBe(false);
    });

    it('enables editing on dimensions (including CUSTOM_CRITERIA) and handles correctness cap bidirectionally', () => {
      const dimBreakdown: ResultBreakdown = {
        kind: 'dimensions',
        total: 68,
        passingThreshold: 60,
        thresholdInclusive: true,
        minimumsMet: true,
        rows: [
          row({
            id: 'CORRECTNESS',
            dimension: 'CORRECTNESS',
            weight: 80,
            score: 60,
            contribution: 48,
            minimum: 50,
            belowMinimum: false,
            cappedByCorrectness: false,
          }),
          row({
            id: 'STYLE',
            dimension: 'STYLE',
            measuredBy: 'STATIC',
            weight: 20,
            score: 100,
            contribution: 20,
            minimum: null,
            belowMinimum: false,
            cappedByCorrectness: false,
          }),
          row({
            id: 'CUSTOM_CRITERIA',
            dimension: 'CUSTOM_CRITERIA',
            weight: 0,
            score: 100,
            contribution: 0,
            minimum: null,
            belowMinimum: false,
          }),
        ],
      };

      fixture.componentRef.setInput('breakdown', dimBreakdown);
      fixture.detectChanges();

      // Weight 0 row is not shown/editable; CORRECTNESS and STYLE are editable; dimensions have no minimum veto.
      expect(component.views().length).toBe(2);
      const [corr, style] = component.views();
      expect(component.canEditRow(corr.row)).toBe(true);
      expect(component.canEditRow(style.row)).toBe(true);

      // Drop CORRECTNESS to 49 (< 50): STYLE keeps score 100, contribution becomes 0, total becomes 39.2.
      component.startEditingAll();
      component.changeScoreText(corr, '49');
      component.saveAllPreviews();
      fixture.detectChanges();

      expect(component.views()[1].row.score).toBe(100);
      expect(component.views()[1].row.contribution).toBe(0);
      expect(component.views()[1].row.cappedByCorrectness).toBe(true);
      expect(component.totalText()).toBe('39,2');

      // Editing STYLE while capped shows the cap notice and preserves its score.
      component.startEditingAll();
      component.toggle(component.views()[1].id);
      fixture.detectChanges();
      expect(host.textContent).toContain('No va a sumar hasta que Correctitud llegue al umbral.');
      component.changeScoreText(component.views()[1], '85');
      component.saveAllPreviews();
      expect(component.views()[1].row.score).toBe(85);
      expect(component.views()[1].row.contribution).toBe(0);

      // Raise CORRECTNESS to exactly 50 (equality restores): STYLE contribution restores using saved score 85 -> 17.
      component.startEditingAll();
      component.changeScoreText(component.views()[0], '50');
      component.saveAllPreviews();
      fixture.detectChanges();

      expect(component.views()[0].row.belowMinimum).toBe(false);
      expect(component.views()[1].row.score).toBe(85);
      expect(component.views()[1].row.contribution).toBe(17);
      expect(component.views()[1].row.cappedByCorrectness).toBe(false);
      expect(component.totalText()).toBe('57');

      // Dimensions never trigger destructive minimum veto.
      expect(component.anyCriterionBelowMinimum()).toBe(false);

      // Emits dimensions payload in draftChange.
      fixture.detectChanges();
      expect(emitted.at(-1)).toEqual({
        scores: {
          kind: 'dimensions',
          dimensions: [
            { dimension: 'CORRECTNESS', score: 50 },
            { dimension: 'STYLE', score: 85 },
          ],
        },
        expectedRevision: 4,
        criterionFeedback: {},
        estimatedScore: 57,
        belowMinimum: false,
        editingOpen: false,
        invalid: false,
      });
    });

    it('hides edit and publish controls with translated notice when criteriaEditingDisabled is true', () => {
      const [c1] = component.views();
      component.toggle(c1.id);
      fixture.componentRef.setInput('criteriaEditingDisabled', true);
      fixture.detectChanges();

      expect(host.textContent).toContain(
        'La rectificación por criterios y dimensiones está deshabilitada temporalmente.',
      );
      expect(host.querySelector('.rectification-footer')).toBeNull();
      expect(host.textContent).not.toContain('Editar rúbrica');
      expect(component.views().length).toBe(2);
    });

    it('preserves local edits across breakdown/revision changes and clears only on rectificationReset', () => {
      const [c1] = component.views();
      component.startEditingAll();
      component.changeScoreText(c1, '92');
      component.saveAllPreviews();

      fixture.componentRef.setInput('breakdown', { ...criteriaBreakdown, total: 66 });
      fixture.componentRef.setInput('expectedRevision', 5);
      fixture.detectChanges();

      expect(component.savedPreviews().get('c1')?.score).toBe(92);
      expect(component.rectificationDraft()?.expectedRevision).toBe(5);

      fixture.componentRef.setInput('rectificationReset', 1);
      fixture.detectChanges();

      expect(component.savedPreviews().size).toBe(0);
      expect(component.isEditingSession()).toBe(false);
      expect(component.rectificationDraft()).toBeNull();
    });

    it('does not start a new session while rectificationBusy is true', () => {
      fixture.componentRef.setInput('rectificationBusy', true);
      fixture.detectChanges();

      component.startEditingAll();
      fixture.detectChanges();
      expect(component.isEditingSession()).toBe(false);
    });

    it('renders original -> rectified score and contribution with accessible context', () => {
      fixture.componentRef.setInput('breakdown', {
        ...criteriaBreakdown,
        rows: [
          row({
            id: 'c1',
            dimension: null,
            label: 'Diseño',
            weight: 50,
            score: 80,
            contribution: 40,
            originalScore: 50,
            originalContribution: 25,
            minimum: 60,
            belowMinimum: false,
          }),
        ],
      });
      fixture.detectChanges();

      expect(host.textContent).toContain('50 →');
      expect(host.textContent).toContain('25 →');
      expect(host.textContent).toContain('Logro original 50, rectificado a 80');
      expect(host.textContent).toContain('Aporte original 25, rectificado a 40');
    });

    it('updates student view and total live before saving when CORRECTNESS crosses cap threshold in both directions and reverts on cancel', () => {
      const dimBreakdown: ResultBreakdown = {
        kind: 'dimensions',
        total: 68,
        passingThreshold: 60,
        thresholdInclusive: true,
        minimumsMet: true,
        rows: [
          row({
            id: 'CORRECTNESS',
            dimension: 'CORRECTNESS',
            weight: 80,
            score: 60,
            contribution: 48,
            minimum: 50,
            belowMinimum: false,
            cappedByCorrectness: false,
          }),
          row({
            id: 'STYLE',
            dimension: 'STYLE',
            measuredBy: 'STATIC',
            weight: 20,
            score: 100,
            contribution: 20,
            minimum: null,
            belowMinimum: false,
            cappedByCorrectness: false,
          }),
        ],
      };

      fixture.componentRef.setInput('breakdown', dimBreakdown);
      fixture.detectChanges();

      const corr = component.views()[0];
      component.startEditingAll();
      // Move CORRECTNESS to 49 WITHOUT saving: STYLE must show capped/0 and total 39,2 in DOM.
      component.changeScoreText(corr, '49');
      fixture.detectChanges();

      expect(component.views()[1].row.score).toBe(100);
      expect(component.views()[1].row.contribution).toBe(0);
      expect(component.views()[1].row.cappedByCorrectness).toBe(true);
      expect(component.totalText()).toBe('39,2');
      expect(host.querySelector<HTMLInputElement>('tfoot .final-grade input')?.value).toBe('39,2');
      expect(host.querySelector('tbody')?.textContent).toContain('No suma');

      // Move CORRECTNESS to exact threshold 50 WITHOUT saving: STYLE restores to 20 and total to 60.
      component.changeScoreText(corr, '50');
      fixture.detectChanges();

      expect(component.views()[1].row.contribution).toBe(20);
      expect(component.views()[1].row.cappedByCorrectness).toBe(false);
      expect(component.totalText()).toBe('60');
      expect(host.querySelector<HTMLInputElement>('tfoot .final-grade input')?.value).toBe('60');

      // Cancel without saving reverts to original 68 and STYLE 20.
      component.cancelEditingSession();
      component.confirmCancelSession();
      fixture.detectChanges();

      expect(component.views()[1].row.contribution).toBe(20);
      expect(component.totalText()).toBe('68');

      // Reverse direction: start below threshold (49, total 39.2), move live to 50 -> restores, cancel -> reverts to 39,2.
      fixture.componentRef.setInput('breakdown', {
        ...dimBreakdown,
        total: 39.2,
        minimumsMet: false,
        rows: [
          { ...dimBreakdown.rows[0], score: 49, contribution: 39.2, belowMinimum: true },
          { ...dimBreakdown.rows[1], contribution: 0, cappedByCorrectness: true },
        ],
      });
      fixture.detectChanges();

      const lowCorr = component.views()[0];
      component.startEditingAll();
      component.changeScoreText(lowCorr, '50');
      fixture.detectChanges();
      expect(component.views()[1].row.contribution).toBe(20);
      expect(component.totalText()).toBe('60');

      component.cancelEditingSession();
      component.confirmCancelSession();
      fixture.detectChanges();
      expect(component.views()[1].row.contribution).toBe(0);
      expect(component.views()[1].row.cappedByCorrectness).toBe(true);
      expect(component.totalText()).toBe('39,2');
    });

    it('revalidates saved edits against current snapshot, preserves them with warning if stale, and requires integer expectedRevision >= 1', () => {
      const [c1, c2] = component.views();
      component.startEditingAll();
      component.changeScoreText(c1, '90');
      component.changeScoreText(c2, '75');
      component.saveAllPreviews();
      fixture.detectChanges();
      expect(component.rectificationDraft()?.invalid).toBe(false);

      // expectedRevision 0, -1, or non-integer marks draft invalid.
      for (const badRevision of [0, -1, 1.5]) {
        fixture.componentRef.setInput('expectedRevision', badRevision);
        fixture.detectChanges();
        expect(component.rectificationDraft()?.invalid).toBe(true);
      }

      fixture.componentRef.setInput('expectedRevision', 4);
      // Snapshot refresh turns c2 into notApplicable (or weight 0).
      fixture.componentRef.setInput('breakdown', {
        ...criteriaBreakdown,
        rows: [
          criteriaBreakdown.rows[0],
          { ...criteriaBreakdown.rows[1], state: 'notApplicable', weight: 0 },
        ],
      });
      fixture.detectChanges();

      // Local saved edit is preserved (not silently dropped), warning is shown, and draft is invalid.
      expect(component.savedPreviews().get('c2')?.score).toBe(75);
      expect(component.invalidSavedEdits().map(item => item.id)).toEqual(['c2']);
      expect(component.rectificationDraft()?.invalid).toBe(true);
      expect(host.textContent).toContain('Tests determinísticos');
    });

    it('edits CUSTOM_CRITERIA with positive weight and emits a single dimension payload', () => {
      fixture.componentRef.setInput('breakdown', {
        kind: 'dimensions',
        total: 76,
        passingThreshold: 60,
        thresholdInclusive: true,
        minimumsMet: true,
        rows: [
          row({
            id: 'CORRECTNESS',
            dimension: 'CORRECTNESS',
            weight: 75,
            score: 80,
            contribution: 60,
            minimum: 50,
            belowMinimum: false,
          }),
          row({
            id: 'CUSTOM_CRITERIA',
            dimension: 'CUSTOM_CRITERIA',
            weight: 25,
            score: 64,
            contribution: 16,
            minimum: null,
            belowMinimum: false,
          }),
        ],
      });
      fixture.detectChanges();

      const custom = component.views()[1];
      expect(custom.id).toBe('CUSTOM_CRITERIA');
      expect(component.canEditRow(custom.row)).toBe(true);

      component.startEditingAll();
      component.changeScoreText(custom, '80');
      component.saveAllPreviews();
      fixture.detectChanges();

      expect(emitted.at(-1)?.scores).toEqual({
        kind: 'dimensions',
        dimensions: [{ dimension: 'CUSTOM_CRITERIA', score: 80 }],
      });
    });

    it('excludes weight 0 criteria from anyCriterionBelowMinimum', () => {
      fixture.componentRef.setInput('breakdown', {
        ...criteriaBreakdown,
        rows: [
          { ...criteriaBreakdown.rows[0], score: 80, minimum: 60, belowMinimum: false },
          {
            ...criteriaBreakdown.rows[1],
            weight: 0,
            score: 10,
            minimum: 60,
            belowMinimum: true,
          },
        ],
      });
      fixture.detectChanges();

      const [c1] = component.views();
      component.startEditingAll();
      component.changeScoreText(c1, '85');
      component.saveAllPreviews();
      fixture.detectChanges();

      expect(component.anyCriterionBelowMinimum()).toBe(false);
      expect(component.rectificationDraft()?.belowMinimum).toBe(false);
    });

    it('tracks feedbackChanged separately from scoreChanged and avoids false scoreChanged when returning to original score', () => {
      fixture.componentRef.setInput('editableFeedbackIds', ['c1']);
      fixture.detectChanges();

      const [c1] = component.views();
      component.startEditingAll();
      component.changeScore(c1, 90);
      component.changeScore(c1, 80); // back to original 80
      component.changePreview(c1.id, { feedback: 'Explicación aclarada' });
      component.saveAllPreviews();
      fixture.detectChanges();

      const saved = component.savedPreviews().get('c1');
      expect(saved?.scoreChanged).toBe(false);
      expect(saved?.feedbackChanged).toBe(true);
      expect(component.hasSavedScoreEdits()).toBe(false);
      expect(component.hasSavedFeedbackEdits()).toBe(true);
    });

    it('emits text-only draft with scores=null when only criterionFeedback is edited', () => {
      fixture.componentRef.setInput('editableFeedbackIds', ['c1']);
      fixture.detectChanges();

      const [c1] = component.views();
      component.startEditingAll();
      component.changePreview(c1.id, { feedback: 'Nueva explicación sin nota' });
      component.saveAllPreviews();
      fixture.detectChanges();

      expect(emitted.at(-1)).toEqual({
        scores: null,
        expectedRevision: 4,
        criterionFeedback: { c1: 'Nueva explicación sin nota' },
        estimatedScore: 65,
        belowMinimum: false,
        editingOpen: false,
        invalid: false,
      });
    });

    it('preserves pending feedbackChanged when reopening row via views() and saving a score-only edit (Fix 1)', () => {
      fixture.componentRef.setInput('editableFeedbackIds', ['c1']);
      fixture.detectChanges();

      const [c1] = component.views();
      component.startEditingAll();
      component.changePreview(c1.id, { feedback: 'Explicación pendiente' });
      component.saveAllPreviews();
      fixture.detectChanges();

      // Reopen via updated views() (whose row.feedback now shows the saved preview) and edit only score
      const [reopened] = component.views();
      expect(reopened.row.feedback).toBe('Explicación pendiente');
      component.startEditingAll();
      component.changeScoreText(reopened, '92');
      component.saveAllPreviews();
      fixture.detectChanges();

      const saved = component.savedPreviews().get('c1');
      expect(saved?.scoreChanged).toBe(true);
      expect(saved?.score).toBe(92);
      expect(saved?.feedbackChanged).toBe(true);
      expect(saved?.feedback).toBe('Explicación pendiente');
    });

    it('applies acknowledgedScores and acknowledgedFeedback by snapshot without wiping newer local edits (Fix 2)', () => {
      fixture.componentRef.setInput('editableFeedbackIds', ['c1']);
      fixture.detectChanges();

      const [c1] = component.views();
      component.startEditingAll();
      component.changeScoreText(c1, '92');
      component.changePreview(c1.id, { feedback: 'Texto viejo' });
      component.saveAllPreviews();
      fixture.detectChanges();

      // Teacher edits a newer text before old feedback ack arrives
      component.startEditingAll();
      component.changePreview(c1.id, { feedback: 'Texto NUEVO' });
      component.saveAllPreviews();
      fixture.detectChanges();

      // Old feedback ack arrives for 'Texto viejo' -> must NOT wipe 'Texto NUEVO'
      fixture.componentRef.setInput('acknowledgedFeedback', {
        seq: 1,
        feedback: { c1: 'Texto viejo' },
      });
      fixture.detectChanges();
      expect(component.savedPreviews().get('c1')?.feedbackChanged).toBe(true);
      expect(component.savedPreviews().get('c1')?.feedback).toBe('Texto NUEVO');

      // Matching score ack clears score while keeping 'Texto NUEVO'
      fixture.componentRef.setInput('acknowledgedScores', {
        seq: 2,
        reason: 'Motivo viejo',
        scores: { c1: 92 },
      });
      fixture.detectChanges();
      expect(component.savedPreviews().get('c1')?.scoreChanged).toBe(false);
      expect(component.savedPreviews().get('c1')?.feedbackChanged).toBe(true);
      expect(component.savedPreviews().get('c1')?.feedback).toBe('Texto NUEVO');

      // Matching feedback ack clears 'Texto NUEVO'
      fixture.componentRef.setInput('acknowledgedFeedback', {
        seq: 3,
        feedback: { c1: 'Texto NUEVO' },
      });
      fixture.detectChanges();
      expect(component.savedPreviews().size).toBe(0);
    });

    it('shows muted note and no textarea when editableFeedbackIds is omitted (default []), and allows text-only publish under 503 with saved scores (Fix 4 & 5)', () => {
      // Default editableFeedbackIds is [] -> no textarea
      const [c1] = component.views();
      component.startEditingAll();
      fixture.detectChanges();
      expect(host.querySelector('.preview-note-muted')?.textContent).toContain(
        'La explicación de esta fila no se puede editar desde acá.',
      );
      component.cancelEditingSession();

      // Save both score and text, then 503 criteriaEditingDisabled arrives
      fixture.componentRef.setInput('editableFeedbackIds', ['c1']);
      fixture.detectChanges();
      component.startEditingAll();
      component.changeScoreText(component.views()[0], '94');
      component.changePreview(c1.id, { feedback: 'Texto con 503 en scores' });
      component.saveAllPreviews();
      fixture.componentRef.setInput('criteriaEditingDisabled', true);
      fixture.detectChanges();

      // Draft exposes ONLY text; saved score stays preserved locally
      expect(emitted.at(-1)).toEqual({
        scores: null,
        expectedRevision: 4,
        criterionFeedback: { c1: 'Texto con 503 en scores' },
        estimatedScore: 32.83,
        belowMinimum: false,
        editingOpen: false,
        invalid: false,
      });
      expect(component.savedPreviews().get('c1')?.scoreChanged).toBe(true);
      expect(component.savedPreviews().get('c1')?.score).toBe(94);
    });

    it('keeps invalidSavedEdits warning visible even when ALL saved score edits are invalid (Fix 4)', () => {
      const [c1] = component.views();
      component.startEditingAll();
      component.changeScoreText(c1, '90');
      component.saveAllPreviews();
      fixture.detectChanges();

      // Snapshot changes so c1 has weight 0 (invalid)
      fixture.componentRef.setInput('breakdown', {
        ...criteriaBreakdown,
        rows: [{ ...criteriaBreakdown.rows[0], weight: 0 }, criteriaBreakdown.rows[1]],
      });
      fixture.detectChanges();

      expect(component.hasSavedScoreEdits()).toBe(false);
      expect(component.hasAnySavedScoreEdits()).toBe(true);
      expect(component.invalidSavedEdits().length).toBe(1);
      expect(host.textContent).toContain('ya no se pueden aplicar en la revisión vigente');
    });

    it('blocks all score controls and handlers during feedbackBusy (Fix 7)', () => {
      const [c1] = component.views();
      component.startEditingAll();
      fixture.componentRef.setInput('feedbackBusy', true);
      fixture.detectChanges();

      component.changeScore(c1, 95);
      component.changeScoreText(c1, '95');
      component.changeContributionText(c1, '30');
      expect(component.editingRow(c1.id)?.scoreText).toBe('80');

      const miniBar = host.querySelector<HTMLElement>('.mini.is-editable[role="slider"]');
      expect(miniBar?.getAttribute('aria-disabled')).toBe('true');
    });

    it('keeps mini bars static outside editing, makes them draggable & keyboard-operable during editing without rubric-weight-slider/input in cell', () => {
      fixture.componentRef.setInput('editableFeedbackIds', ['c1']);
      fixture.detectChanges();

      // Static outside editing: no role="slider", no tabindex
      expect(host.querySelectorAll('tbody tr.row .mini[role="slider"]').length).toBe(0);
      expect(host.querySelectorAll('tbody tr.row .mini[tabindex]').length).toBe(0);

      // Pre-open c2 in read mode before entering editing
      component.toggle('c2');
      fixture.detectChanges();
      expect(component.isOpen('c2')).toBe(true);
      expect(component.isOpen('c1')).toBe(false);

      component.startEditingAll();
      fixture.detectChanges();

      // Pre-opened c2 stays open and the first editable row (c1) opens too; no input or rubric-weight-slider in table cells
      expect(component.isOpen('c1')).toBe(true);
      expect(component.isOpen('c2')).toBe(true);
      expect(host.querySelectorAll('tbody tr.row .mini.is-editable[role="slider"]').length).toBe(2);
      expect(host.querySelectorAll('tbody tr.row input').length).toBe(0);
      expect(host.querySelectorAll('tbody tr.row app-rubric-weight-slider').length).toBe(0);
      component.cancelEditingSession();
      fixture.detectChanges();

      // Outside editing again: static mini bars
      expect(host.querySelectorAll('tbody tr.row .mini[role="slider"]').length).toBe(0);

      // Now enter editing with nothing pre-opened: only the first editable row opens, both mini bars interactive
      if (component.isOpen('c2')) component.toggle('c2');
      fixture.detectChanges();

      component.startEditingAll();
      fixture.detectChanges();

      expect(component.isEditingSession()).toBe(true);
      expect(component.isOpen('c1')).toBe(true);
      expect(component.isOpen('c2')).toBe(false);
      expect(component.editingRow('c2')).toBeDefined();
      expect(host.querySelectorAll('.criterion-preview').length).toBe(1);
      expect(host.querySelectorAll('tbody tr.row .mini.is-editable[role="slider"]').length).toBe(2);
      expect(host.querySelectorAll('tbody tr.row input').length).toBe(0);

      const [c1, c2] = component.views();
      const c1Row = host.querySelector<HTMLTableRowElement>(`tr[data-row-id="${c1.id}"]`)!;
      const c1Bar = c1Row.querySelector<HTMLElement>('.mini.is-editable[role="slider"]')!;
      expect(c1Bar.getAttribute('aria-valuemin')).toBe('0');
      expect(c1Bar.getAttribute('aria-valuemax')).toBe('100');
      expect(c1Bar.getAttribute('aria-valuetext')).toContain('de 100');
      expect(c1Bar.getAttribute('aria-label')).toBe(`Logro de ${c1.name}`);
      expect(c1Row.textContent).toContain('/ 100');

      // Clicking the mini bar does not toggle the row detail (the first row opened with the session)
      c1Bar.click();
      fixture.detectChanges();
      expect(component.isOpen(c1.id)).toBe(true);

      // Real keyboard interactions: ArrowRight (+1), ArrowLeft (-1), PageUp (+10), PageDown (-10), End (100), Home (0)
      c1Bar.dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowRight', bubbles: true }));
      fixture.detectChanges();
      expect(component.editingRow(c1.id)?.scoreText).toBe('81');

      c1Bar.dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowLeft', bubbles: true }));
      fixture.detectChanges();
      expect(component.editingRow(c1.id)?.scoreText).toBe('80');

      c1Bar.dispatchEvent(new KeyboardEvent('keydown', { key: 'PageUp', bubbles: true }));
      fixture.detectChanges();
      expect(component.editingRow(c1.id)?.scoreText).toBe('90');

      c1Bar.dispatchEvent(new KeyboardEvent('keydown', { key: 'PageDown', bubbles: true }));
      fixture.detectChanges();
      expect(component.editingRow(c1.id)?.scoreText).toBe('80');

      c1Bar.dispatchEvent(new KeyboardEvent('keydown', { key: 'End', bubbles: true }));
      fixture.detectChanges();
      expect(component.editingRow(c1.id)?.scoreText).toBe('100');

      c1Bar.dispatchEvent(new KeyboardEvent('keydown', { key: 'Home', bubbles: true }));
      fixture.detectChanges();
      expect(component.editingRow(c1.id)?.scoreText).toBe('0');

      // Real pointer drag on the mini bar: 0..100px rect -> clientX 90 sets 90
      vi.spyOn(c1Bar, 'getBoundingClientRect').mockReturnValue({
        left: 0,
        right: 100,
        width: 100,
        top: 0,
        bottom: 4,
        height: 4,
        x: 0,
        y: 0,
        toJSON: () => ({}),
      });
      c1Bar.dispatchEvent(
        new PointerEvent('pointerdown', { button: 0, clientX: 50, pointerId: 1, bubbles: true }),
      );
      c1Bar.dispatchEvent(
        new PointerEvent('pointermove', { button: 0, clientX: 90, pointerId: 1, bubbles: true }),
      );
      c1Bar.dispatchEvent(
        new PointerEvent('pointerup', { button: 0, clientX: 90, pointerId: 1, bubbles: true }),
      );
      fixture.detectChanges();
      expect(component.editingRow(c1.id)?.scoreText).toBe('90');
      expect(c1Row.textContent).toContain('30');
      expect(component.estimatedTotalNumber()).toBe(31.5);
      expect(component.finalInputText()).toBe('31,5');

      // Edit c2 invalidly and open detail to check atomic validation focus on the exact-score input
      component.changeScoreText(c2, '105');
      component.toggle(c2.id);
      fixture.detectChanges();

      const invalidHost = host.querySelector<HTMLElement>('[data-invalid-score-id="c2"]');
      expect(invalidHost).not.toBeNull();
      const focusTarget = invalidHost!.querySelector<HTMLElement>('input') ?? invalidHost!;
      expect(focusTarget).not.toBeNull();
      const focusSpy = vi.spyOn(focusTarget, 'focus');

      component.saveAllPreviews();
      expect(component.isEditingSession()).toBe(true);
      expect(component.savedPreviews().size).toBe(0);
      expect(focusSpy).toHaveBeenCalled();

      // Fix c2 back to original 50 -> only c1 gets Sin publicar badge; c2 stays without badge
      component.changeScoreText(c2, '50');
      component.saveAllPreviews();
      fixture.detectChanges();

      expect(component.isEditingSession()).toBe(false);
      expect(component.savedPreviews().size).toBe(1);
      expect(component.savedPreviews().has('c1')).toBe(true);
      expect(component.savedPreviews().has('c2')).toBe(false);
      const badges = host.querySelectorAll('generic-badge');
      const unpublishedBadges = Array.from(badges).filter(b =>
        b.textContent?.includes('Sin publicar'),
      );
      expect(unpublishedBadges.length).toBe(1);
    });

    it('synchronizes contribution DOM input inside detail with mini bar, exact score, total and below-minimum hint', () => {
      component.startEditingAll();
      fixture.detectChanges();

      const contribInput = host.querySelector<HTMLInputElement>(
        '[data-invalid-contribution-id] input',
      )!;
      expect(contribInput).not.toBeNull();
      contribInput.value = '15';
      contribInput.dispatchEvent(new Event('input', { bubbles: true }));
      fixture.detectChanges();

      // weight is 33.33 -> roundTwo(15 / 33.33 * 100) = 45
      const miniBar = host.querySelector<HTMLElement>('.mini.is-editable[role="slider"]');
      expect(miniBar?.getAttribute('aria-valuenow')).toBe('45');
      expect(host.querySelector<HTMLInputElement>('[data-invalid-score-id] input')?.value).toBe(
        '45',
      );
      expect(component.estimatedTotalNumber()).toBe(16.5);
      expect(host.querySelector('.criterion-preview generic-callout')?.textContent).toContain(
        'Con este logro el intento quedaría desaprobado',
      );
    });

    it('keeps the criterion context closed until the disclosure is opened', () => {
      fixture.componentRef.setInput('breakdown', {
        ...criteriaBreakdown,
        rows: criteriaBreakdown.rows.map((r, i) =>
          i === 0 ? { ...r, description: 'Se revisa la salida límite.' } : r,
        ),
      });
      fixture.detectChanges();
      component.startEditingAll();
      fixture.detectChanges();

      const toggle = host.querySelector<HTMLButtonElement>(
        '.criterion-preview generic-disclosure button[aria-expanded]',
      )!;
      expect(toggle.getAttribute('aria-expanded')).toBe('false');

      toggle.click();
      fixture.detectChanges();

      expect(toggle.getAttribute('aria-expanded')).toBe('true');
      expect(host.querySelector('.criterion-preview .preview-context')?.textContent).toContain(
        'Se revisa la salida límite.',
      );
    });

    it('summarizes the closed context with the section names, never raw keys', () => {
      const [view] = component.views();
      const summary = component.contextSummary({
        ...view,
        description: 'Se revisa la salida límite.',
        strengths: ['Nombres claros'],
        improvements: ['Más pruebas'],
      });

      expect(summary).toBe('Qué se evalúa · Lo que está bien · Qué mejorar');
      expect(summary).not.toContain('practicalReview.');
    });

    it('global Cancel opens one destructive modal, keeps session on dismiss, and reverts session edits while preserving prior savedPreviews on confirm', () => {
      fixture.componentRef.setInput('editableFeedbackIds', ['c1']);
      fixture.detectChanges();

      // Save an edit to c1 first
      const [c1, c2] = component.views();
      component.startEditingAll();
      component.changeScoreText(c1, '88');
      component.saveAllPreviews();
      fixture.detectChanges();
      expect(component.savedPreviews().get('c1')?.score).toBe(88);

      // Reopen global session, modify c2, then click global Cancel
      component.startEditingAll();
      component.changeScoreText(c2, '70');
      fixture.detectChanges();

      component.cancelEditingSession();
      fixture.detectChanges();

      // Exactly one destructive cancel modal
      const cancelModal = fixture.debugElement.queryAll(By.directive(GenericConfirmModal))[0]
        .componentInstance as GenericConfirmModal;
      expect(cancelModal.open()).toBe(true);
      expect(cancelModal.destructive()).toBe(true);

      // Dismissing keeps session open
      cancelModal.cancelled.emit();
      fixture.detectChanges();
      expect(component.isEditingSession()).toBe(true);
      expect(component.editingRow('c2')?.scoreText).toBe('70');

      // Confirming drops c2 session edit and preserves c1 prior savedPreview
      component.cancelEditingSession();
      fixture.detectChanges();
      cancelModal.confirmed.emit();
      fixture.detectChanges();

      expect(component.isEditingSession()).toBe(false);
      expect(component.savedPreviews().get('c1')?.score).toBe(88);
      expect(component.savedPreviews().has('c2')).toBe(false);
    });

    it('projects clean channel from live breakdown row rather than stale savedPreviews when only the other channel is dirty', () => {
      fixture.componentRef.setInput('editableFeedbackIds', ['c1']);
      fixture.detectChanges();

      const [c1] = component.views();
      component.startEditingAll();
      component.changeScoreText(c1, '92');
      component.changePreview(c1.id, { feedback: 'Texto viejo pendiente' });
      component.saveAllPreviews();
      fixture.detectChanges();

      // Text channel acks and breakdown updates published feedback on the server
      fixture.componentRef.setInput('acknowledgedFeedback', {
        seq: 1,
        feedback: { c1: 'Texto viejo pendiente' },
      });
      fixture.componentRef.setInput('breakdown', {
        ...criteriaBreakdown,
        rows: [
          { ...criteriaBreakdown.rows[0], feedback: 'Texto publicado nuevo' },
          criteriaBreakdown.rows[1],
        ],
      });
      fixture.detectChanges();

      // Saved entry only has scoreChanged=true; feedback must come from live row, not stale saved.feedback
      expect(component.savedPreviews().get('c1')?.feedbackChanged).toBe(false);
      expect(component.views()[0].row.feedback).toBe('Texto publicado nuevo');

      component.startEditingAll();
      expect(component.editingRow('c1')?.feedback).toBe('Texto publicado nuevo');
      expect(component.editingRow('c1')?.scoreText).toBe('92');
      component.cancelEditingSession();
    });

    it('hides both the old rectified callout and the editing callout outside editing even when rectified=true, and keeps only the expand link during editing', () => {
      fixture.componentRef.setInput('rectified', true);
      fixture.detectChanges();

      expect(host.querySelectorAll('generic-callout').length).toBe(0);
      expect(host.textContent).not.toContain('La nota se corrigió después de esta corrección');
      expect(host.textContent).not.toContain('Estás editando las notas.');

      component.startEditingAll();
      fixture.detectChanges();

      const callout = host.querySelector('.editing-banner');
      expect(callout).not.toBeNull();
      expect(callout?.textContent).toContain('Estás editando las notas.');
      expect(host.textContent).not.toContain('Cambiar solo la nota total');
      expect(host.textContent).not.toContain('Motivo de la rectificación');

      const buttons = fixture.debugElement.queryAll(By.css('.editing-banner generic-button'));
      expect(buttons.length).toBe(1);
      expect((buttons[0].componentInstance as GenericButton).variant()).toBe('ghost');
      expect((buttons[0].nativeElement as HTMLElement).textContent).toContain('Desplegar todas');
    });

    it('toggles expand/collapse all via the callout link button with coherent ariaExpanded, real ariaControls, and preserved working-copy values', () => {
      fixture.componentRef.setInput('editableFeedbackIds', ['c1', 'c2']);
      fixture.detectChanges();

      component.startEditingAll();
      component.changeScoreText(component.views()[0], '91');
      component.changePreview('c2', { feedback: 'Borrador c2' });
      fixture.detectChanges();

      const actionBtnDe = fixture.debugElement.query(By.css('.editing-banner generic-button'));
      const actionBtn = actionBtnDe.componentInstance as GenericButton;
      const actionBtnEl = actionBtnDe.nativeElement as HTMLElement;
      const nativeBtn = actionBtnEl.querySelector<HTMLButtonElement>('button')!;
      expect(nativeBtn).not.toBeNull();

      const controlsId = actionBtn.ariaControls();
      expect(controlsId).toBeTruthy();
      expect(host.querySelectorAll(`#${controlsId}`).length).toBe(1);

      expect(actionBtn.ariaExpanded()).toBe(false);
      expect(nativeBtn.getAttribute('aria-expanded')).toBe('false');
      expect(nativeBtn.textContent).toContain('Desplegar todas');
      expect(host.querySelectorAll('.detail-row').length).toBe(1);

      // Expand all
      nativeBtn.click();
      fixture.detectChanges();

      expect(actionBtn.ariaExpanded()).toBe(true);
      expect(nativeBtn.getAttribute('aria-expanded')).toBe('true');
      expect(nativeBtn.textContent).toContain('Contraer todas');
      expect(host.querySelectorAll('.detail-row').length).toBe(2);
      expect(component.editingRow('c1')?.scoreText).toBe('91');
      expect(component.editingRow('c2')?.feedback).toBe('Borrador c2');

      // Collapse all
      nativeBtn.click();
      fixture.detectChanges();

      expect(actionBtn.ariaExpanded()).toBe(false);
      expect(nativeBtn.getAttribute('aria-expanded')).toBe('false');
      expect(nativeBtn.textContent).toContain('Desplegar todas');
      expect(host.querySelectorAll('.detail-row').length).toBe(0);
      expect(component.editingRow('c1')?.scoreText).toBe('91');
      expect(component.editingRow('c2')?.feedback).toBe('Borrador c2');

      // Expand all again
      nativeBtn.click();
      fixture.detectChanges();

      expect(actionBtn.ariaExpanded()).toBe(true);
      expect(nativeBtn.textContent).toContain('Contraer todas');
      expect(host.querySelectorAll('.detail-row').length).toBe(2);
      expect(component.editingRow('c1')?.scoreText).toBe('91');
      expect(component.editingRow('c2')?.feedback).toBe('Borrador c2');
    });

    it('allows per-row toggle via native accessible row-toggle button during editing without losing edits and ignoring external selection/hover', () => {
      fixture.componentRef.setInput('selectionControlled', true);
      fixture.componentRef.setInput('selectedRowId', 'c1');
      fixture.componentRef.setInput('editableFeedbackIds', ['c1']);
      fixture.detectChanges();

      component.startEditingAll();
      component.changeScoreText(component.views()[0], '87');
      component.changePreview('c1', { feedback: 'Feedback editado' });
      fixture.detectChanges();

      const c1Toggle = host.querySelector<HTMLButtonElement>('tr[data-row-id="c1"] .row-toggle')!;
      const c2Toggle = host.querySelector<HTMLButtonElement>('tr[data-row-id="c2"] .row-toggle')!;
      const actionBtnDe = fixture.debugElement.query(By.css('generic-callout generic-button'));
      const actionBtn = actionBtnDe.componentInstance as GenericButton;

      expect(c1Toggle.tagName).toBe('BUTTON');
      expect(c1Toggle.type).toBe('button');
      expect(c1Toggle.tabIndex).toBe(0);
      expect(c1Toggle.getAttribute('aria-expanded')).toBe('true');
      expect(actionBtn.ariaExpanded()).toBe(false);

      // Open c2 and collapse c1 via their real buttons
      c2Toggle.click();
      c1Toggle.click();
      fixture.detectChanges();

      expect(c1Toggle.getAttribute('aria-expanded')).toBe('false');
      expect(component.isOpen('c1')).toBe(false);
      expect(component.isOpen('c2')).toBe(true);
      expect(actionBtn.ariaExpanded()).toBe(false);
      expect((actionBtnDe.nativeElement as HTMLElement).textContent).toContain('Desplegar todas');
      expect(component.editingRow('c1')?.scoreText).toBe('87');
      expect(component.editingRow('c1')?.feedback).toBe('Feedback editado');

      // External selection and hover must NOT reopen collapsed c1 or block Collapse all
      fixture.componentRef.setInput('selectedRowId', 'c1');
      fixture.componentRef.setInput('hoveredBarRowId', 'c1');
      fixture.detectChanges();
      expect(component.isOpen('c1')).toBe(false);

      // Reopen c1 via click on its native button
      c1Toggle.click();
      fixture.detectChanges();
      expect(c1Toggle.getAttribute('aria-expanded')).toBe('true');
      expect(component.isOpen('c1')).toBe(true);
      expect(actionBtn.ariaExpanded()).toBe(true);

      // Collapse both individually -> allRowsExpanded becomes false; then Collapse all still works when one is open
      c2Toggle.click();
      fixture.detectChanges();
      expect(component.isOpen('c2')).toBe(false);
      expect(actionBtn.ariaExpanded()).toBe(false);

      // Save while c2 is collapsed -> edits from both rows are saved and normal disclosure restores
      component.saveAllPreviews();
      fixture.detectChanges();
      expect(component.isEditingSession()).toBe(false);
      expect(component.savedPreviews().get('c1')?.score).toBe(87);
      expect(component.savedPreviews().get('c1')?.feedback).toBe('Feedback editado');
      // Normal controlled selection applies again outside editing
      expect(component.isOpen('c1')).toBe(true);
    });

    it('reopens a collapsed invalid row and focuses its first invalid field after render on global save', () => {
      component.startEditingAll();
      const [c1, c2] = component.views();
      component.changeScoreText(c1, '91');
      component.changeScoreText(c2, '105');
      fixture.detectChanges();

      expect(component.isOpen('c2')).toBe(false);
      expect(host.querySelector('[data-invalid-score-id="c2"]')).toBeNull();

      component.saveAllPreviews();
      fixture.detectChanges();

      expect(component.isEditingSession()).toBe(true);
      expect(component.savedPreviews().size).toBe(0);
      expect(component.isOpen('c2')).toBe(true);

      const invalidInput = host.querySelector<HTMLInputElement>(
        '[data-invalid-score-id="c2"] input',
      )!;
      expect(invalidInput).not.toBeNull();
      expect(document.activeElement).toBe(invalidInput);
    });
  });

  describe('automatic feedback derived from score', () => {
    const setupCriteria = (
      rows: readonly BreakdownRow[],
      editableFeedbackIds: readonly string[],
    ): {
      fixture: ComponentFixture<ResultBreakdownComponent>;
      component: ResultBreakdownComponent;
      host: HTMLElement;
    } => {
      fixture.componentRef.setInput('teacherPreview', true);
      fixture.componentRef.setInput('expectedRevision', 1);
      fixture.componentRef.setInput('editableFeedbackIds', editableFeedbackIds);
      fixture.componentRef.setInput('breakdown', {
        kind: 'criteria',
        total: 60,
        passingThreshold: 60,
        thresholdInclusive: true,
        minimumsMet: true,
        rows,
      });
      fixture.detectChanges();
      return { fixture, component, host };
    };

    const textareaFor = (
      targetFixture: ComponentFixture<ResultBreakdownComponent>,
      rowId: string,
    ): GenericTextarea | undefined => {
      const detail = targetFixture.debugElement.query(By.css(`#result-breakdown-detail-${rowId}`));
      return detail?.query(By.directive(GenericTextarea))?.componentInstance as
        GenericTextarea | undefined;
    };

    it('derives none/partial/full auto-feedback across bar, scoreText, and contributionText, formatting 60.50 without trailing zero', () => {
      const { fixture, component } = setupCriteria(
        [
          row({
            id: 'c1',
            dimension: null,
            label: 'Criterio 1',
            weight: 50,
            score: 60,
            contribution: 30,
            minimum: null,
            belowMinimum: false,
            feedback: 'El criterio se cumple parcialmente (60 de 100).',
          }),
        ],
        ['c1'],
      );

      component.startEditingAll();
      fixture.detectChanges();
      expect(textareaFor(fixture, 'c1')?.value()).toBe(
        'El criterio se cumple parcialmente (60 de 100).',
      );

      // Bar -> 100
      component.changeScore(component.views()[0], 100);
      fixture.detectChanges();
      expect(textareaFor(fixture, 'c1')?.value()).toBe(
        'El criterio se cumple plenamente (100 de 100).',
      );
      expect(component.studentPreviewFor('c1')?.lines[0]?.text).toBe(
        'El criterio se cumple plenamente (100 de 100).',
      );

      // Exact score text -> 60
      component.changeScoreText(component.views()[0], '60');
      fixture.detectChanges();
      expect(textareaFor(fixture, 'c1')?.value()).toBe(
        'El criterio se cumple parcialmente (60 de 100).',
      );

      // Decimal 60.50 -> 60,5 without trailing zero in es
      component.changeScoreText(component.views()[0], '60.50');
      fixture.detectChanges();
      expect(textareaFor(fixture, 'c1')?.value()).toBe(
        'El criterio se cumple parcialmente (60,5 de 100).',
      );

      // Contribution -> 0 (score 0)
      component.changeContributionText(component.views()[0], '0');
      fixture.detectChanges();
      expect(textareaFor(fixture, 'c1')?.value()).toBe('El criterio no se cumple (0 de 100).');
    });

    it('preserves exact evidence suffix verbatim including newlines and punctuation', () => {
      const evidence = ' Qué se encontró:\n- Caso A (1/2) falló;\n- Revisar bordes!';
      const { fixture, component } = setupCriteria(
        [
          row({
            id: 'c1',
            dimension: null,
            label: 'Criterio 1',
            weight: 100,
            score: 60,
            contribution: 60,
            minimum: null,
            belowMinimum: false,
            feedback: `El criterio se cumple parcialmente (60 de 100).${evidence}`,
          }),
        ],
        ['c1'],
      );

      component.startEditingAll();
      component.changeScore(component.views()[0], 100);
      fixture.detectChanges();

      const expected = `El criterio se cumple plenamente (100 de 100).${evidence}`;
      expect(textareaFor(fixture, 'c1')?.value()).toBe(expected);
      expect(component.studentPreviewFor('c1')?.lines[0]?.text).toBe(expected);
    });

    it('never overwrites original manual feedback or near-miss text on score change', () => {
      const { fixture, component } = setupCriteria(
        [
          row({
            id: 'c1',
            dimension: null,
            label: 'Criterio manual',
            weight: 50,
            score: 60,
            contribution: 30,
            minimum: null,
            belowMinimum: false,
            feedback: 'Buen enfoque general.',
          }),
          row({
            id: 'c2',
            dimension: null,
            label: 'Criterio con extra',
            weight: 50,
            score: 60,
            contribution: 30,
            minimum: null,
            belowMinimum: false,
            feedback: 'El criterio se cumple parcialmente (60 de 100). Comentario docente.',
          }),
        ],
        ['c1', 'c2'],
      );

      component.startEditingAll();
      component.toggleAllRows();
      component.changeScore(component.views()[0], 100);
      component.changeScore(component.views()[1], 100);
      fixture.detectChanges();

      expect(textareaFor(fixture, 'c1')?.value()).toBe('Buen enfoque general.');
      expect(textareaFor(fixture, 'c2')?.value()).toBe(
        'El criterio se cumple parcialmente (60 de 100). Comentario docente.',
      );
    });

    it('exits auto mode on manual edit and resumes only when exact current auto phrase is restored', () => {
      const { fixture, component } = setupCriteria(
        [
          row({
            id: 'c1',
            dimension: null,
            label: 'Criterio 1',
            weight: 100,
            score: 60,
            contribution: 60,
            minimum: null,
            belowMinimum: false,
            feedback: 'El criterio se cumple parcialmente (60 de 100). Qué se encontró: detalle.',
          }),
        ],
        ['c1'],
      );

      component.startEditingAll();
      component.changeScore(component.views()[0], 80);
      fixture.detectChanges();
      expect(textareaFor(fixture, 'c1')?.value()).toBe(
        'El criterio se cumple parcialmente (80 de 100). Qué se encontró: detalle.',
      );

      // Write manual text -> exits auto mode immediately
      component.changePreview('c1', { feedback: 'Explicación propia del docente.' });
      component.changeScore(component.views()[0], 100);
      fixture.detectChanges();
      expect(textareaFor(fixture, 'c1')?.value()).toBe('Explicación propia del docente.');

      // Near-miss (wrong score) does not resume auto mode
      component.changePreview('c1', {
        feedback: 'El criterio se cumple plenamente (80 de 100). Qué se encontró: detalle.',
      });
      component.changeScore(component.views()[0], 50);
      fixture.detectChanges();
      expect(textareaFor(fixture, 'c1')?.value()).toBe(
        'El criterio se cumple plenamente (80 de 100). Qué se encontró: detalle.',
      );

      // Restore exact current auto phrase for score 50 with matching evidence -> resumes auto mode
      component.changePreview('c1', {
        feedback: 'El criterio se cumple parcialmente (50 de 100). Qué se encontró: detalle.',
      });
      component.changeScore(component.views()[0], 100);
      fixture.detectChanges();
      expect(textareaFor(fixture, 'c1')?.value()).toBe(
        'El criterio se cumple plenamente (100 de 100). Qué se encontró: detalle.',
      );
    });

    it('preserves last valid feedback on invalid score input without clamping or falling back to 0', () => {
      const { fixture, component } = setupCriteria(
        [
          row({
            id: 'c1',
            dimension: null,
            label: 'Criterio 1',
            weight: 100,
            score: 60,
            contribution: 60,
            minimum: null,
            belowMinimum: false,
            feedback: 'El criterio se cumple parcialmente (60 de 100).',
          }),
        ],
        ['c1'],
      );

      component.startEditingAll();
      component.changeScoreText(component.views()[0], '85');
      fixture.detectChanges();
      expect(textareaFor(fixture, 'c1')?.value()).toBe(
        'El criterio se cumple parcialmente (85 de 100).',
      );

      for (const invalid of ['', '150', '25.123', 'abc']) {
        component.changeScoreText(component.views()[0], invalid);
        fixture.detectChanges();
        expect(textareaFor(fixture, 'c1')?.value()).toBe(
          'El criterio se cumple parcialmente (85 de 100).',
        );
      }
    });

    it('does not auto-rewrite or publish feedback for rows outside editableFeedbackIds', () => {
      const { fixture, component } = setupCriteria(
        [
          row({
            id: 'c1',
            dimension: null,
            label: 'No editable',
            weight: 100,
            score: 60,
            contribution: 60,
            minimum: null,
            belowMinimum: false,
            feedback: 'El criterio se cumple parcialmente (60 de 100).',
          }),
        ],
        [],
      );

      component.startEditingAll();
      component.toggle('c1');
      component.changeScore(component.views()[0], 100);
      fixture.detectChanges();

      expect(component.studentPreviewFor('c1')?.lines[0]?.text).toBe(
        'El criterio se cumple parcialmente (60 de 100).',
      );
      component.saveAllPreviews();
      expect(component.savedFeedbackEdits()).toEqual({});
    });

    it('publishes exact derived text after save, reverts on cancel, and avoids false changes when untouched', () => {
      const { fixture, component } = setupCriteria(
        [
          row({
            id: 'c1',
            dimension: null,
            label: 'Criterio 1',
            weight: 50,
            score: 60,
            contribution: 30,
            minimum: null,
            belowMinimum: false,
            feedback: 'El criterio se cumple parcialmente (60 de 100).',
          }),
          row({
            id: 'c2',
            dimension: null,
            label: 'Criterio 2',
            weight: 50,
            score: 60,
            contribution: 30,
            minimum: null,
            belowMinimum: false,
            feedback: 'El criterio se cumple parcialmente (60 de 100).',
          }),
        ],
        ['c1', 'c2'],
      );

      // Open and save without changes -> no saved previews, no false badges
      component.startEditingAll();
      component.saveAllPreviews();
      expect(component.savedPreviews().size).toBe(0);

      // Edit c1 auto-feedback via score, c2 manual, toggle collapse/expand, then cancel
      component.startEditingAll();
      component.toggleAllRows();
      component.changeScore(component.views()[0], 100);
      component.changePreview('c2', { feedback: 'Manual c2' });
      component.toggle('c1');
      component.toggle('c1');
      fixture.detectChanges();
      expect(textareaFor(fixture, 'c1')?.value()).toBe(
        'El criterio se cumple plenamente (100 de 100).',
      );
      expect(textareaFor(fixture, 'c2')?.value()).toBe('Manual c2');

      component.cancelEditingSession();
      component.confirmCancelSession();
      fixture.detectChanges();
      expect(component.savedPreviews().size).toBe(0);
      expect(component.views()[0]?.lines[0]?.text).toBe(
        'El criterio se cumple parcialmente (60 de 100).',
      );

      // Now edit c1 score -> save -> exact derived text emitted in draftChange
      const emitted: (RectificationDraft | null)[] = [];
      const sub = component.draftChange.subscribe(draft => emitted.push(draft));
      component.startEditingAll();
      component.toggle('c1');
      component.changeScore(component.views()[0], 100);
      fixture.detectChanges();
      component.saveAllPreviews();
      fixture.detectChanges();

      expect(emitted.at(-1)).toEqual({
        scores: {
          kind: 'criteria',
          criteria: [{ criterionId: 'c1', score: 100 }],
        },
        expectedRevision: 1,
        criterionFeedback: {
          c1: 'El criterio se cumple plenamente (100 de 100).',
        },
        estimatedScore: 80,
        belowMinimum: false,
        editingOpen: false,
        invalid: false,
      });
      sub.unsubscribe();
    });
  });
});
