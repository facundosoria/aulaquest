import { type DebugElement } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By, DomSanitizer } from '@angular/platform-browser';
import { afterEach, describe, expect, it, vi } from 'vitest';

import { provideFakeI18n } from '../../../../core/i18n/i18n-testing';
import { ResourceWizardComponent } from './resource-wizard.component';

function el(debug: DebugElement): HTMLElement {
  return debug.nativeElement as HTMLElement;
}

/** Picks a view of the text editor by its label, the way the teacher does. */
function pickTextView(fixture: ComponentFixture<ResourceWizardComponent>, label: string): void {
  const button = fixture.debugElement
    .queryAll(By.css('.text-switches generic-segmented button'))
    .find(item => el(item).textContent.trim() === label);
  el(button!).click();
}

describe('ResourceWizardComponent', () => {
  afterEach(() => vi.restoreAllMocks());

  async function create(): Promise<ComponentFixture<ResourceWizardComponent>> {
    await TestBed.configureTestingModule({
      imports: [ResourceWizardComponent],
      providers: [provideFakeI18n()],
    }).compileComponents();
    const fixture = TestBed.createComponent(ResourceWizardComponent);
    fixture.detectChanges();
    return fixture;
  }

  function stepButtons(fixture: ComponentFixture<ResourceWizardComponent>): DebugElement[] {
    return fixture.debugElement.queryAll(By.css('.stepper button.step'));
  }

  function control(step: DebugElement): HTMLButtonElement {
    return el(step) as HTMLButtonElement;
  }

  function nextButton(
    fixture: ComponentFixture<ResourceWizardComponent>,
  ): DebugElement | undefined {
    return fixture.debugElement
      .queryAll(By.css('.footer generic-button'))
      .find(button => el(button).textContent.trim() === 'resourceWizard.actions.next');
  }

  it('renders the three-step stepper with the content step active', async () => {
    const fixture = await create();
    const steps = stepButtons(fixture);
    expect(steps).toHaveLength(3);
    expect(el(steps[0]).classList).toContain('active');
    expect(el(steps[0]).getAttribute('aria-current')).toBe('step');
    expect(control(steps[1]).disabled).toBe(true);
    expect(control(steps[2]).disabled).toBe(true);
  });

  it('draws each step with the kit ghost button and the step styling on the native button', async () => {
    const fixture = await create();
    const steps = stepButtons(fixture);
    steps.forEach(step => {
      expect(el(step).classList).toContain('step');
      expect(control(step).classList).toContain('tpi-btn');
      expect(control(step).classList).toContain('tpi-btn-ghost');
      expect(control(step).classList).toContain('tpi-btn-sm');
    });
    expect(fixture.debugElement.queryAll(By.css('.stepper .step-line'))).toHaveLength(2);
    expect(el(steps[0]).querySelector('.num')?.textContent?.trim()).toBe('1');
  });

  it('offers the four kinds as one row of radio buttons', async () => {
    const fixture = await create();
    const kinds = fixture.debugElement.queryAll(By.css('.kind-row [role="radio"]'));
    expect(kinds.map(kind => el(kind).getAttribute('data-value'))).toEqual([
      'file',
      'link',
      'video',
      'text',
    ]);
    expect(el(kinds[0]).getAttribute('tabindex')).toBe('0');
    expect(el(kinds[1]).getAttribute('tabindex')).toBe('-1');
  });

  it('picks a kind with a click or with the arrow keys', async () => {
    const fixture = await create();
    const state = fixture.componentInstance.state;
    const kinds = fixture.debugElement.queryAll(By.css('.kind-row [role="radio"]'));

    el(kinds[1]).click();
    fixture.detectChanges();
    expect(state.draft().kind).toBe('link');
    expect(el(kinds[1]).getAttribute('aria-checked')).toBe('true');

    el(kinds[1]).dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowRight', bubbles: true }));
    fixture.detectChanges();
    expect(state.draft().kind).toBe('video');
    expect(el(kinds[2]).getAttribute('aria-checked')).toBe('true');
  });

  it('does not advance with an invalid content step and shows the errors', async () => {
    const fixture = await create();
    nextButton(fixture)?.triggerEventHandler('click', null);
    fixture.detectChanges();

    expect(fixture.componentInstance.state.step()).toBe(1);
    expect(fixture.componentInstance.state.contentErrorsShown()).toBe(true);
    expect(el(fixture.debugElement).textContent).toContain('resourceWizard.errors.kindMissing');
  });

  it('moves to the placeholder steps once the content is valid', async () => {
    const fixture = await create();
    const state = fixture.componentInstance.state;
    state.pickKind('link');
    state.patch({ title: 'Guía', linkUrl: 'https://example.com/guia' });
    fixture.detectChanges();

    nextButton(fixture)?.triggerEventHandler('click', null);
    fixture.detectChanges();

    expect(state.step()).toBe(2);
    const steps = stepButtons(fixture);
    expect(el(steps[1]).classList).toContain('active');
    expect(control(steps[1]).disabled).toBe(false);
    expect(el(fixture.debugElement).textContent).toContain('resourceWizard.availability.question');
  });

  it('embeds a YouTube video from youtube-nocookie.com only', async () => {
    const fixture = await create();
    const state = fixture.componentInstance.state;
    state.pickKind('video');
    state.patch({ videoUrl: 'https://youtu.be/dQw4w9WgXcQ' });
    fixture.detectChanges();

    const iframe = fixture.debugElement.query(By.css('iframe.yt-frame'));
    expect(iframe).not.toBeNull();
    expect(el(iframe).getAttribute('src')).toBe(
      'https://www.youtube-nocookie.com/embed/dQw4w9WgXcQ',
    );
  });

  it('does not trust or render a video address that is not the no-cookie embed', async () => {
    const fixture = await create();
    const bypass = vi.spyOn(TestBed.inject(DomSanitizer), 'bypassSecurityTrustResourceUrl');
    const state = fixture.componentInstance.state;
    state.pickKind('video');
    state.patch({ videoUrl: 'https://evil.example/embed/dQw4w9WgXcQ' });
    fixture.detectChanges();

    expect(bypass).not.toHaveBeenCalled();
    expect(fixture.debugElement.query(By.css('iframe'))).toBeNull();
  });

  it('keeps the link typed when the kind is switched and back', async () => {
    const fixture = await create();
    const state = fixture.componentInstance.state;
    state.pickKind('link');
    state.patch({ linkUrl: 'https://example.com/guia' });
    fixture.detectChanges();
    state.pickKind('text');
    fixture.detectChanges();
    state.pickKind('link');
    fixture.detectChanges();

    const input = fixture.debugElement.query(By.css('input[type="url"]'));
    expect((el(input) as HTMLInputElement).value).toBe('https://example.com/guia');
  });

  it('shows the HTML text in the same sandboxed frame the course uses, without scripts', async () => {
    const fixture = await create();
    const state = fixture.componentInstance.state;
    state.pickKind('text');
    state.patch({ textFormat: 'html', html: '<p>hola</p><script>alert(1)</script>' });
    fixture.detectChanges();
    pickTextView(fixture, 'resourceWizard.text.viewPreview');
    fixture.detectChanges();
    fixture.detectChanges();

    const frame = el(fixture.debugElement.query(By.css('app-html-page-frame iframe')));
    const sandbox = frame.getAttribute('sandbox')?.split(/\s+/) ?? [];
    expect(sandbox).not.toContain('allow-scripts');
    const srcdoc = frame.getAttribute('srcdoc') ?? '';
    expect(srcdoc).toContain('hola');
    expect(srcdoc).not.toContain('alert(1)');
    expect(fixture.debugElement.query(By.css('.preview'))).toBeNull();
  });

  it('keeps the styles of a full HTML page in the preview', async () => {
    const fixture = await create();
    const state = fixture.componentInstance.state;
    state.pickKind('text');
    state.patch({
      textFormat: 'html',
      html: '<style>h1 { color: rebeccapurple; }</style><h1>Unidad</h1>',
    });
    fixture.detectChanges();
    pickTextView(fixture, 'resourceWizard.text.viewPreview');
    fixture.detectChanges();
    fixture.detectChanges();

    const srcdoc = el(
      fixture.debugElement.query(By.css('app-html-page-frame iframe')),
    ).getAttribute('srcdoc');
    expect(srcdoc).toContain('h1 { color: rebeccapurple; }');
  });

  it('keeps the Markdown preview as the sanitized HTML inside the page', async () => {
    const fixture = await create();
    const state = fixture.componentInstance.state;
    state.pickKind('text');
    state.patch({ textFormat: 'markdown', markdown: '# Título\n\n<script>alert(1)</script>' });
    fixture.detectChanges();
    pickTextView(fixture, 'resourceWizard.text.viewPreview');
    fixture.detectChanges();
    fixture.detectChanges();

    expect(fixture.debugElement.query(By.css('app-html-page-frame'))).toBeNull();
    const preview = el(fixture.debugElement.query(By.css('.preview')));
    expect(preview.querySelector('h1')?.textContent).toBe('Título');
    expect(preview.querySelector('script')).toBeNull();
  });
  it('stops on step 1 and says why when the title is already used in the unit', async () => {
    const fixture = await create();
    fixture.componentRef.setInput('panelRows', [
      {
        id: 'a',
        title: 'Guía SQL',
        icon: 'file',
        availability: 'Sin límite de tiempo',
        requirement: null,
      },
    ]);
    const wizard = fixture.componentInstance;
    wizard.state.pickKind('link');
    wizard.state.patch({ title: 'guía sql', linkUrl: 'https://example.com/guia' });
    fixture.detectChanges();

    el(nextButton(fixture)!.query(By.css('button'))).click();
    fixture.detectChanges();

    expect(wizard.state.step()).toBe(1);
    expect(el(fixture.debugElement).textContent).toContain('resourceWizard.errors.titleDuplicate');
  });

  it('shows the unit as it is in step 2, with the new resource marked as the last row', async () => {
    const fixture = await create();
    fixture.componentRef.setInput('unitTitle', 'Unidad 1');
    fixture.componentRef.setInput('panelRows', [
      {
        id: 'a',
        title: 'Nodo a',
        icon: 'file',
        availability: 'Sin límite de tiempo',
        requirement: null,
      },
      {
        id: 'b',
        title: 'Nodo b',
        icon: 'file',
        availability: 'Sin límite de tiempo',
        requirement: null,
      },
    ]);
    fixture.componentInstance.state.pickKind('link');
    fixture.componentInstance.state.patch({ title: 'Guía', linkUrl: 'https://example.com/guia' });
    fixture.componentInstance.state.goTo(2);
    fixture.detectChanges();

    const rows = fixture.debugElement.queryAll(By.css('.result .row'));
    expect(rows).toHaveLength(3);
    expect(el(rows[2]).classList).toContain('mine');
    expect(el(rows[0]).classList).not.toContain('mine');
    expect(el(rows[2]).textContent).toContain('Guía');
  });

  it('shows no dates when the resource is always visible', async () => {
    const fixture = await create();
    const state = fixture.componentInstance.state;
    state.pickKind('link');
    state.patch({ title: 'Guía', linkUrl: 'https://example.com/guia' });
    state.goTo(2);
    state.setAvailability({ kind: 'always' });
    fixture.detectChanges();

    expect(fixture.debugElement.query(By.css('.datebox'))).toBeNull();
    expect(fixture.debugElement.query(By.css('generic-date-field'))).toBeNull();
  });

  it('shows only the Desde date when the resource is visible from a day', async () => {
    const fixture = await create();
    const state = fixture.componentInstance.state;
    state.pickKind('link');
    state.patch({ title: 'Guía', linkUrl: 'https://example.com/guia' });
    state.goTo(2);
    state.setAvailability({ kind: 'from' });
    fixture.detectChanges();

    const fields = fixture.debugElement.queryAll(By.css('.datebox generic-date-field'));
    expect(fields).toHaveLength(1);
    expect(el(fields[0]).textContent).toContain('resourceWizard.availability.fromLabel');
  });

  it('shows Desde and Hasta when the resource is visible for a period', async () => {
    const fixture = await create();
    const state = fixture.componentInstance.state;
    state.pickKind('link');
    state.patch({ title: 'Guía', linkUrl: 'https://example.com/guia' });
    state.goTo(2);
    state.setAvailability({ kind: 'range', from: '2026-11-18', to: '2026-11-30' });
    fixture.detectChanges();

    const fields = fixture.debugElement.queryAll(By.css('.datebox generic-date-field'));
    expect(fields).toHaveLength(2);
    expect(el(fields[0]).textContent).toContain('resourceWizard.availability.fromLabel');
    expect(el(fields[1]).textContent).toContain('resourceWizard.availability.toLabel');
  });

  it('closes the file pickers as soon as a file is chosen, or the modal stays open over the wizard', async () => {
    const fixture = await create();
    const wizard = fixture.componentInstance as unknown as {
      filePickerOpen: { set(value: boolean): void; (): boolean };
      importPickerOpen: { set(value: boolean): void; (): boolean };
      onResourceFilePicked(files: File[]): void;
      onTextImportPicked(files: File[]): void;
    };

    wizard.filePickerOpen.set(true);
    wizard.onResourceFilePicked([]);
    expect(wizard.filePickerOpen()).toBe(false);

    wizard.importPickerOpen.set(true);
    wizard.onTextImportPicked([]);
    expect(wizard.importPickerOpen()).toBe(false);
  });

  it('says why a one-letter title stops the content step, with the length the roadmap accepts', async () => {
    const fixture = await create();
    const state = fixture.componentInstance.state;
    state.patch({ kind: 'link', title: 'a', linkUrl: 'https://example.com/guia' });
    nextButton(fixture)?.triggerEventHandler('click', null);
    fixture.detectChanges();

    expect(state.step()).toBe(1);
    expect(el(fixture.debugElement).textContent).toContain('resourceWizard.errors.titleLength');
    expect(el(fixture.debugElement).textContent).not.toContain(
      'resourceWizard.errors.titleMissing',
    );
  });

  it('shows the refusal of the roadmap on the field it names, until that field changes', async () => {
    const fixture = await create();
    const wizard = fixture.componentInstance;
    wizard.state.patch({ kind: 'link', title: 'Guía', linkUrl: 'https://example.com/guia' });
    wizard.showServerError(1, {
      field: 'link',
      message: 'La dirección no es aceptada por el roadmap.',
    });
    fixture.detectChanges();

    expect(el(fixture.debugElement).textContent).toContain(
      'La dirección no es aceptada por el roadmap.',
    );
    wizard.state.patch({ linkUrl: 'https://example.com/otra' });
    fixture.detectChanges();
    expect(el(fixture.debugElement).textContent).not.toContain(
      'La dirección no es aceptada por el roadmap.',
    );
  });

  it('renders the prerequisite picker under the chosen row on step 3, lets the teacher pick an earlier resource, and supports bulk apply', async () => {
    const fixture = await create();
    const wizard = fixture.componentInstance;
    wizard.batch.add();
    const [first, second] = wizard.batch.items();
    first.state.pickKind('link');
    first.state.patch({ title: 'Primero', linkUrl: 'https://example.com/1' });
    second.state.pickKind('link');
    second.state.patch({ title: 'Segundo', linkUrl: 'https://example.com/2' });
    fixture.componentRef.setInput('requirementGroups', [
      {
        id: 'u1',
        unit: 'Unidad 1',
        options: [{ id: 'n1', title: 'Lectura previa', disabledReason: null }],
      },
      {
        id: 'u3',
        unit: 'Unidad 3',
        options: [{ id: 'n3', title: 'Desafío futuro', disabledReason: 'Más adelante' }],
      },
    ]);
    wizard.batch.goTo(2);
    wizard.batch.goTo(3);
    fixture.detectChanges();

    const rows = fixture.debugElement.queryAll(By.css('.resource-settings-row'));
    expect(rows).toHaveLength(2);
    const pickButton = rows[0]
      .queryAll(By.css('.inline-options generic-button button'))
      .find(btn => el(btn).textContent.trim() === 'resourceWizard.requirements.pick');
    expect(pickButton).toBeDefined();
    el(pickButton!).click();
    fixture.detectChanges();

    const settingsList = el(fixture.debugElement.query(By.css('.resource-settings-list')));
    const picker = fixture.debugElement.query(By.css('.picker'));
    expect(picker).not.toBeNull();
    expect(el(rows[0]).nextElementSibling).toBe(el(picker));
    expect(settingsList.contains(el(picker))).toBe(true);

    const checkboxes = picker.queryAll(By.css('.picklist generic-checkbox input[type="checkbox"]'));
    expect(checkboxes).toHaveLength(2);
    expect((el(checkboxes[0]) as HTMLInputElement).disabled).toBe(false);
    expect((el(checkboxes[1]) as HTMLInputElement).disabled).toBe(true);

    el(checkboxes[0]).click();
    fixture.detectChanges();

    expect(first.state.requirement()).toEqual({ kind: 'pick', picked: ['n1'] });
    expect(second.state.requirement()).toEqual({ kind: 'order', picked: [] });

    pickBulkScope(fixture, 'resourceWizard.bulk.all');
    applyButton(fixture).click();
    fixture.detectChanges();

    expect(second.state.requirement()).toEqual({ kind: 'pick', picked: ['n1'] });
  });

  describe('bulk apply scope', () => {
    /** Three link resources on the given step; the first one is in the editor. */
    async function batchOnStep(step: 2 | 3): Promise<ComponentFixture<ResourceWizardComponent>> {
      const fixture = await create();
      const wizard = fixture.componentInstance;
      wizard.batch.add();
      wizard.batch.add();
      wizard.batch.items().forEach((entry, index) => {
        entry.state.pickKind('link');
        entry.state.patch({
          title: `Recurso ${index + 1}`,
          linkUrl: `https://example.com/${index}`,
        });
      });
      wizard.batch.select(wizard.batch.items()[0].id);
      wizard.batch.goTo(2);
      if (step === 3) wizard.batch.goTo(3);
      fixture.detectChanges();
      return fixture;
    }

    function rowCheckboxes(fixture: ComponentFixture<ResourceWizardComponent>): HTMLInputElement[] {
      return fixture.debugElement
        .queryAll(By.css('.resource-settings-row generic-checkbox input[type="checkbox"]'))
        .map(input => el(input) as HTMLInputElement);
    }

    function check(fixture: ComponentFixture<ResourceWizardComponent>, index: number): void {
      rowCheckboxes(fixture)[index].click();
      fixture.detectChanges();
    }

    it('applies the availability only to the checked resources', async () => {
      const fixture = await batchOnStep(2);
      const [first, second, third] = fixture.componentInstance.batch.items();
      first.state.setAvailability({ kind: 'from', from: '2026-12-01' });
      check(fixture, 1);

      applyButton(fixture).click();
      fixture.detectChanges();

      expect(second.state.availability()).toEqual(first.state.availability());
      expect(third.state.availability().kind).toBe('always');
    });

    it('applies the requirement only to the checked resources', async () => {
      const fixture = await batchOnStep(3);
      const [first, second, third] = fixture.componentInstance.batch.items();
      first.state.setRequirementKind('none');
      check(fixture, 2);

      applyButton(fixture).click();
      fixture.detectChanges();

      expect(third.state.requirement().kind).toBe('none');
      expect(second.state.requirement().kind).toBe('order');
    });

    it('keeps the manual selection after switching to «Todos» and back', async () => {
      const fixture = await batchOnStep(2);
      const [first, second, third] = fixture.componentInstance.batch.items();
      check(fixture, 1);

      pickBulkScope(fixture, 'resourceWizard.bulk.all');
      expect(rowCheckboxes(fixture).every(input => input.checked)).toBe(true);
      pickBulkScope(fixture, 'resourceWizard.bulk.selected');

      expect(rowCheckboxes(fixture).map(input => input.checked)).toEqual([false, true, false]);
      first.state.setAvailability({ kind: 'from', from: '2026-12-01' });
      applyButton(fixture).click();
      fixture.detectChanges();
      expect(second.state.availability().kind).toBe('from');
      expect(third.state.availability().kind).toBe('always');
    });

    it('locks the checkboxes in «Todos» so they cannot shrink a scope that reaches every resource', async () => {
      const fixture = await batchOnStep(2);
      const [first, second, third] = fixture.componentInstance.batch.items();
      pickBulkScope(fixture, 'resourceWizard.bulk.all');

      expect(rowCheckboxes(fixture).every(input => input.disabled)).toBe(true);
      first.state.setAvailability({ kind: 'from', from: '2026-12-01' });
      applyButton(fixture).click();
      fixture.detectChanges();

      expect(second.state.availability().kind).toBe('from');
      expect(third.state.availability().kind).toBe('from');
    });

    it('leaves a removed resource out of the scope', async () => {
      const fixture = await batchOnStep(2);
      const wizard = fixture.componentInstance;
      const [first, second, third] = wizard.batch.items();
      check(fixture, 1);
      check(fixture, 2);
      wizard.batch.remove(third.id);
      fixture.detectChanges();

      first.state.setAvailability({ kind: 'from', from: '2026-12-01' });
      applyButton(fixture).click();
      fixture.detectChanges();

      expect(second.state.availability().kind).toBe('from');
      expect(statusText(fixture)).toBe('resourceWizard.bulk.applied');
    });

    function newRowsText(fixture: ComponentFixture<ResourceWizardComponent>): string[] {
      return fixture.debugElement
        .queryAll(By.css('.result .row.mine .row-meta'))
        .map(meta => el(meta).textContent.trim());
    }

    it('shows in the panel the availability of each resource, not the one in the editor', async () => {
      const fixture = await batchOnStep(2);
      const [first] = fixture.componentInstance.batch.items();
      first.state.setAvailability({ kind: 'from' });
      fixture.detectChanges();

      const [firstRow, secondRow, thirdRow] = newRowsText(fixture);
      expect(firstRow).toContain('resourceWizard.availability.noDate');
      expect(secondRow).toContain('roadmapNodes.availability.always');
      expect(thirdRow).toContain('roadmapNodes.availability.always');
    });

    it('changes the panel of the checked resources only once the settings are applied', async () => {
      const fixture = await batchOnStep(2);
      const [first] = fixture.componentInstance.batch.items();
      check(fixture, 1);
      first.state.setAvailability({ kind: 'from', from: '2026-12-01' });
      fixture.detectChanges();
      expect(newRowsText(fixture)[1]).toContain('roadmapNodes.availability.always');

      applyButton(fixture).click();
      fixture.detectChanges();

      const [firstRow, secondRow, thirdRow] = newRowsText(fixture);
      expect(firstRow).toContain('roadmapNodes.availability.from');
      expect(secondRow).toContain('roadmapNodes.availability.from');
      expect(thirdRow).toContain('roadmapNodes.availability.always');
    });

    it('shows in the panel the requirement of each resource, not the one in the editor', async () => {
      const fixture = await batchOnStep(3);
      const [first] = fixture.componentInstance.batch.items();
      first.state.setRequirementKind('none');
      fixture.detectChanges();

      const [firstRow, secondRow] = newRowsText(fixture);
      expect(firstRow).toContain('roadmapNodes.requirement.none');
      expect(secondRow).toContain('roadmapNodes.requirement.after');
    });

    function pickRowOption(
      fixture: ComponentFixture<ResourceWizardComponent>,
      row: number,
      label: string,
    ): void {
      const option = fixture.debugElement
        .queryAll(By.css('.resource-settings-row'))
        [row].queryAll(By.css('.inline-options generic-button button'))
        .find(btn => el(btn).textContent.trim() === label);
      el(option!).click();
      fixture.detectChanges();
    }

    it('moves only the row whose option is picked, even when other rows are checked', async () => {
      const fixture = await batchOnStep(2);
      const wizard = fixture.componentInstance;
      const [first, second, third] = wizard.batch.items();
      check(fixture, 1);
      check(fixture, 2);

      pickRowOption(fixture, 2, 'resourceWizard.availability.from');

      expect(third.state.availability().kind).toBe('from');
      expect(second.state.availability().kind).toBe('always');
      expect(first.state.availability().kind).toBe('always');
      expect(wizard.batch.active().id).toBe(third.id);
      // The panel keeps the other checked resource as it was: no «Desde» without a date.
      expect(newRowsText(fixture)[1]).toContain('roadmapNodes.availability.always');
    });

    it('moves only that row in «Todos» too, until the settings are applied', async () => {
      const fixture = await batchOnStep(2);
      const [first, second, third] = fixture.componentInstance.batch.items();
      pickBulkScope(fixture, 'resourceWizard.bulk.all');

      pickRowOption(fixture, 0, 'resourceWizard.availability.from');
      first.state.setAvailability({ from: '2026-12-01' });
      fixture.detectChanges();
      expect(second.state.availability().kind).toBe('always');

      applyButton(fixture).click();
      fixture.detectChanges();

      expect(second.state.availability()).toEqual(first.state.availability());
      expect(third.state.availability()).toEqual(first.state.availability());
    });

    it('moves only the row whose requirement is picked, even when other rows are checked', async () => {
      const fixture = await batchOnStep(3);
      const [first, second, third] = fixture.componentInstance.batch.items();
      check(fixture, 0);
      check(fixture, 2);

      pickRowOption(fixture, 0, 'resourceWizard.requirements.none');

      expect(first.state.requirement().kind).toBe('none');
      expect(third.state.requirement().kind).toBe('order');
      expect(second.state.requirement().kind).toBe('order');
    });

    it('names the resource the settings are copied from and announces the result', async () => {
      const fixture = await batchOnStep(2);
      const hint = el(fixture.debugElement.query(By.css('.bulk-apply .hint')));
      expect(hint.textContent.trim()).toBe('resourceWizard.bulk.source');
      expect(applyButton(fixture).disabled).toBe(true);
      expect(statusText(fixture)).toBe('');

      check(fixture, 1);
      applyButton(fixture).click();
      fixture.detectChanges();

      expect(statusText(fixture)).toBe('resourceWizard.bulk.applied');
      check(fixture, 2);
      expect(statusText(fixture)).toBe('');
    });
  });
});

/** Picks «Todos» or «Seleccionados» in the bulk scope control by its label. */
function pickBulkScope(fixture: ComponentFixture<ResourceWizardComponent>, label: string): void {
  const button = fixture.debugElement
    .queryAll(By.css('.bulk-toolbar generic-segmented button'))
    .find(item => el(item).textContent.trim() === label);
  el(button!).click();
  fixture.detectChanges();
}

/** The native apply button of the step on screen. */
function applyButton(fixture: ComponentFixture<ResourceWizardComponent>): HTMLButtonElement {
  return el(
    fixture.debugElement.query(By.css('.bulk-apply generic-button button')),
  ) as HTMLButtonElement;
}

/** Text of the live region that announces the last bulk action. */
function statusText(fixture: ComponentFixture<ResourceWizardComponent>): string {
  return el(fixture.debugElement.query(By.css('.bulk-applied'))).textContent.trim();
}
