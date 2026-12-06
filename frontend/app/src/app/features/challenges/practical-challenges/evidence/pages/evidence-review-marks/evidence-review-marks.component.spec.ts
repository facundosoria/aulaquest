import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';

import { SKIP_ERROR_TOAST } from '../../../../../../core/http';
import { provideSpanishI18n } from '../../../../../../core/i18n/i18n-testing';
import { TimelineItem } from '../../evidence-panel.models';
import { EvidenceReviewMarksComponent } from './evidence-review-marks.component';
import { disclosureToggle } from '../../../../../../testing/disclosure.testing';

describe('EvidenceReviewMarksComponent', () => {
  let fixture: ComponentFixture<EvidenceReviewMarksComponent>;
  let http: HttpTestingController;
  const endpoint = '/api/practical-challenge/assessment/attempts/a1/review-marks';
  const fact = (eventId: string): TimelineItem => ({
    eventId,
    sessionId: 'session',
    type: 'EDITOR_PASTE',
    serverTs: '2026-10-20T12:00:00Z',
    clientTs: null,
    confidence: 'ATTESTED',
    confidenceExplanation: '',
    confidenceReferences: [],
    source: 'AGENT',
    summary: '',
    payloadAvailable: true,
    payloadErased: false,
    flagCodes: [],
  });

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting(), provideSpanishI18n()],
    });
    http = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(EvidenceReviewMarksComponent);
    fixture.componentRef.setInput('attemptId', 'a1');
    fixture.detectChanges();
    TestBed.tick();
    const list = http.expectOne(endpoint);
    // The list shows its own error state: no toast.
    expect(list.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    list.flush([]);
  });
  afterEach(() => http.verify({ ignoreCancelled: true }));

  it('separates motive, rationale, severity and visibility, and exposes exact citations without changing the form', async () => {
    fixture.componentRef.setInput('eventMetadata', [fact('cited')]);
    fixture.componentInstance.rationale.set('Keep this draft unchanged during inspection.');
    fixture.componentInstance.reload();
    TestBed.tick();
    http.expectOne(endpoint).flush([
      {
        markId: 'mark',
        motive: 'UNDECLARED_AI_USE',
        severity: 'OBSERVATION',
        state: 'CONFIRMED',
        rationale: 'A teacher explanation\nwith a second line.',
        evidenceEventIds: ['cited'],
        createdBy: 'author',
        createdAt: '2026-10-20T15:08:40Z',
        confirmedAt: '2026-10-20T15:08:40Z',
      },
    ]);
    await fixture.whenStable();
    fixture.detectChanges();
    const root = fixture.nativeElement as HTMLElement;
    const item = root.querySelector('.marks__item')!;
    expect(item.querySelector('h3')?.textContent).toContain('Uso de IA no declarado');
    expect(item.querySelector('.marks__status')?.textContent).toContain('Gravedad');
    expect(item.querySelector('.marks__status')?.textContent).toContain('Estado');
    expect(item.querySelector('.marks__visibility')?.textContent).toContain(
      'Visible para el alumno',
    );
    expect(item.querySelector('.marks__body')?.textContent).toContain('Fundamento');
    expect(item.querySelector('.marks__rationale')?.textContent).toBe(
      'A teacher explanation\nwith a second line.',
    );
    expect(item.querySelector('.marks__footer .marks__actions')).not.toBeNull();
    disclosureToggle(item.querySelector('.marks__citations'))!.click();
    fixture.detectChanges();
    const ids: string[] = [];
    fixture.componentInstance.eventSelected.subscribe(id => ids.push(id));
    item.querySelector<HTMLButtonElement>('app-evidence-linked-events button')!.click();
    expect(ids).toEqual(['cited']);
    expect(fixture.componentInstance.rationale()).toContain('Keep this draft');
    http.expectNone(req => req.method !== 'GET');
  });

  it('only labels confirmed and appealed marks as student-visible', () => {
    const component = fixture.componentInstance;
    for (const state of ['CONFIRMED', 'APPEALED'])
      expect(component.studentVisible(state)).toBe(true);
    for (const state of ['OPEN', 'DISMISSED', 'UNKNOWN'])
      expect(component.studentVisible(state)).toBe(false);
  });

  for (const [field, text] of [
    ['Motivo', 'La situación que querés documentar con la marca'],
    ['Gravedad', 'Presunción y grave requieren al menos dos eventos distintos.'],
    ['Fundamento', 'El alumno la lee cuando confirmás la marca.'],
  ]) {
    it(`provides ${field} with an associated label and a simple explanation without a stepper`, async () => {
      fixture.detectChanges();
      const root = fixture.nativeElement as HTMLElement;
      const label = [...root.querySelectorAll<HTMLLabelElement>('.marks__field-label label')].find(
        element => element.textContent?.trim() === field,
      );
      expect(label).toBeDefined();
      const control = root.querySelector<HTMLSelectElement | HTMLTextAreaElement>(
        `#${label!.htmlFor}`,
      );
      expect(control).not.toBeNull();
      expect(control?.labels?.item(0)).toBe(label);
      const trigger =
        label!.parentElement!.querySelector<HTMLButtonElement>('generic-popover button');
      expect(trigger?.getAttribute('aria-label')).toBe(`Información: ${field}`);
      expect(trigger?.closest('label')).toBeNull();
      trigger?.click();
      fixture.detectChanges();
      await fixture.whenStable();
      fixture.detectChanges();
      const dialog = document.querySelector<HTMLElement>('[role="dialog"]');
      expect(dialog?.getAttribute('aria-label')).toBe(field);
      expect(dialog?.textContent).toContain(text);
      expect(
        dialog?.querySelector('.step, .dots, .nav, generic-stepper, app-help-hint'),
      ).toBeNull();
      expect(dialog?.textContent).not.toContain('Siguiente');
    });
  }

  it('places the approved review help beside the heading without changing its name', async () => {
    fixture.detectChanges();
    const root = fixture.nativeElement as HTMLElement;
    const button = root.querySelector<HTMLButtonElement>(
      '.marks__title-row app-help-hint button[aria-label="Ayuda: Marcas de revisión"]',
    );
    expect(button).not.toBeNull();
    expect(button?.closest('h2')).toBeNull();
    expect(root.querySelector('.marks__title-row h2')?.textContent).toBe('Marcas de revisión');
    button?.click();
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();
    expect(document.querySelector('[role="dialog"]')?.textContent).toContain(
      'Una marca documenta una revisión docente con motivo, gravedad y fundamento.',
    );
  });

  it('keeps "Mark and affirm" enabled and says what is missing when it is pressed', () => {
    const component = fixture.componentInstance;
    const button = (): HTMLButtonElement | null =>
      Array.from((fixture.nativeElement as HTMLElement).querySelectorAll('button')).find(
        candidate => candidate.textContent?.includes('Marcar y afirmar'),
      ) ?? null;
    fixture.detectChanges();
    expect(button()?.disabled).toBe(false);
    expect(component.motiveError()).toBe('');

    button()!.click();
    fixture.detectChanges();

    http.expectNone(endpoint);
    expect(component.motiveError()).toBe('Elegí el motivo.');
    expect(component.severityError()).toBe('Elegí la gravedad.');
    expect(component.rationaleError()).toContain('entre 20 y 2000');

    component.setMotive('OTHER');
    component.setSeverity('SUSPICION');
    component.rationale.set('The recorded sequence needs a detailed explanation.');
    fixture.detectChanges();
    expect(component.motiveError()).toBe('');
    expect(component.citationsError()).toContain('al menos dos hechos');
    expect((fixture.nativeElement as HTMLElement).textContent).toContain('al menos dos hechos');
  });

  it('says "Saving" on the button while the mark is stored, with no separate spinner', () => {
    const component = fixture.componentInstance;
    component.setMotive('OTHER');
    component.setSeverity('OBSERVATION');
    component.rationale.set('A detailed rationale for an observation.');
    component.submit();
    fixture.detectChanges();

    const host = fixture.nativeElement as HTMLElement;
    expect(host.querySelector('.marks__submit generic-spinner')).toBeNull();
    expect(host.querySelector('.marks__submit')?.textContent).toContain('Guardando la marca');
    http.expectOne(endpoint).flush({ mark_id: 'mark-1' });
    http.match(endpoint).forEach(request => request.flush([]));
  });

  it('requires two distinct facts above observation and clears citations on attempt navigation', () => {
    const component = fixture.componentInstance;
    component.setMotive('OTHER');
    component.setSeverity('SUSPICION');
    component.rationale.set('The recorded sequence needs a detailed explanation.');
    expect(component.canSubmit()).toBe(false);
    fixture.componentRef.setInput('candidates', [fact('fact-a'), fact('fact-b')]);
    component.toggleFact(fact('fact-a'), true);
    component.toggleFact(fact('fact-a'), true);
    expect(component.cited().length).toBe(1);
    expect(component.canSubmit()).toBe(false);
    component.toggleFact(fact('fact-b'), true);
    expect(component.canSubmit()).toBe(true);
    component.removeFact('fact-b');
    expect(component.canSubmit()).toBe(false);
    fixture.componentRef.setInput('attemptId', 'a2');
    expect(component.cited()).toEqual([]);
    expect(component.rationale()).toBe('');
  });

  it('filters by the open event type while keeping distinct citations across filters', () => {
    const component = fixture.componentInstance;
    const paste = fact('paste');
    const run = { ...fact('run'), type: 'RUN_STARTED' };
    fixture.componentRef.setInput('candidates', [paste, run]);
    fixture.componentRef.setInput('selectedFact', paste);
    component.togglePicker();
    expect(component.filteredCandidates()).toEqual([paste]);
    component.toggleFact(paste, true);
    component.citationType.set('RUN_STARTED');
    component.toggleFact(run, true);
    expect(component.cited()).toEqual([paste, run]);
    component.toggleFact(fact('not-authorized'), true);
    expect(component.cited()).toEqual([paste, run]);
    component.toggleFact(paste, false);
    expect(component.cited()).toEqual([run]);
  });

  it('keeps the written rationale and cited facts after a failed save', () => {
    const component = fixture.componentInstance;
    component.setMotive('OTHER');
    component.setSeverity('OBSERVATION');
    component.rationale.set('A detailed rationale that must survive a network failure.');
    component.submit();
    const request = http.expectOne(endpoint);
    expect((request.request.body as Record<string, unknown>)['confirm']).toBe(true);
    // The callout of the section is the one message of the failure.
    expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    request.flush({}, { status: 503, statusText: 'Unavailable' });
    expect(component.failed()).toBe(true);
    expect(component.submitting()).toBe(false);
    expect(component.rationale()).toContain('survive');
  });

  it('labels citation choices with the event and captured subject, not only their origin', () => {
    const candidate: TimelineItem = {
      ...fact('file-change'),
      type: 'FILE_CHANGED',
      preview: {
        subject: 'src/Main.java',
        detail: null,
        addedLines: 4,
        removedLines: 1,
        lines: null,
        characters: null,
        bytes: null,
        applied: null,
      },
    };
    const label = fixture.componentInstance.factSummary(candidate);
    expect(label).toContain('Cambio de archivo capturado');
    expect(label).toContain('src/Main.java');
    expect(label).not.toContain('file-change');
  });

  it('excludes tutor-store interactions from signed-event citations', () => {
    const tutor: TimelineItem = { ...fact('tutor'), recordKind: 'TUTOR_INTERACTION' };
    fixture.componentRef.setInput('candidates', [tutor, fact('signed')]);
    fixture.componentInstance.toggleFact(tutor, true);
    expect(fixture.componentInstance.filteredCandidates()).toEqual([fact('signed')]);
    expect(fixture.componentInstance.cited()).toEqual([]);
  });

  it('searches 200 events by translated event type and subject without clearing selections', () => {
    const component = fixture.componentInstance;
    const facts = Array.from({ length: 200 }, (_, index): TimelineItem => ({
      ...fact(`event-${index}`),
      type: 'FILE_CHANGED',
      preview: {
        subject: `src/File${index}.java`,
        detail: null,
        addedLines: 1,
        removedLines: 0,
        lines: null,
        characters: null,
        bytes: null,
        applied: null,
      },
    }));
    fixture.componentRef.setInput('candidates', facts);
    component.toggleFact(facts[199], true);
    component.citationSearch.set('FILE199.JAVA');
    expect(component.filteredCandidates()).toEqual([facts[199]]);
    component.citationSearch.set('Cambio de archivo');
    expect(component.filteredCandidates().length).toBe(200);
    component.citationSearch.set('no match');
    expect(component.filteredCandidates()).toEqual([]);
    expect(component.cited()).toEqual([facts[199]]);
    component.pickerOpen.set(false);
    component.togglePicker();
    expect(component.cited()).toEqual([facts[199]]);
    fixture.componentRef.setInput('attemptId', 'a2');
    expect(component.citationSearch()).toBe('');
    expect(component.pickerOpen()).toBe(false);
  });

  it('allows removing selected citations even when timeline filters hide their events', () => {
    const component = fixture.componentInstance;
    const selected = fact('selected');
    fixture.componentRef.setInput('candidates', [selected]);
    component.toggleFact(selected, true);
    fixture.componentRef.setInput('candidates', []);
    component.selectedOnly.set(true);
    expect(component.filteredCandidates()).toEqual([selected]);
    component.toggleFact(selected, false);
    expect(component.filteredCandidates()).toEqual([]);
  });

  it('renders choices in a drawer instead of expanding the form with citations', () => {
    const component = fixture.componentInstance;
    fixture.componentRef.setInput('candidates', [fact('a')]);
    component.togglePicker();
    fixture.detectChanges();
    const root = fixture.nativeElement as HTMLElement;
    expect(root.querySelector('generic-drawer .marks__choices')).not.toBeNull();
    expect(root.querySelector('generic-search-field')).not.toBeNull();
    expect(root.querySelector('.marks__citations')).toBeNull();
    expect(root.querySelector('generic-pagination')).toBeNull();
  });

  describe('discarding a mark', () => {
    const dialog = (): Element | null =>
      (fixture.nativeElement as HTMLElement).querySelector(
        'generic-confirm-modal [role="alertdialog"]',
      );
    const openMark = async (): Promise<void> => {
      fixture.componentInstance.reload();
      TestBed.tick();
      http.expectOne(endpoint).flush([
        {
          markId: 'mark',
          motive: 'OTHER',
          severity: 'OBSERVATION',
          state: 'OPEN',
          rationale: 'Pegó la respuesta del tutor sin adaptarla al caso.',
          evidenceEventIds: ['cited'],
          createdBy: 'author',
          createdAt: '2026-10-20T15:08:40Z',
          confirmedAt: null,
        },
      ]);
      await fixture.whenStable();
      fixture.detectChanges();
      TestBed.tick();
    };
    const discardButton = (): HTMLElement =>
      Array.from(
        (fixture.nativeElement as HTMLElement).querySelectorAll<HTMLElement>(
          '.marks__actions generic-button',
        ),
      ).find(button => button.textContent?.trim() === 'Descartar')!;

    it('asks first and moves the mark to dismissed only on confirm', async () => {
      await openMark();

      discardButton().click();
      fixture.detectChanges();

      http.expectNone(`${endpoint}/mark/state`);
      expect(dialog()).not.toBeNull();
      expect(dialog()!.textContent).toContain('Descartar marca');

      const buttons = Array.from(dialog()!.querySelectorAll<HTMLButtonElement>('button'));
      buttons[buttons.length - 1].click();
      fixture.detectChanges();

      const request = http.expectOne(`${endpoint}/mark/state`);
      expect(request.request.body).toEqual({ state: 'DISMISSED', note: undefined });
      request.flush({});
    });

    it('keeps the mark when the discard is cancelled', async () => {
      await openMark();

      discardButton().click();
      fixture.detectChanges();
      dialog()!.querySelector<HTMLButtonElement>('button')!.click();
      fixture.detectChanges();

      http.expectNone(`${endpoint}/mark/state`);
      expect(dialog()).toBeNull();
    });
  });

  it('reports how many marks there are and leads each one back to its first cited fact', async () => {
    const counts: number[] = [];
    const selected: string[] = [];
    fixture.componentInstance.countChanged.subscribe(value => counts.push(value));
    fixture.componentInstance.eventSelected.subscribe(value => selected.push(value));
    fixture.componentInstance.reload();
    TestBed.tick();
    http.expectOne(endpoint).flush([
      {
        markId: 'mark',
        motive: 'OTHER',
        severity: 'OBSERVATION',
        state: 'OPEN',
        rationale: 'Pegó la respuesta del tutor sin adaptarla al caso.',
        evidenceEventIds: ['cited', 'other'],
        createdBy: 'author',
        createdAt: '2026-10-20T15:08:40Z',
        confirmedAt: null,
      },
    ]);
    await fixture.whenStable();
    fixture.detectChanges();
    TestBed.tick();

    expect(counts.at(-1)).toBe(1);
    const root = fixture.nativeElement as HTMLElement;
    const view = Array.from(
      root.querySelectorAll<HTMLButtonElement>('.marks__actions button'),
    ).find(button => button.textContent?.includes('Ver evidencia'));
    expect(view).toBeDefined();
    view!.click();
    expect(selected).toEqual(['cited']);
  });
});
