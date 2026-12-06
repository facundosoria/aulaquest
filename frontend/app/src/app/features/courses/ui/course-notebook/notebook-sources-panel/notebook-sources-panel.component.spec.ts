import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { NotebookSource } from '../../../data-access/notebook.models';
import { notebookSourceCounters } from '../../../data-access/notebook-upload';
import { NotebookSourceItemComponent } from '../notebook-source-item/notebook-source-item.component';
import {
  NotebookSourceRequest,
  NotebookSourcesPanelComponent,
  sourcesInUse,
} from './notebook-sources-panel.component';

function source(id: string, overrides: Partial<NotebookSource> = {}): NotebookSource {
  return {
    id,
    name: `${id}.pdf`,
    origin: 'course',
    kind: 'file',
    unit: 'Unidad 1',
    state: 'ready',
    labels: [],
    failure: null,
    ...overrides,
  };
}

describe('NotebookSourcesPanelComponent', () => {
  let fixture: ComponentFixture<NotebookSourcesPanelComponent>;
  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const say = (element: Element | null | undefined): string =>
    element?.textContent?.replace(/\s+/g, ' ').trim() ?? '';
  const tabs = (): HTMLElement[] =>
    Array.from(host().querySelectorAll<HTMLElement>('[role="tab"]'));

  function render(inputs: Record<string, unknown>): void {
    fixture = TestBed.createComponent(NotebookSourcesPanelComponent);
    const defaults = {
      courseSources: [],
      ownSources: [],
      labels: [],
      unselected: new Set<string>(),
      counters: notebookSourceCounters(
        { maxOwnSources: 10 },
        { total: 0, files: 0, linksAndNotes: 0 },
      ),
    };
    const own = (inputs['ownSources'] as NotebookSource[] | undefined) ?? [];
    defaults.counters = notebookSourceCounters(
      { maxOwnSources: 10 },
      { total: own.length, files: own.length, linksAndNotes: 0 },
    );
    for (const [name, value] of Object.entries({ ...defaults, ...inputs })) {
      fixture.componentRef.setInput(name, value);
    }
    fixture.detectChanges();
  }

  function openTab(name: string): void {
    tabs()
      .find(tab => say(tab).includes(name))!
      .click();
    fixture.detectChanges();
  }

  function unfoldUnits(): void {
    host()
      .querySelectorAll<HTMLElement>('generic-disclosure button[aria-expanded="false"]')
      .forEach(button => button.click());
    fixture.detectChanges();
  }

  beforeEach(() =>
    TestBed.configureTestingModule({
      imports: [NotebookSourcesPanelComponent],
      providers: [provideSpanishI18n()],
    }),
  );

  it('folds the course sources by unit and keeps the own ones in their own tab', () => {
    render({
      courseSources: [
        source('a'),
        source('b', { unit: 'Unidad 2' }),
        source('c', { unit: 'Unidad 1' }),
      ],
      ownSources: [source('o1', { origin: 'own' })],
      unselected: new Set(['b']),
    });
    expect(tabs().map(say)).toEqual(['Del curso · 2/3', 'Mías · 1/1']);
    const units = Array.from(host().querySelectorAll('generic-disclosure')).map(say);
    expect(units[0]).toContain('Unidad 1');
    expect(units[0]).toContain('2/2');
    expect(units[1]).toContain('Unidad 2');
    expect(units[1]).toContain('0/1');
    const counts = host().querySelectorAll('generic-disclosure [disclosureStats]');
    expect(counts[1].getAttribute('aria-label')).toBe('0 de 1 en uso');
    expect(host().textContent).not.toContain('Mis fuentes');

    unfoldUnits();
    expect(host().querySelectorAll('app-notebook-source-item').length).toBe(3);

    openTab('Mías');
    expect(say(host().querySelector('.own-head .own-title'))).toBe('Mis fuentes');
    expect(say(host().querySelector('.own-head generic-badge'))).toBe('1/10');
    expect(host().querySelectorAll('app-notebook-source-item').length).toBe(1);
  });

  it('ticks or unticks a whole unit from inside its section', () => {
    render({ courseSources: [source('a'), source('b')], unselected: new Set(['a']) });
    const changes: unknown[] = [];
    fixture.componentInstance.unitChange.subscribe(change => changes.push(change));
    unfoldUnits();
    const whole = host().querySelector<HTMLInputElement>('.unit-all input[type="checkbox"]')!;
    expect(whole.checked).toBe(false);
    whole.click();
    expect(changes).toEqual([{ unit: 'Unidad 1', selected: true }]);
  });

  it('counts only the sources that will be asked from', () => {
    const own = (id: string, state: NotebookSource['state']): NotebookSource =>
      source(id, { origin: 'own', state });
    expect(
      sourcesInUse([own('a', 'ready'), own('b', 'running'), own('c', 'ready')], new Set(['c'])),
    ).toEqual({ used: 1, total: 3 });
  });

  it('explains an empty "Mis fuentes" and asks the page to add one', () => {
    render({});
    expect(host().textContent).not.toContain('Todavía no sumaste fuentes propias');
    let added = 0;
    let notes = 0;
    fixture.componentInstance.add.subscribe(() => added++);
    fixture.componentInstance.writeNote.subscribe(() => notes++);
    const [note, add] = host().querySelectorAll<HTMLElement>('.panel-head generic-button');
    add.click();
    note.click();
    expect([added, notes]).toEqual([1, 1]);
    // Adding opens "Mías", where the new source will show up.
    fixture.detectChanges();
    expect(host().textContent).toContain('Todavía no sumaste fuentes propias');
  });

  it('warns at the limit and blocks adding', () => {
    render({
      counters: notebookSourceCounters(
        { maxOwnSources: 2 },
        { total: 2, files: 1, linksAndNotes: 1 },
      ),
      ownSources: [source('o1', { origin: 'own' })],
    });
    openTab('Mías');
    expect(host().textContent).toContain('máximo de 2 fuentes propias');
    expect(host().querySelector('.panel-head button')!.hasAttribute('disabled')).toBe(true);
  });

  it('shows the two counters and closes only what is full', () => {
    const limits = { maxOwnSources: 20, maxFiles: 10, maxLinksAndNotes: 10 };
    render({
      counters: notebookSourceCounters(limits, { total: 12, files: 10, linksAndNotes: 2 }),
      maxFileMb: 24,
    });
    openTab('Mías');
    expect(say(host().querySelector('.counters'))).toBe(
      'Archivos 10/10 · máx. 24 MB por archivo Links y notas 2/10',
    );
    expect(host().querySelector('.count.is-full')?.textContent).toContain('Archivos');
    // Files are full: "Sumar" still opens for links, and "Nota" too.
    const [note, add] = host().querySelectorAll<HTMLElement>('.panel-head button');
    expect(note.hasAttribute('disabled')).toBe(false);
    expect(add.hasAttribute('disabled')).toBe(false);
    expect(host().textContent).not.toContain('fuentes propias. Borrá');

    render({
      counters: notebookSourceCounters(limits, { total: 12, files: 2, linksAndNotes: 10 }),
    });
    const [fullNote, stillAdd] = host().querySelectorAll<HTMLElement>('.panel-head button');
    expect(fullNote.hasAttribute('disabled')).toBe(true);
    expect(stillAdd.hasAttribute('disabled')).toBe(false);
  });

  it('never shows ticked an own source that is being read or failed', () => {
    render({
      ownSources: [
        source('ready', { origin: 'own', unit: null }),
        source('running', { origin: 'own', unit: null, state: 'running' }),
        source('failed', { origin: 'own', unit: null, state: 'failed' }),
      ],
    });
    openTab('Mías');
    const boxes = Array.from(
      host().querySelectorAll<HTMLInputElement>('app-notebook-source-item input[type="checkbox"]'),
    ).map(box => box.checked);
    expect(boxes).toEqual([true, false, false]);
  });

  it('asks the page to open the material of a course source', () => {
    const course = source('a', { contentId: 'content-a' });
    render({ courseSources: [course] });
    unfoldUnits();
    const asked: NotebookSourceRequest[] = [];
    fixture.componentInstance.request.subscribe(request => asked.push(request));
    const item = fixture.debugElement.query(By.directive(NotebookSourceItemComponent));
    (item.componentInstance as NotebookSourceItemComponent).action.emit('view');
    expect(asked).toEqual([{ source: course, action: 'view' }]);
  });
});
