import { ComponentFixture, TestBed } from '@angular/core/testing';
import { signal } from '@angular/core';

import { Subject, of, throwError } from 'rxjs';
import { vi } from 'vitest';

import { provideRouter } from '@angular/router';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { ToastService } from '../../../../../core/services/toast.service';

import { GradingPlanDocument, GradingPlanItem } from '../../data-access/grading-plan.models';
import { fakeResource } from '../../../../admin/slices/09-llm-providers/data-access/fake-resource.testing';
import { FunctionModelsService } from '../../../../admin/slices/10-llm-models/data-access/function-models.service';
import { GradingPlanService } from '../../data-access/grading-plan.service';
import { GradingPlanTemplate } from '../../data-access/grading-plan-templates.models';
import {
  GradingPlanTemplateError,
  GradingPlanTemplatesService,
} from '../../data-access/grading-plan-templates.service';
import { TemplateSaveFailure } from '../../data-access/grading-plan-templates.store';
import { provideFakeLanguageCatalog } from '../../data-access/language-catalog-testing';
import { GradingPlanTabComponent } from './grading-plan-tab.component';

describe('GradingPlanTabComponent professor templates', () => {
  const item = (itemId: string, weight: number): GradingPlanItem => ({
    itemId,
    source: 'DETERMINISTIC',
    refType: 'DIMENSION',
    refId: itemId.toUpperCase(),
    weight,
    priority: 1,
    minimum: null,
    configuration: { label: '', description: '', params: {} },
  });
  const documentOf = (items: GradingPlanItem[], threshold = 60): GradingPlanDocument => ({
    schemaVersion: 1,
    language: 'JAVA',
    passingThreshold: threshold,
    items,
    instructionSections: [{ sectionId: 'tone', title: 'Tone', content: 'Be kind' }],
  });
  const templateDoc = documentOf([item('correctness', 60), item('style', 40)], 75);
  const template = (templateId: string, name: string, language = 'JAVA'): GradingPlanTemplate => ({
    templateId,
    name,
    language,
    document: { ...templateDoc, language },
    createdAt: '2026-01-01',
    updatedAt: '2026-01-01',
  });

  const resource = (initial?: unknown) => {
    const current = signal(initial);
    return {
      hasValue: vi.fn(() => current() !== undefined),
      value: vi.fn(() => current()),
      error: vi.fn((): unknown => undefined),
      isLoading: vi.fn(() => false),
      reload: vi.fn(),
      set: vi.fn((value: unknown) => current.set(value)),
    };
  };
  const toast = { success: vi.fn(), warning: vi.fn(), error: vi.fn() };
  const empty = { candidate: null, active: null, pendingPromptItemIds: [] };

  let list: ReturnType<typeof resource>;
  const listSpy = vi.fn((_enabled: () => boolean) => list);
  let api: Record<'create' | 'replace' | 'remove', ReturnType<typeof vi.fn>>;
  let fixture: ComponentFixture<GradingPlanTabComponent>;
  const tab = (): GradingPlanTabComponent => fixture.componentInstance;
  /** The templates the start dialog offers, as their starting-point keys. */
  const optionValues = (): string[] =>
    tab()
      .templates.templates()
      .map(entry => 'template:' + entry.templateId);

  const render = (initial: GradingPlanTemplate[] | 'unread' = []): void => {
    list = resource(initial === 'unread' ? undefined : initial);
    TestBed.resetTestingModule();
    TestBed.configureTestingModule({
      providers: [
        {
          provide: FunctionModelsService,
          useValue: { personalKeysResource: () => fakeResource([]) },
        },
        {
          provide: GradingPlanService,
          useValue: {
            state: () => resource(empty),
            catalog: () => resource(undefined),
            presets: () => resource(undefined),
            save: vi.fn(() => of(empty)),
          },
        },
        provideRouter([]),
        { provide: GradingPlanTemplatesService, useValue: { list: listSpy, ...api } },
        provideFakeLanguageCatalog(),
        { provide: ToastService, useValue: toast },
        provideSpanishI18n(),
      ],
    });
    fixture = TestBed.createComponent(GradingPlanTabComponent);
    fixture.componentRef.setInput('challengeId', 'challenge-1');
    fixture.detectChanges();
  };

  beforeEach(() => {
    Object.values(toast).forEach(spy => spy.mockReset());
    listSpy.mockClear();
    api = { create: vi.fn(), replace: vi.fn(), remove: vi.fn() };
  });

  describe('the starting point', () => {
    it('offers no templates while the professor has none', () => {
      render([]);
      expect(optionValues()).toEqual([]);
      expect(tab().templateManageDisabled()).toBe(true);
    });

    it('offers the templates of the challenge language only, sorted by name', () => {
      render([
        template('t-2', 'Zeta'),
        template('t-1', 'Alpha'),
        template('t-3', 'Python one', 'PYTHON'),
      ]);

      expect(
        tab()
          .templates.templates()
          .map(entry => entry.name),
      ).toEqual(['Alpha', 'Zeta']);
      expect(optionValues()).not.toContain('template:t-3');
      expect(tab().templateManageDisabled()).toBe(false);
    });

    it('loads the whole document into the draft only, like a built-in level', () => {
      render([template('t-1', 'Alpha')]);
      tab().choosePreset('template:t-1');

      expect(
        tab()
          .draft()
          ?.items.map(entry => entry.itemId),
      ).toEqual(['correctness', 'style']);
      expect(tab().draft()?.passingThreshold).toBe(75);
      expect(tab().draft()?.instructionSections.length).toBe(1);
      expect(tab().presetKey()).toBe('template:t-1');
      expect(tab().isDirty()).toBe(true);
      expect(api.create).not.toHaveBeenCalled();
    });

    it('falls back to Personalizada for a template that is gone, and an edit leaves the template', () => {
      render([template('t-1', 'Alpha')]);
      tab().choosePreset('template:nope');
      expect(tab().presetKey()).toBe('custom');

      tab().choosePreset('template:t-1');
      tab().setThreshold(80);
      expect(tab().presetKey()).toBe('custom');
    });
  });

  describe('saving the plan as a template', () => {
    it('is not offered while the editor knows of problems', () => {
      render();
      tab().setThreshold(Number.NaN);
      fixture.detectChanges();
      expect(tab().templateSaveDisabled()).toBe(true);
      tab().openTemplateDialog();
      expect(tab().templateDialogOpen()).toBe(false);
      expect((fixture.nativeElement as HTMLElement).textContent).toContain(
        'Corregí los problemas del plan',
      );
    });

    it('works before the plan itself is saved, then adds and selects the new option', () => {
      api.create.mockReturnValue(of(template('t-9', 'Mine')));
      render();
      tab().openTemplateDialog();
      expect(tab().templateDialogOpen()).toBe(true);

      tab().saveTemplate('Mine');

      expect(api.create).toHaveBeenCalledWith('Mine', tab().draft());
      expect(optionValues()).toContain('template:t-9');
      expect(tab().presetKey()).toBe('template:t-9');
      expect(tab().templateDialogOpen()).toBe(false);
      expect(toast.success).toHaveBeenCalledWith('Plantilla «Mine» guardada');
      // Saved as a template, not loaded from one: nothing was replaced.
      expect(tab().startNote()).toContain('Guardaste este plan como la plantilla «Mine»');
      expect(tab().startNote()).not.toContain('Cargaste');
      expect(tab().templates.saving()).toBe(false);
    });

    it('replaces the template with that name, ignoring case', () => {
      api.replace.mockReturnValue(of(template('t-1', 'alpha')));
      render([template('t-1', 'Alpha')]);
      tab().templateName.set('  ALPHA ');
      expect(tab().overwritingTemplate()).toBe(true);

      tab().saveTemplate('ALPHA');

      expect(api.replace).toHaveBeenCalledWith('t-1', 'ALPHA', tab().draft());
      expect(api.create).not.toHaveBeenCalled();
      expect(tab().templates.templates().length).toBe(1);
    });

    it('offers the name of the selected template to update it', () => {
      render([template('t-1', 'Alpha')]);
      tab().choosePreset('template:t-1');
      tab().openTemplateDialog();
      expect(tab().templateName()).toBe('Alpha');
      expect(tab().overwritingTemplate()).toBe(true);
    });

    it('ignores a second click while the request runs and frees the flag on success', () => {
      const reply = new Subject<GradingPlanTemplate>();
      api.create.mockReturnValue(reply);
      render();
      tab().saveTemplate('Mine');
      tab().saveTemplate('Mine');
      expect(api.create).toHaveBeenCalledTimes(1);
      expect(tab().templates.saving()).toBe(true);
      tab().closeTemplateDialog();
      tab().openTemplateDialog();
      expect(tab().templateSaveDisabled()).toBe(true);

      reply.next(template('t-9', 'Mine'));
      reply.complete();
      expect(tab().templates.saving()).toBe(false);
    });

    const failures: [number, TemplateSaveFailure][] = [
      [400, 'rubricAuthoring.gradingPlan.templates.errors.rejected'],
      [404, 'rubricAuthoring.gradingPlan.templates.errors.notFound'],
      [422, 'rubricAuthoring.gradingPlan.templates.errors.unsupportedLanguage'],
      [500, 'rubricAuthoring.gradingPlan.templates.errors.unexpected'],
    ];
    for (const [status, key] of failures) {
      it('keeps the dialog open with its own text for a ' + status, () => {
        api.create.mockReturnValue(
          throwError(() => new GradingPlanTemplateError(status, 'backend detail never shown')),
        );
        render();
        tab().openTemplateDialog();
        tab().saveTemplate('Mine');

        expect(tab().templates.saveFailure()).toBe(key);
        expect(tab().templates.saving()).toBe(false);
        expect(tab().templateDialogOpen()).toBe(true);
        expect((fixture.nativeElement as HTMLElement).textContent).not.toContain(
          'backend detail never shown',
        );

        api.create.mockReturnValue(of(template('t-9', 'Mine')));
        tab().saveTemplate('Mine');
        expect(tab().templates.saveFailure()).toBeNull();
        expect(tab().templateDialogOpen()).toBe(false);
      });
    }

    it('forgets a template that vanished while replacing it, so the next try creates it', () => {
      api.replace.mockReturnValue(throwError(() => new GradingPlanTemplateError(404, 'gone')));
      render([template('t-1', 'Alpha')]);
      tab().saveTemplate('Alpha');
      expect(tab().templates.templates()).toEqual([]);

      api.create.mockReturnValue(of(template('t-2', 'Alpha')));
      tab().saveTemplate('Alpha');
      expect(api.create).toHaveBeenCalled();
    });

    it('stops listening when the tab is destroyed during the request', () => {
      const reply = new Subject<GradingPlanTemplate>();
      api.create.mockReturnValue(reply);
      render();
      tab().saveTemplate('Mine');
      expect(reply.observed).toBe(true);

      fixture.destroy();
      expect(reply.observed).toBe(false);
    });
  });

  describe('deleting a template', () => {
    it('asks first and does nothing until it is confirmed', () => {
      render([template('t-1', 'Alpha')]);
      tab().askDeleteTemplate(tab().templates.templates()[0]);
      fixture.detectChanges();

      expect(tab().deleteTarget()?.name).toBe('Alpha');
      expect(api.remove).not.toHaveBeenCalled();

      tab().cancelDeleteTemplate();
      expect(tab().deleteTarget()).toBeNull();
      expect(api.remove).not.toHaveBeenCalled();
    });

    it('deletes once, keeps the draft and drops the starting point that pointed at it', () => {
      const reply = new Subject<void>();
      api.remove.mockReturnValue(reply);
      render([template('t-1', 'Alpha'), template('t-2', 'Beta')]);
      tab().choosePreset('template:t-1');
      const draft = tab().draft();

      tab().askDeleteTemplate(tab().templates.templates()[0]);
      tab().confirmDeleteTemplate();
      tab().confirmDeleteTemplate();
      expect(api.remove).toHaveBeenCalledTimes(1);
      expect(tab().templates.removingId()).toBe('t-1');
      tab().askDeleteTemplate(tab().templates.templates()[1]);
      expect(tab().deleteTarget()?.templateId).toBe('t-1');

      reply.next();
      reply.complete();

      expect(tab().templates.removingId()).toBeNull();
      expect(tab().deleteTarget()).toBeNull();
      expect(optionValues()).not.toContain('template:t-1');
      expect(optionValues()).toContain('template:t-2');
      expect(tab().draft()).toBe(draft);
      expect(tab().presetKey()).toBe('custom');
      expect(toast.success).toHaveBeenCalledWith('Plantilla «Alpha» eliminada');
    });

    it('says so and drops a template that was already gone', () => {
      api.remove.mockReturnValue(throwError(() => new GradingPlanTemplateError(404, 'x')));
      render([template('t-1', 'Alpha')]);
      tab().askDeleteTemplate(tab().templates.templates()[0]);
      tab().confirmDeleteTemplate();

      expect(tab().templates.templates()).toEqual([]);
      expect(tab().templates.removingId()).toBeNull();
      expect(toast.error).toHaveBeenCalledWith(
        'Esa plantilla ya no existe. La sacamos de tu lista.',
      );
    });

    it('keeps the template and frees the flag when the delete fails', () => {
      api.remove.mockReturnValue(throwError(() => new GradingPlanTemplateError(500, 'x')));
      render([template('t-1', 'Alpha')]);
      tab().askDeleteTemplate(tab().templates.templates()[0]);
      tab().confirmDeleteTemplate();

      expect(tab().templates.templates().length).toBe(1);
      expect(tab().templates.removingId()).toBeNull();
      expect(tab().deleteTarget()).toBeNull();
      expect(toast.error).toHaveBeenCalledWith(
        'No pudimos eliminar la plantilla. Probá de nuevo en unos segundos.',
      );
    });

    it('stops listening when the tab is destroyed during the delete', () => {
      const reply = new Subject<void>();
      api.remove.mockReturnValue(reply);
      render([template('t-1', 'Alpha')]);
      tab().askDeleteTemplate(tab().templates.templates()[0]);
      tab().confirmDeleteTemplate();
      expect(reply.observed).toBe(true);

      fixture.destroy();
      expect(reply.observed).toBe(false);
    });
  });

  describe('a list that is not loaded', () => {
    it('reads the list again after a save instead of writing into it', () => {
      api.create.mockReturnValue(of(template('t-9', 'Mine')));
      render('unread');
      tab().saveTemplate('Mine');

      expect(list.set).not.toHaveBeenCalled();
      expect(list.reload).toHaveBeenCalledTimes(1);
      expect(tab().templates.saving()).toBe(false);
    });

    it('reads the list again after a delete', () => {
      api.remove.mockReturnValue(of(undefined));
      render('unread');
      tab().askDeleteTemplate(template('t-1', 'Alpha'));
      tab().confirmDeleteTemplate();

      expect(list.set).not.toHaveBeenCalled();
      expect(list.reload).toHaveBeenCalledTimes(1);
    });

    it('reads the list again after a 400 (stale list, or a name used in another language)', () => {
      api.create.mockReturnValue(throwError(() => new GradingPlanTemplateError(400, 'x')));
      render([template('t-1', 'Alpha')]);
      tab().saveTemplate('Taken elsewhere');

      expect(list.reload).toHaveBeenCalledTimes(1);
      expect(tab().templates.saveFailure()).toBe(
        'rubricAuthoring.gradingPlan.templates.errors.rejected',
      );
    });

    it('does not reload on a 422 and says the language holds no templates', () => {
      api.create.mockReturnValue(throwError(() => new GradingPlanTemplateError(422, 'x')));
      render();
      tab().saveTemplate('Mine');
      expect(list.reload).not.toHaveBeenCalled();
      expect(tab().templates.saveFailure()).toBe(
        'rubricAuthoring.gradingPlan.templates.errors.unsupportedLanguage',
      );
    });
  });

  describe('what the professor is told', () => {
    it('says what a loaded template replaced, and offers its name after an edit', () => {
      render([template('t-1', 'Alpha')]);
      tab().choosePreset('template:t-1');
      fixture.detectChanges();
      const text = (): string | null => (fixture.nativeElement as HTMLElement).textContent;
      expect(text()).toContain(
        'Cargaste la plantilla «Alpha»: reemplazó las evaluaciones, la nota para aprobar y las instrucciones',
      );

      tab().setThreshold(80);
      fixture.detectChanges();
      expect(tab().presetKey()).toBe('custom');
      expect(text()).not.toContain('Cargaste la plantilla');
      tab().openTemplateDialog();
      expect(tab().templateName()).toBe('Alpha');
    });

    it('forgets the applied template when the draft is discarded', () => {
      render([template('t-1', 'Alpha')]);
      tab().choosePreset('template:t-1');
      tab().discardChanges();
      tab().openTemplateDialog();
      expect(tab().templateName()).toBe('');
    });
  });

  describe('through the DOM', () => {
    const root = (): HTMLElement => fixture.nativeElement as HTMLElement;
    const click = (label: string, scope: ParentNode = document): void => {
      const found = [...scope.querySelectorAll<HTMLButtonElement>('button')].find(candidate =>
        candidate.textContent?.includes(label),
      );
      if (!found) throw new Error(`no button "${label}"`);
      found.click();
      fixture.detectChanges();
    };
    /** The "Administrar mis plantillas" button, next to the save button in the action row. */
    const manageButton = (): HTMLButtonElement => {
      const found = [
        ...root().querySelectorAll<HTMLButtonElement>('.template-actions button'),
      ].find(candidate => candidate.textContent?.trim() === 'Administrar mis plantillas');
      if (!found) throw new Error('no manage-templates button');
      return found;
    };
    /** The visible "Guardar como plantilla" button, in the action row of the main column. */
    const summarySaveButton = (): HTMLButtonElement => {
      const found = [
        ...root().querySelectorAll<HTMLButtonElement>('.template-actions button'),
      ].find(candidate => candidate.textContent?.trim() === 'Guardar como plantilla');
      if (!found) throw new Error('no save-as-template button');
      return found;
    };
    const saveFromSummary = (): void => {
      summarySaveButton().click();
      fixture.detectChanges();
    };
    /** The templates the start dialog lists, by name. */
    const startNames = (): string[] =>
      [
        ...document.querySelectorAll<HTMLElement>(
          'app-grading-plan-template-dialog .template-row .template-name',
        ),
      ].map(entry => entry.textContent?.trim() ?? '');
    const typeName = (value: string): void => {
      const input = document.querySelector<HTMLInputElement>(
        'app-grading-plan-template-dialog input',
      );
      if (!input) throw new Error('no name field');
      input.value = value;
      input.dispatchEvent(new Event('input', { bubbles: true }));
      fixture.detectChanges();
    };
    const attach = (): void => {
      document.body.appendChild(root());
      fixture.detectChanges();
    };

    afterEach(() => root().remove());

    it('puts "Administrar mis plantillas" right after the save button and leaves no kebab menu', () => {
      render([template('t-1', 'Alpha')]);
      attach();

      const save = summarySaveButton();
      const manage = manageButton();
      expect(manage.disabled).toBe(false);
      const buttons = [...root().querySelectorAll<HTMLButtonElement>('.template-actions button')];
      expect(buttons.indexOf(manage)).toBe(buttons.indexOf(save) + 1);
      expect(root().querySelector('app-grading-plan-summary generic-dropdown')).toBeNull();
    });

    it('opens the manage dialog from its button and gives the focus back to it', () => {
      render([template('t-1', 'Alpha')]);
      attach();

      const manage = manageButton();
      manage.focus();
      manage.click();
      fixture.detectChanges();
      expect(tab().templateDialogOpen()).toBe(true);
      expect(tab().templateDialogMode()).toBe('manage');

      tab().closeTemplateDialog();
      fixture.detectChanges();
      expect(tab().templateDialogOpen()).toBe(false);
      expect(document.activeElement).toBe(manage);
    });

    it('disables the manage button while there are no templates', () => {
      render([]);
      attach();
      expect(manageButton().disabled).toBe(true);
    });

    it('puts the action row in the main column, right after the start-point card and before the system group', () => {
      render([template('t-1', 'Alpha')]);
      tab().choosePreset('template:t-1');
      fixture.detectChanges();
      attach();

      const row = root().querySelector('.template-actions')!;
      const main = root().querySelector('.plan-main')!;
      const start = root().querySelector('.start')!;
      const group = root().querySelector('.group')!;
      const summary = root().querySelector('app-grading-plan-summary')!;
      expect(start.textContent).toContain('Cargaste la plantilla');
      expect(main.contains(row)).toBe(true);
      expect(root().querySelector('.plan-side')?.contains(row)).toBe(false);
      expect(row.contains(summary)).toBe(false);
      expect(start.nextElementSibling).toBe(row);
      expect(row.nextElementSibling).toBe(group);
      expect(root().querySelector('.plan-side .template-action')).toBeNull();
      expect(root().querySelector('.plan-side')?.firstElementChild).toBe(summary);
    });

    it('keeps the action row on the first-run screen, where there is no start-point card', () => {
      render([]);
      attach();
      expect(root().querySelector('app-grading-plan-first-run')).not.toBeNull();
      expect(root().querySelector('.start')).toBeNull();
      expect(root().querySelector('.plan-main .template-actions')).not.toBeNull();
      expect(summarySaveButton().disabled).toBe(false);
    });

    it('opens the save dialog from the visible button and gives the focus back to it', () => {
      render([]);
      attach();

      const button = summarySaveButton();
      expect(button.disabled).toBe(false);
      button.focus();
      button.click();
      fixture.detectChanges();
      expect(tab().templateDialogOpen()).toBe(true);
      expect(tab().templateDialogMode()).toBe('save');

      tab().closeTemplateDialog();
      fixture.detectChanges();
      expect(tab().templateDialogOpen()).toBe(false);
      expect(document.activeElement).toBe(button);
    });

    it('disables the button and explains why while the plan has problems', () => {
      render([]);
      attach();
      tab().setThreshold(Number.NaN);
      fixture.detectChanges();

      const button = summarySaveButton();
      expect(button.disabled).toBe(true);
      const reason = root().querySelector('#grading-plan-template-reason');
      expect(reason?.textContent).toContain('Corregí los problemas del plan');
      expect(button.getAttribute('aria-describedby')).toBe('grading-plan-template-reason');
    });

    it('reads the whole list but offers only the language of the challenge to start from', () => {
      render([template('t-1', 'Alpha'), template('t-3', 'Taken', 'PYTHON')]);
      attach();

      expect(listSpy.mock.calls[0].length).toBe(1);
      expect(listSpy.mock.calls[0][0]()).toBe(true);
      expect(tab().templates.allTemplates().length).toBe(2);
      click('Usar una de mis plantillas', root());
      expect(startNames()).toEqual(['Alpha']);
    });

    it('does not offer to replace a name used in another language: inline error, nothing sent', () => {
      api.create.mockReturnValue(of(template('t-9', 'Fresh')));
      render([template('t-1', 'Alpha'), template('t-3', 'Taken', 'PYTHON')]);
      attach();

      saveFromSummary();
      const field = document.querySelector<HTMLInputElement>(
        'app-grading-plan-template-dialog input',
      );
      // The professor types in the field, so that is where the focus is.
      field?.focus();
      typeName('  tAKEN ');

      const dialog = document.querySelector<HTMLElement>('app-grading-plan-template-dialog');
      expect(dialog?.textContent).toContain(
        'Ya tenés una plantilla con ese nombre en PYTHON. Elegí otro nombre.',
      );
      expect(dialog?.textContent).not.toContain('Reemplazar plantilla');
      expect(field?.getAttribute('aria-invalid')).toBe('true');
      const send = [...(dialog?.querySelectorAll('button') ?? [])].find(button =>
        button.textContent?.includes('Guardar plantilla'),
      );
      expect(send?.disabled).toBe(true);
      send?.click();
      tab().saveTemplate('Taken');
      expect(api.create).not.toHaveBeenCalled();
      expect(api.replace).not.toHaveBeenCalled();
      expect(tab().templateDialogOpen()).toBe(true);
      expect(document.activeElement).toBe(field);

      typeName('Fresh');
      expect(dialog?.textContent).not.toContain('Ya tenés una plantilla con ese nombre en');
      expect(send?.disabled).toBe(false);
      click('Guardar plantilla');
      expect(api.create).toHaveBeenCalledWith('Fresh', tab().draft());
    });

    it('still replaces a template of the same language, ignoring case', () => {
      api.replace.mockReturnValue(of(template('t-1', 'alpha')));
      render([template('t-1', 'Alpha'), template('t-3', 'Taken', 'PYTHON')]);
      attach();

      saveFromSummary();
      typeName('ALPHA');
      expect(document.body.textContent).not.toContain('Ya tenés una plantilla con ese nombre en');
      click('Reemplazar plantilla');
      expect(api.replace).toHaveBeenCalledWith('t-1', 'ALPHA', tab().draft());
    });

    it('says the 50 templates are used up, counting every language, but still allows a replace', () => {
      const many = Array.from({ length: 50 }, (_, index) =>
        template('t-' + index, 'Name ' + index, index % 2 === 0 ? 'JAVA' : 'PYTHON'),
      );
      api.replace.mockReturnValue(of(template('t-0', 'name 0')));
      render(many);
      attach();

      saveFromSummary();
      typeName('A new one');
      const dialog = document.querySelector<HTMLElement>('app-grading-plan-template-dialog');
      expect(dialog?.textContent).toContain('Ya tenés 50 plantillas, el máximo.');
      const send = [...(dialog?.querySelectorAll('button') ?? [])].find(button =>
        button.textContent?.includes('Guardar plantilla'),
      );
      expect(send?.disabled).toBe(true);
      tab().saveTemplate('A new one');
      expect(api.create).not.toHaveBeenCalled();

      typeName('name 0');
      expect(dialog?.textContent).not.toContain('Ya tenés 50 plantillas');
      click('Reemplazar plantilla');
      expect(api.replace).toHaveBeenCalledWith('t-0', 'name 0', tab().draft());
    });

    it('picks a template from "Cambiar" and loads its document', () => {
      render([template('t-1', 'Alpha')]);
      attach();
      tab().startBlank();
      fixture.detectChanges();

      click('Cambiar', root());
      click('Mis plantillas');
      expect(startNames()).toEqual(['Alpha']);
      click('Usar', document.querySelector('app-grading-plan-template-dialog .template-row')!);

      expect(tab().presetKey()).toBe('template:t-1');
      expect(tab().draft()?.passingThreshold).toBe(75);
      expect(tab().templateDialogOpen()).toBe(false);
      expect(root().textContent).toContain('Punto de partida: Alpha');
    });

    it('asks inside the dialog before a template replaces edited evaluations', () => {
      render([template('t-1', 'Alpha')]);
      attach();
      tab().startBlank();
      tab().setThreshold(80);
      fixture.detectChanges();

      click('Cambiar', root());
      click('Mis plantillas');
      click('Usar', document.querySelector('app-grading-plan-template-dialog .template-row')!);
      expect(tab().presetKey()).toBe('custom');
      expect(document.querySelectorAll('[role="alertdialog"]').length).toBe(0);
      expect(document.body.textContent).toContain('¿Reemplazar las evaluaciones?');

      click('Reemplazar');
      expect(tab().presetKey()).toBe('template:t-1');
      expect(tab().templateDialogOpen()).toBe(false);
    });

    it('saves a new template: button, name, submit, and the new option shows', () => {
      api.create.mockReturnValue(of(template('t-9', 'Mine')));
      render([]);
      attach();

      saveFromSummary();
      expect(tab().templateDialogOpen()).toBe(true);
      typeName('Mine');
      click('Guardar plantilla');

      expect(api.create).toHaveBeenCalledWith('Mine', tab().draft());
      expect(optionValues()).toContain('template:t-9');
      expect(tab().presetKey()).toBe('template:t-9');
    });

    it('asks to replace a template with the same name and sends a PUT', () => {
      api.replace.mockReturnValue(of(template('t-1', 'alpha')));
      render([template('t-1', 'Alpha')]);
      attach();

      saveFromSummary();
      typeName('alpha');
      expect(document.body.textContent).toContain('Ya tenés una plantilla con ese nombre');
      click('Reemplazar plantilla');

      expect(api.replace).toHaveBeenCalledWith('t-1', 'alpha', tab().draft());
      expect(api.create).not.toHaveBeenCalled();
    });

    it('deletes from "Administrar mis plantillas" after an inline confirmation and keeps the focus in the list', async () => {
      api.remove.mockReturnValue(of(undefined));
      render([template('t-1', 'Alpha'), template('t-2', 'Beta')]);
      attach();

      manageButton().click();
      fixture.detectChanges();
      const dialog = document.querySelector<HTMLElement>('app-grading-plan-template-dialog');
      if (!dialog) throw new Error('no dialog');
      const row = dialog.querySelector<HTMLElement>('.template-row');
      if (!row) throw new Error('no row');
      click('Eliminar', row);
      expect(api.remove).not.toHaveBeenCalled();

      // The confirmation is part of the same dialog: no second overlay on top.
      expect(document.querySelector('[role="alertdialog"]')).toBeNull();
      expect(dialog.textContent).toContain('¿Eliminar la plantilla «Alpha»?');
      const confirm = dialog.querySelector<HTMLElement>('generic-callout');
      if (!confirm) throw new Error('no confirmation');
      click('Eliminar', confirm);
      await fixture.whenStable();
      fixture.detectChanges();
      await fixture.whenStable();

      expect(api.remove).toHaveBeenCalledWith('t-1');
      expect(optionValues()).not.toContain('template:t-1');
      expect(document.activeElement?.closest('.template-row')?.textContent).toContain('Beta');
    });
  });

  describe('the first run and the templates', () => {
    it('offers the templates from the first run even when the list failed, to retry it', () => {
      const failed = { ...resource(undefined), error: vi.fn((): unknown => new Error('down')) };
      listSpy.mockImplementationOnce(() => failed);
      render('unread');
      expect(tab().templates.loadFailed()).toBe(true);
      const button = [
        ...(fixture.nativeElement as HTMLElement).querySelectorAll<HTMLButtonElement>(
          'app-grading-plan-first-run button',
        ),
      ].find(candidate => candidate.textContent?.includes('Usar una de mis plantillas'));
      expect(button).toBeTruthy();
    });
  });
});
