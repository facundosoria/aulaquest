import { ComponentFixture, TestBed } from '@angular/core/testing';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';

import { CatalogCriterion } from '../../data-access/rubric-document.models';
import {
  CatalogChoice,
  CatalogChoiceCategory,
  GradingPlanAddDialogComponent,
  NewAiCriterion,
} from './grading-plan-add-dialog.component';

describe('GradingPlanAddDialogComponent', () => {
  let fixture: ComponentFixture<GradingPlanAddDialogComponent>;
  let dialog: GradingPlanAddDialogComponent;

  const label = (): string => dialog.aiLabel();
  const description = (): string => dialog.aiDescription();
  const write = (value: { label: string; description: string }): void => {
    dialog.aiLabel.set(value.label);
    dialog.aiDescription.set(value.description);
  };
  const setOpen = (open: boolean): void => {
    fixture.componentRef.setInput('open', open);
    fixture.detectChanges();
  };

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideSpanishI18n()] });
    fixture = TestBed.createComponent(GradingPlanAddDialogComponent);
    dialog = fixture.componentInstance;
    fixture.componentRef.setInput('dimensions', []);
    fixture.componentRef.setInput('mode', 'ai');
    setOpen(true);
  });

  it('keeps the AI criterion being written when the drawer closes without adding it', () => {
    write({ label: 'Nombres claros', description: 'Las variables dicen qué guardan.' });

    setOpen(false);
    setOpen(true);

    expect(label()).toBe('Nombres claros');
    expect(description()).toBe('Las variables dicen qué guardan.');
  });

  it('starts over once the AI criterion is added', () => {
    const added: NewAiCriterion[] = [];
    dialog.addAi.subscribe(criterion => added.push(criterion));
    write({ label: ' Nombres claros ', description: 'Las variables dicen qué guardan.' });

    dialog.submitAi();

    expect(added).toEqual([
      { label: 'Nombres claros', description: 'Las variables dicen qué guardan.' },
    ]);
    expect(label()).toBe('');
    expect(description()).toBe('');
  });

  it('fills the form with an idea the teacher can adapt', () => {
    dialog.useIdea('explains');

    expect(label()).toBe('Explica su solución');
    expect(description()).toContain('README');
  });

  describe('quality groups', () => {
    const criterion = (id: string, name: string): CatalogCriterion => ({
      id,
      name,
      description: `${name} description`,
      defaultImportance: 'HIGH',
      params: [],
    });
    const choice = (
      id: string,
      name: string,
      blocked: CatalogChoice['blocked'] = null,
    ): CatalogChoice => ({
      criterion: criterion(id, name),
      blocked,
      partial: false,
      reason: '',
    });
    const catalog = (blockedLone: CatalogChoice['blocked'] = null): CatalogChoiceCategory[] => [
      {
        id: 'functions',
        name: 'Funciones',
        criteria: [choice('fn', 'Largo de función', blockedLone)],
      },
      {
        id: 'sql',
        name: 'SQL',
        criteria: [choice('sql-1', 'Sin SELECT *'), choice('sql-2', 'Índices')],
      },
    ];
    const group = (name: string): HTMLElement | null =>
      [...document.body.querySelectorAll<HTMLElement>('generic-disclosure')].find(element =>
        element.textContent?.includes(name),
      ) ?? null;
    const headerAdd = (name: string): HTMLButtonElement | null =>
      group(name)?.querySelector<HTMLButtonElement>('generic-button.quick-add button') ?? null;
    const rowAdds = (name: string): HTMLButtonElement[] => [
      ...(group(name)?.querySelectorAll<HTMLButtonElement>('li.choice button') ?? []),
    ];
    const showSystem = (choices: CatalogChoiceCategory[]): void => {
      fixture.componentRef.setInput('mode', 'system');
      fixture.componentRef.setInput('catalog', choices);
      fixture.detectChanges();
    };

    it('adds the lone rubric of a group from its header, without opening the group', () => {
      const added: CatalogCriterion[] = [];
      dialog.addCriterion.subscribe(value => added.push(value));
      showSystem(catalog());

      const button = headerAdd('Funciones');
      expect(button).not.toBeNull();
      expect(button?.closest('button') === button).toBe(true);
      expect(button?.parentElement?.closest('button')).toBeNull();
      expect(button?.getAttribute('aria-label')).toBe('Agregar Largo de función');
      button?.click();

      expect(added.map(value => value.id)).toEqual(['fn']);
      const toggle = group('Funciones')?.querySelector('button[aria-expanded]');
      expect(toggle?.getAttribute('aria-expanded')).toBe('false');
    });

    it('offers no header button for a group with several rubrics, but one on each row', () => {
      const added: CatalogCriterion[] = [];
      dialog.addCriterion.subscribe(value => added.push(value));
      showSystem(catalog());

      expect(headerAdd('SQL')).toBeNull();
      const rows = rowAdds('SQL');
      expect(rows.length).toBe(2);
      expect(rows.map(button => button.getAttribute('aria-label'))).toEqual([
        'Agregar Sin SELECT *',
        'Agregar Índices',
      ]);
      rows[1].click();
      expect(added.map(value => value.id)).toEqual(['sql-2']);
    });

    it('shows the tag instead of the header button when the lone rubric is in the plan', () => {
      showSystem(catalog('added'));

      expect(headerAdd('Funciones')).toBeNull();
      const header = group('Funciones')?.querySelector('.head .slot-actions');
      expect(header?.textContent).toContain('Ya está en el plan');
    });

    describe('title of a group', () => {
      const titleText = (name: string): string =>
        group(name)?.querySelector('.title-text')?.textContent?.trim() ?? '';
      const chip = (name: string): HTMLElement | null =>
        group(name)?.querySelector<HTMLElement>('.head .slot-meta generic-badge') ?? null;

      it('titles a group with one rubric with the rubric and tells the category in a chip', () => {
        showSystem(catalog());

        expect(titleText('Funciones')).toBe('Largo de función');
        expect(chip('Funciones')?.textContent?.trim()).toBe('Funciones');
        expect(group('Funciones')?.querySelector('.body')?.contains(chip('Funciones'))).toBe(false);
      });

      it('repeats no heading with the rubric name in the body of a lone rubric', () => {
        showSystem(catalog());
        group('Funciones')?.querySelector<HTMLButtonElement>('button[aria-expanded]')?.click();
        fixture.detectChanges();

        const body = group('Funciones')?.querySelector<HTMLElement>('.body');
        expect(body?.querySelector('strong')).toBeNull();
        expect(body?.textContent?.trim()).toBe('Largo de función description');
      });

      it('titles a group with several rubrics with the category and shows no category chip', () => {
        showSystem(catalog());

        expect(titleText('SQL')).toBe('SQL');
        expect(chip('SQL')).toBeNull();
      });

      it('names the rubric, not the category, in the Quitar of a lone rubric in the plan', () => {
        showSystem(catalog('added'));

        const remove = group('Funciones')?.querySelector('[data-focus="h:fn:remove"] button');
        expect(remove?.getAttribute('aria-label')).toBe('Quitar Largo de función del plan');
        expect(titleText('Funciones')).toBe('Largo de función');
        expect(chip('Funciones')?.textContent?.trim()).toBe('Funciones');
      });
    });

    describe('expanded body', () => {
      const body = (name: string): HTMLElement | null =>
        group(name)?.querySelector<HTMLElement>('.body') ?? null;
      const headerOf = (name: string): HTMLElement | null =>
        group(name)?.querySelector<HTMLElement>('.head .slot-actions') ?? null;
      const expand = (name: string): void => {
        group(name)?.querySelector<HTMLButtonElement>('button[aria-expanded]')?.click();
        fixture.detectChanges();
      };

      it('shows only the description of a lone rubric to add, with the Agregar in the header', () => {
        showSystem(catalog());
        expand('Funciones');

        expect(
          group('Funciones')?.querySelector('button[aria-expanded]')?.getAttribute('aria-expanded'),
        ).toBe('true');
        expect(body('Funciones')?.textContent).toContain('Largo de función');
        expect(body('Funciones')?.textContent).toContain('Largo de función description');
        expect(body('Funciones')?.querySelectorAll('button, generic-badge').length).toBe(0);
        expect(
          headerOf('Funciones')?.querySelector('generic-button.quick-add button'),
        ).not.toBeNull();
      });

      it('shows no tag nor Quitar in the body of a lone rubric in the plan, only in the header', () => {
        showSystem(catalog('added'));
        expand('Funciones');

        expect(body('Funciones')?.textContent).toContain('Largo de función');
        expect(body('Funciones')?.querySelectorAll('button, generic-badge').length).toBe(0);
        expect(body('Funciones')?.textContent).not.toContain('Ya está en el plan');
        expect(headerOf('Funciones')?.textContent).toContain('Ya está en el plan');
        expect(
          headerOf('Funciones')?.querySelector('[data-focus="h:fn:remove"] button') ?? null,
        ).not.toBeNull();
      });

      it('keeps Agregar, Quitar and the tag on the rows of a group with several rubrics', () => {
        showSystem([
          {
            id: 'sql',
            name: 'SQL',
            criteria: [choice('sql-1', 'Sin SELECT *', 'added'), choice('sql-2', 'Índices')],
          },
        ]);
        expand('SQL');

        const rows = body('SQL')?.querySelectorAll<HTMLElement>('li.choice') ?? [];
        expect(rows.length).toBe(2);
        expect(rows[0].textContent).toContain('Ya está en el plan');
        expect(rows[0].querySelector('[data-focus="r:sql-1:remove"] button')).not.toBeNull();
        expect(rows[1].querySelector('[data-focus="r:sql-2:add"] button')).not.toBeNull();
        expect(headerOf('SQL')?.children.length ?? 0).toBe(0);
      });

      it('emits the criterion from the header Agregar of a lone rubric and focuses its Quitar', async () => {
        const added: string[] = [];
        dialog.addCriterion.subscribe(value => added.push(value.id));
        showSystem(catalog());
        expand('Funciones');

        headerOf('Funciones')
          ?.querySelector<HTMLButtonElement>('generic-button.quick-add button')
          ?.click();
        fixture.componentRef.setInput('catalog', catalog('added'));
        fixture.detectChanges();
        await fixture.whenStable();

        expect(added).toEqual(['fn']);
        expect(document.activeElement).toBe(
          headerOf('Funciones')?.querySelector('[data-focus="h:fn:remove"] button') ?? null,
        );
      });
    });

    // The kit renders the header (`.head`, with the `.slot-actions` slot) and the collapsible
    // `.body` as siblings: a control is visible while the group is closed only if it is in the
    // header. jsdom does not hide a closed body, so the test checks where the nodes land.
    describe('projection into the header slot', () => {
      const header = (name: string): HTMLElement | null =>
        group(name)?.querySelector<HTMLElement>('.head .slot-actions') ?? null;
      const inBody = (name: string, element: Element | null): boolean =>
        !!element && !!group(name)?.querySelector('.body')?.contains(element);
      const isClosed = (name: string): boolean =>
        group(name)?.querySelector('button[aria-expanded]')?.getAttribute('aria-expanded') ===
        'false';

      it('puts the tag and Quitar of a lone rubric in the plan in the header of the closed group', () => {
        showSystem(catalog('added'));

        const slot = header('Funciones');
        const tag = slot?.querySelector('generic-badge') ?? null;
        const remove =
          slot?.querySelector<HTMLButtonElement>('[data-focus="h:fn:remove"] button') ?? null;
        expect(isClosed('Funciones')).toBe(true);
        expect(tag?.textContent).toContain('Ya está en el plan');
        expect(remove?.textContent).toContain('Quitar');
        expect(inBody('Funciones', tag)).toBe(false);
        expect(inBody('Funciones', remove)).toBe(false);
      });

      it('removes from the header at once and leaves no confirmation behind', () => {
        const removed: string[] = [];
        dialog.removeCriterion.subscribe(value => removed.push(value.id));
        showSystem(catalog('added'));

        header('Funciones')
          ?.querySelector<HTMLButtonElement>('[data-focus="h:fn:remove"] button')
          ?.click();
        fixture.detectChanges();

        expect(removed).toEqual(['fn']);
        expect(group('Funciones')?.querySelector('[role="group"]')).toBeNull();
        const slot = header('Funciones');
        expect(slot?.querySelector('[data-focus="h:fn:remove"] button')).not.toBeNull();
        expect(inBody('Funciones', slot?.querySelector('generic-badge') ?? null)).toBe(false);
      });

      it('puts the quick Agregar of a lone rubric in the header of the closed group', () => {
        showSystem(catalog());

        const add = header('Funciones')?.querySelector('generic-button.quick-add') ?? null;
        expect(isClosed('Funciones')).toBe(true);
        expect(add).not.toBeNull();
        expect(inBody('Funciones', add)).toBe(false);
      });

      it('leaves the header of a group with several rubrics empty', () => {
        showSystem(catalog('added'));

        expect(header('SQL')?.children.length ?? 0).toBe(0);
      });
    });
  });

  describe('taking an item out of the plan', () => {
    const criterion = (id: string, name: string): CatalogCriterion => ({
      id,
      name,
      description: `${name} description`,
      defaultImportance: 'HIGH',
      params: [],
    });
    const choice = (
      id: string,
      name: string,
      blocked: CatalogChoice['blocked'],
    ): CatalogChoice => ({
      criterion: criterion(id, name),
      blocked,
      partial: false,
      reason: '',
    });
    const show = (): void => {
      fixture.componentRef.setInput('mode', 'system');
      fixture.componentRef.setInput('dimensions', [
        { value: 'CORRECTNESS', blocked: 'added' },
        { value: 'COMPLEXITY', blocked: null },
        { value: 'STYLE', blocked: 'notApplicable' },
      ]);
      fixture.componentRef.setInput('catalog', [
        { id: 'functions', name: 'Funciones', criteria: [choice('fn', 'Largo', 'added')] },
        {
          id: 'sql',
          name: 'SQL',
          criteria: [choice('sql-1', 'Sin SELECT *', 'added'), choice('sql-2', 'Índices', null)],
        },
      ] satisfies CatalogChoiceCategory[]);
      fixture.detectChanges();
    };
    const control = (name: string): HTMLButtonElement | null =>
      document.body.querySelector<HTMLButtonElement>(`[data-focus="${name}"] button`);
    const click = (name: string): void => {
      control(name)?.click();
      fixture.detectChanges();
    };

    it('offers Quitar next to the tag in the result row, the lone group header and the sub-rubric row', () => {
      show();

      for (const key of ['d:CORRECTNESS', 'h:fn', 'r:sql-1']) {
        const remove = control(`${key}:remove`);
        expect(remove).not.toBeNull();
        expect(remove?.textContent).toContain('Quitar');
      }
      const header = document.body.querySelector('generic-disclosure [disclosureActions]');
      expect(header).not.toBeNull();
      expect(control('h:fn:remove')?.parentElement?.closest('button')).toBeNull();
      const toggle = [...document.body.querySelectorAll('generic-disclosure')]
        .find(element => element.textContent?.includes('Funciones'))
        ?.querySelector('button[aria-expanded]');
      expect(toggle?.contains(control('h:fn:remove') as Node)).toBe(false);
    });

    it('names the rubric in the accessible name and offers nothing for what is not in the plan', () => {
      show();

      expect(control('h:fn:remove')?.getAttribute('aria-label')).toBe('Quitar Largo del plan');
      expect(control('r:sql-1:remove')?.getAttribute('aria-label')).toBe(
        'Quitar Sin SELECT * del plan',
      );
      expect(control('d:COMPLEXITY:remove')).toBeNull();
      expect(control('d:STYLE:remove')).toBeNull();
      expect(control('r:sql-2:remove')).toBeNull();
    });

    it('removes a dimension at once on a single click, with no confirmation', () => {
      const removed: string[] = [];
      dialog.removeDimension.subscribe(value => removed.push(value));
      show();

      click('d:CORRECTNESS:remove');

      expect(removed).toEqual(['CORRECTNESS']);
      expect(document.body.querySelector('[role="group"]')).toBeNull();
      expect(document.body.querySelector('.confirm-strip')).toBeNull();
      expect(control('d:CORRECTNESS:yes')).toBeNull();
      expect(control('d:CORRECTNESS:no')).toBeNull();
    });

    it('removes the lone group header rubric and a sub-rubric row on one click each', () => {
      const criteria: string[] = [];
      dialog.removeCriterion.subscribe(value => criteria.push(value.id));
      show();

      click('h:fn:remove');
      click('r:sql-1:remove');

      expect(criteria).toEqual(['fn', 'sql-1']);
      expect(document.body.querySelector('[role="group"]')).toBeNull();
    });

    it('moves the focus to Agregar once the entry flips', async () => {
      show();

      // The parent flips the entry in the same pass the click triggers: no render in between.
      control('d:CORRECTNESS:remove')?.click();
      fixture.componentRef.setInput('dimensions', [
        { value: 'CORRECTNESS', blocked: null },
        { value: 'COMPLEXITY', blocked: null },
        { value: 'STYLE', blocked: 'notApplicable' },
      ]);
      fixture.detectChanges();
      await fixture.whenStable();

      expect(document.activeElement).toBe(control('d:CORRECTNESS:add'));
    });

    it('flips the entry back to Agregar once the plan no longer holds it', () => {
      show();
      fixture.componentRef.setInput('dimensions', [
        { value: 'CORRECTNESS', blocked: null },
        { value: 'COMPLEXITY', blocked: null },
        { value: 'STYLE', blocked: 'notApplicable' },
      ]);
      fixture.detectChanges();

      expect(control('d:CORRECTNESS:remove')).toBeNull();
      expect(control('d:CORRECTNESS:add')).not.toBeNull();
    });

    it('does not offer to remove while the plan is locked', () => {
      show();
      fixture.componentRef.setInput('locked', true);
      fixture.detectChanges();

      expect(control('d:CORRECTNESS:remove')?.disabled).toBe(true);
    });
  });

  describe('independent evaluations and the composite one', () => {
    const criterion = (id: string, name: string): CatalogCriterion => ({
      id,
      name,
      description: `${name} description`,
      defaultImportance: 'HIGH',
      params: [],
    });
    const choice = (id: string, name: string): CatalogChoice => ({
      criterion: criterion(id, name),
      blocked: null,
      partial: false,
      reason: '',
    });
    const dimensions = [
      { value: 'CORRECTNESS', blocked: null },
      { value: 'COMPLEXITY', blocked: null },
      { value: 'STYLE', blocked: null },
    ];
    const show = (categories: CatalogChoiceCategory[]): void => {
      fixture.componentRef.setInput('mode', 'system');
      fixture.componentRef.setInput('dimensions', dimensions);
      fixture.componentRef.setInput('catalog', categories);
      fixture.detectChanges();
    };
    const categories = (): CatalogChoiceCategory[] => [
      { id: 'functions', name: 'Funciones', criteria: [choice('fn', 'Largo')] },
      {
        id: 'sql',
        name: 'SQL',
        criteria: [choice('sql-1', 'Sin SELECT *'), choice('sql-2', 'Índices')],
      },
    ];
    const heads = (): string[] =>
      [...document.body.querySelectorAll('.section-head')].map(head =>
        (head.textContent ?? '').replace(/\s+/g, ' ').trim(),
      );

    it('titles the two zones and counts what each holds', () => {
      show(categories());

      expect(heads()).toEqual([
        'Evaluaciones independientes 3 evaluaciones',
        'Evaluación compuesta 1 evaluación · 3 revisiones',
      ]);
      expect(document.body.textContent).not.toContain('Sobre el resultado');
      expect(document.body.textContent).not.toContain('Sobre la calidad del código');
    });

    it('uses the singular for a single review', () => {
      show([{ id: 'functions', name: 'Funciones', criteria: [choice('fn', 'Largo')] }]);

      expect(heads()[1]).toBe('Evaluación compuesta 1 evaluación · 1 revisión');
    });

    it('holds the categories inside one container titled Calidad del código', () => {
      show(categories());

      const composite = document.body.querySelectorAll('.composite');
      expect(composite.length).toBe(1);
      expect(composite[0].querySelector('.composite-title')?.textContent).toContain(
        'Calidad del código',
      );
      expect(composite[0].textContent).toContain(
        'Una sola evaluación formada por varias revisiones. Elegís cuáles la componen y su peso es uno solo',
      );
      const members = composite[0].querySelector('.members');
      expect(members?.querySelectorAll('generic-disclosure').length).toBe(2);
      expect(document.body.querySelectorAll('generic-disclosure').length).toBe(2);
    });

    describe('descriptions inside info markers', () => {
      const subtitle = 'El sistema la mide con reglas fijas. Después ajustás cuánto vale.';
      const sectionHint = 'Cada una vale por sí misma y tiene su propio peso';
      const drawerMarker = (): HTMLButtonElement | null =>
        document.body.querySelector<HTMLButtonElement>('.dialog-title app-help-hint button');
      const sectionMarker = (): HTMLButtonElement | null =>
        document.body.querySelector<HTMLButtonElement>(
          'section.group-result .section-head app-help-hint button',
        );
      const visibleText = (): string =>
        [...document.body.querySelectorAll('.dialog, generic-drawer header, generic-drawer .head')]
          .map(element => element.textContent ?? '')
          .join(' ');

      it('does not show the drawer subtitle or the section hint as plain text', () => {
        show(categories());

        expect(document.body.textContent).not.toContain(subtitle);
        expect(document.body.textContent).not.toContain(sectionHint);
        expect(visibleText()).not.toContain(subtitle);
        expect(visibleText()).not.toContain(sectionHint);
        expect(document.body.querySelector('section.group-result p.hint')).toBeNull();
      });

      const title = 'Agregar una revisión automática';
      const headings = (): HTMLElement[] =>
        [...document.body.querySelectorAll<HTMLElement>('h2')].filter(
          heading => heading.textContent?.trim() === title,
        );

      it('puts the drawer marker right after the title text, in the same row, named after the title', () => {
        show(categories());

        const marker = drawerMarker();
        expect(marker).not.toBeNull();
        expect(marker?.getAttribute('aria-label')).toBe(`Ayuda: ${title}`);
        expect(marker?.getAttribute('aria-haspopup')).toBe('dialog');
        const [heading] = headings();
        const host = marker?.closest('app-help-hint');
        expect(heading).toBeDefined();
        expect(host?.parentElement).toBe(heading.parentElement);
        expect(heading.nextElementSibling).toBe(host ?? null);
        expect(heading.parentElement?.matches('.dialog > .dialog-title')).toBe(true);
        expect(heading.contains(marker)).toBe(false);
      });

      it('leaves no standalone row for the marker: the title row comes first, before both sections', () => {
        show(categories());

        expect(document.body.querySelector('.dialog-head')).toBeNull();
        const row = document.body.querySelector('.dialog > .dialog-title');
        expect(document.body.querySelector('.dialog')?.firstElementChild).toBe(row);
        expect(row?.nextElementSibling?.matches('section.group-result')).toBe(true);
        expect(document.body.querySelector('section')?.contains(drawerMarker())).toBe(false);
      });

      it('announces the title once: the dialog is named after it and the kit draws no second heading', () => {
        show(categories());

        const dialogs = document.body.querySelectorAll('[role="dialog"][aria-label]');
        const named = [...dialogs].filter(element => element.getAttribute('aria-label') === title);
        expect(named.length).toBe(1);
        expect(headings().length).toBe(1);
        expect(document.body.querySelector('.tpi-drawer-head')).toBeNull();
        expect(
          document.body.querySelector('[role="dialog"] button[aria-label="Cerrar"]'),
        ).not.toBeNull();
      });

      it('keeps the kit title and subtitle in AI mode, with no title row of its own', () => {
        fixture.componentRef.setInput('mode', 'ai');
        fixture.detectChanges();

        const kitHead = document.body.querySelector('.tpi-drawer-head');
        expect(kitHead?.querySelector('h2')?.textContent?.trim()).toBe(
          'Agregar un criterio para la IA',
        );
        expect(document.body.querySelector('.dialog-title')).toBeNull();
        expect(document.body.querySelector('.dialog app-help-hint')).toBeNull();
      });

      it('gives the drawer subtitle as the content of its marker', () => {
        show(categories());

        drawerMarker()?.click();
        fixture.detectChanges();

        expect(document.body.textContent).toContain(subtitle);
      });

      it('puts the section marker in the header row after the title and the count', () => {
        show(categories());

        const head = document.body.querySelector('section.group-result .section-head');
        const marker = sectionMarker();
        expect(marker).not.toBeNull();
        expect(marker?.getAttribute('aria-label')).toBe('Ayuda: Evaluaciones independientes');
        expect(marker?.getAttribute('aria-haspopup')).toBe('dialog');
        const kids = [...(head?.children ?? [])].map(child => child.tagName.toLowerCase());
        expect(kids).toEqual(['h3', 'generic-badge', 'app-help-hint']);
        expect(head?.querySelector('app-help-hint')?.closest('li')).toBeNull();
      });

      it('gives the section hint as the content of its marker', () => {
        show(categories());

        sectionMarker()?.click();
        fixture.detectChanges();

        expect(document.body.textContent).toContain(sectionHint);
      });

      it('leaves the composite hint visible', () => {
        show(categories());

        expect(document.body.querySelector('.composite p.hint')?.textContent).toContain(
          'Una sola evaluación formada por varias revisiones',
        );
      });
    });

    describe('independent evaluations as single rows', () => {
      const rows = (): HTMLElement[] => [
        ...document.body.querySelectorAll<HTMLElement>('section.group-result li.choice-row'),
      ];
      const hints: Record<string, string> = {
        Corrección: 'Si la solución cumple el enunciado y pasa las pruebas automáticas.',
        Complejidad: 'Si el código está ordenado, sin anidar ni enredar de más.',
        Estilo: 'Si el código se lee bien y respeta las convenciones de nombres y estructura.',
      };

      it('draws one full-width row per evaluation, stacked, and no card grid', () => {
        show(categories());

        const list = rows();
        expect(list.length).toBe(3);
        expect(list.map(row => row.querySelector('strong')?.textContent?.trim())).toEqual([
          'Corrección',
          'Complejidad',
          'Estilo',
        ]);
        for (const row of list) {
          expect(row.closest('.composite')).toBeNull();
          expect(row.parentElement?.matches('ul.choices.rows')).toBe(true);
        }
        expect(document.body.querySelector('.choice-card')).toBeNull();
        expect(document.body.querySelector('.cards')).toBeNull();
      });

      it('puts the name, its info marker and the action inside the same row', () => {
        show(categories());

        expect(rows().length).toBe(3);
        for (const row of rows()) {
          const name = row.querySelector('.choice-name');
          expect(name?.querySelector('strong')).not.toBeNull();
          expect(name?.querySelector('app-help-hint')).not.toBeNull();
          const action = row.querySelector('.choice-actions generic-button button');
          expect(action?.textContent).toContain('Agregar');
          expect(name?.contains(action ?? null)).toBe(false);
        }
      });

      it('names the evaluation in the info marker and keeps its description out of the row', () => {
        show(categories());

        expect(rows().length).toBe(3);
        for (const row of rows()) {
          const name = row.querySelector('strong')?.textContent?.trim() ?? '';
          const trigger = row.querySelector<HTMLElement>('app-help-hint button');
          expect(trigger).not.toBeNull();
          expect(trigger?.getAttribute('aria-label')).toContain(name);
          expect(row.querySelector('.hint')).toBeNull();
          expect(row.textContent).not.toContain(hints[name]);
        }
      });

      it('gives the description as the content of the info marker, reachable from its button', () => {
        show(categories());

        const trigger = rows()[0].querySelector<HTMLButtonElement>('app-help-hint button');
        trigger?.click();
        fixture.detectChanges();

        expect(trigger?.getAttribute('aria-haspopup')).toBe('dialog');
        expect(document.body.textContent).toContain(hints['Corrección']);
        expect(rows()[0].textContent).not.toContain(hints['Corrección']);
      });

      it('shows the tag and Quitar in the row of an evaluation that is in the plan', () => {
        fixture.componentRef.setInput('mode', 'system');
        fixture.componentRef.setInput('dimensions', [
          { value: 'CORRECTNESS', blocked: 'added' },
          { value: 'COMPLEXITY', blocked: null },
          { value: 'STYLE', blocked: 'notApplicable' },
        ]);
        fixture.detectChanges();

        const [added, open, off] = rows();
        const actions = added.querySelector('.choice-actions');
        expect(actions?.textContent).toContain('Ya está en el plan');
        expect(
          actions?.querySelector('[data-focus="d:CORRECTNESS:remove"] button')?.textContent,
        ).toContain('Quitar');
        expect(open.querySelector('[data-focus="d:COMPLEXITY:add"] button')).not.toBeNull();
        const disabled = off.querySelector<HTMLButtonElement>('[data-focus="d:STYLE:add"] button');
        expect(disabled?.disabled).toBe(true);
        expect(off.querySelector('.choice-actions')?.textContent).toContain(
          'Este lenguaje no evalúa esta dimensión',
        );
      });
    });
  });

  it('marks the result and the quality sections as two different zones', () => {
    fixture.componentRef.setInput('mode', 'system');
    fixture.detectChanges();

    expect(document.body.querySelector('section.group-result')).not.toBeNull();
    expect(document.body.querySelector('section.group-quality')).not.toBeNull();
  });

  it('lists the dimensions with the ones already in the plan marked and not offered', () => {
    fixture.componentRef.setInput('mode', 'system');
    fixture.componentRef.setInput('dimensions', [
      { value: 'CORRECTNESS', blocked: 'added' },
      { value: 'STYLE', blocked: null },
    ]);
    fixture.detectChanges();
    const drawer = document.body;

    expect(drawer.textContent).toContain('Ya está en el plan');
    expect(drawer.textContent).toContain('Evaluaciones independientes');
  });
});
