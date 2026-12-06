import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';

import { Subject, of, throwError } from 'rxjs';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import { GenericConfirmModal } from '@2026-p4-fe/ui';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { ToastService } from '../../../../../core/services/toast.service';

import { EvaluationRubricResponse } from '../../data-access/rubric-authoring.models';
import { RubricDocument } from '../../data-access/rubric-document.models';
import { LibraryWriteError, RubricLibraryService } from '../../data-access/rubric-library.service';
import { RubricLibraryPanelComponent } from './rubric-library-panel.component';

describe('RubricLibraryPanelComponent', () => {
  const profile = (
    id: string,
    libraryName: string,
    language = 'JAVA',
  ): EvaluationRubricResponse => ({
    mode: 'custom',
    evaluationProfileId: id,
    profileName: `library-${id}`,
    profileVersion: 1,
    presetName: 'introductory',
    presetVersion: 1,
    language,
    correctnessThreshold: 60,
    weights: { correctness: 70, performance: 0, complexity: 20, style: 10 },
    styleChecks: ['NAMING', 'LONG_METHOD'],
    libraryName,
  });

  const document: RubricDocument = {
    schemaVersion: 1,
    language: 'JAVA',
    base: {
      presetName: 'introductory',
      presetVersion: 1,
      weights: { correctness: 60, performance: 0, complexity: 20, style: 20 },
      styleChecks: ['NAMING'],
    },
  };

  const APPLY_ALGORITHMS = 'Usar en este desafío: Algorithms';
  const DELETE_ALGORITHMS = 'Eliminar: Algorithms';

  const toast = { success: vi.fn(), warning: vi.fn(), error: vi.fn() };
  const profilesValue = signal<readonly EvaluationRubricResponse[] | undefined>(undefined);
  const profilesError = signal<unknown>(undefined);
  const currentValue = signal<EvaluationRubricResponse | undefined>(undefined);
  let service: {
    profiles: { hasValue: () => boolean; value: () => unknown; error: () => unknown };
    current: { hasValue: () => boolean; value: () => unknown };
    select: ReturnType<typeof vi.fn>;
    reload: ReturnType<typeof vi.fn>;
    save: ReturnType<typeof vi.fn>;
    apply: ReturnType<typeof vi.fn>;
    retire: ReturnType<typeof vi.fn>;
  };
  let fixture: ComponentFixture<RubricLibraryPanelComponent>;
  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const component = (): RubricLibraryPanelComponent => fixture.componentInstance;

  const render = (inputs: Record<string, unknown> = {}): void => {
    fixture = TestBed.createComponent(RubricLibraryPanelComponent);
    fixture.componentRef.setInput('challengeId', 'challenge-1');
    fixture.componentRef.setInput('language', 'JAVA');
    fixture.componentRef.setInput('candidate', document);
    for (const [name, value] of Object.entries(inputs)) {
      fixture.componentRef.setInput(name, value);
    }
    fixture.detectChanges();
  };

  const button = (label: string): HTMLButtonElement | null =>
    host().querySelector<HTMLButtonElement>(`button[aria-label="${label}"]`);
  const buttonByText = (text: string): HTMLButtonElement | undefined =>
    [...host().querySelectorAll<HTMLButtonElement>('button')].find(candidate =>
      candidate.textContent?.includes(text),
    );
  const type = (value: string): void => {
    const input = host().querySelector<HTMLInputElement>('input');
    if (!input) throw new Error('Expected the name field');
    input.value = value;
    input.dispatchEvent(new Event('input'));
    fixture.detectChanges();
  };
  const submit = (): void => {
    host()
      .querySelector('form')
      ?.dispatchEvent(new Event('submit', { cancelable: true }));
    fixture.detectChanges();
  };
  /** The element that holds the focus; the fixture above shadows the global `document`. */
  const activeElement = (): Element | null => globalThis.document.activeElement;
  const title = (): HTMLElement => host().querySelector<HTMLElement>('#rubric-library-title')!;
  /** The confirmation that precedes applying a profile (the second one; the first is delete). */
  const applyModal = (): GenericConfirmModal =>
    fixture.debugElement.queryAll(By.directive(GenericConfirmModal))[1]
      .componentInstance as GenericConfirmModal;
  /** Clicks "use in this challenge" and confirms it. */
  const applyConfirmed = (label: string = APPLY_ALGORITHMS): void => {
    button(label)?.click();
    fixture.detectChanges();
    applyModal().confirm();
  };

  beforeEach(() => {
    toast.success.mockClear();
    toast.warning.mockClear();
    toast.error.mockClear();
    profilesValue.set([
      profile('p-1', 'Algorithms'),
      profile('p-2', 'Data structures'),
      profile('p-3', 'Pointers', 'C'),
    ]);
    profilesError.set(undefined);
    currentValue.set(undefined);
    service = {
      profiles: {
        hasValue: (): boolean => profilesValue() !== undefined,
        value: (): unknown => profilesValue(),
        error: (): unknown => profilesError(),
      },
      current: {
        hasValue: (): boolean => currentValue() !== undefined,
        value: (): unknown => currentValue(),
      },
      select: vi.fn(),
      reload: vi.fn(),
      save: vi.fn(() => of(profile('p-9', 'Brand new'))),
      apply: vi.fn(() => of(profile('p-1', 'Algorithms'))),
      retire: vi.fn(() => of(undefined)),
    };
    TestBed.configureTestingModule({
      providers: [
        { provide: RubricLibraryService, useValue: service },
        { provide: ToastService, useValue: toast },
        provideSpanishI18n(),
      ],
    });
  });

  describe('list', () => {
    it('selects the challenge when mounted and clears it when destroyed', () => {
      render();

      expect(service.select).toHaveBeenCalledWith('challenge-1');

      fixture.destroy();

      expect(service.select.mock.calls.at(-1)).toEqual([undefined]);
    });

    it('lists only the profiles of the language of the challenge, with their weights', () => {
      render();

      const rows = [...host().querySelectorAll('generic-list-item')];
      expect(rows.length).toBe(2);
      expect(rows[0].textContent).toContain('Algorithms');
      expect(rows[1].textContent).toContain('Data structures');
      expect(host().textContent).toContain('Corrección 70%');
      expect(host().textContent).not.toContain('Pointers');
    });

    it('names the buttons starting with their visible label (WCAG 2.5.3)', () => {
      render();

      const apply = button(APPLY_ALGORITHMS);
      const remove = button(DELETE_ALGORITHMS);
      expect(apply?.textContent?.trim()).toBe('Usar en este desafío');
      expect(remove?.textContent?.trim()).toBe('Eliminar');
      expect(apply?.getAttribute('aria-label')?.startsWith(apply.textContent.trim())).toBe(true);
      expect(remove?.getAttribute('aria-label')?.startsWith(remove.textContent.trim())).toBe(true);
    });

    it('marks the profile that is the rubric in force and explains why it cannot be deleted', () => {
      currentValue.set(profile('p-2', 'Data structures'));

      render();

      const rows = host().querySelectorAll('generic-list-item');
      expect(rows[0].textContent).not.toContain('En uso en este desafío');
      expect(rows[1].textContent).toContain('En uso en este desafío');
      expect(button('Usar en este desafío: Data structures')?.disabled).toBe(true);
      const remove = button('Eliminar: Data structures');
      expect(remove?.disabled).toBe(true);
      const hintId = remove?.getAttribute('aria-describedby');
      expect(hintId).toBeTruthy();
      expect(host().querySelector(`#${hintId}`)?.textContent).toContain('Está en uso');
      expect(button(DELETE_ALGORITHMS)?.disabled).toBe(false);
    });

    it('says so, without pointing anywhere, when there are no profiles for the language', () => {
      profilesValue.set([profile('p-3', 'Pointers', 'C')]);

      render();

      expect(host().querySelector('.profiles')).toBeNull();
      expect(host().textContent).toContain('Todavía no tenés perfiles guardados para JAVA.');
      expect(host().textContent).not.toContain('formulario');
    });

    it('shows row-shaped skeletons and one status text while the library is being read', () => {
      profilesValue.set(undefined);

      render();

      expect(host().querySelectorAll('generic-skeleton').length).toBe(2);
      expect(host().querySelector('.library-skeleton')?.getAttribute('aria-hidden')).toBe('true');
      expect(host().querySelectorAll('[role="status"]').length).toBe(1);
      expect(host().querySelector('[role="status"]')?.textContent).toContain('Cargando');
      expect(host().querySelector('.library')?.getAttribute('aria-busy')).toBe('true');
    });

    it('offers to retry when the library could not be read', () => {
      profilesValue.set(undefined);
      profilesError.set(new Error('boom'));

      render();
      buttonByText('Reintentar')?.click();

      expect(host().textContent).toContain('No se pudieron cargar tus perfiles');
      expect(service.reload).toHaveBeenCalledTimes(1);
    });
  });

  describe('apply', () => {
    it('asks before replacing the rubric and applies nothing until confirmed', () => {
      render();

      button(APPLY_ALGORITHMS)?.click();
      fixture.detectChanges();

      expect(applyModal().open()).toBe(true);
      expect(applyModal().destructive()).toBe(false);
      expect(applyModal().message()).toContain('«Algorithms»');
      expect(service.apply).not.toHaveBeenCalled();
    });

    it('leaves the rubric as it was when the confirmation is cancelled', () => {
      render();
      button(APPLY_ALGORITHMS)?.click();
      fixture.detectChanges();

      applyModal().cancel();
      fixture.detectChanges();

      expect(applyModal().open()).toBe(false);
      expect(service.apply).not.toHaveBeenCalled();
    });

    it('selects the profile on this challenge, tells the professor and notifies the container', () => {
      render();
      const applied = vi.fn();
      component().applied.subscribe(applied);

      applyConfirmed();

      expect(service.apply).toHaveBeenCalledWith('p-1');
      expect(toast.success).toHaveBeenCalledWith(
        'Perfil «Algorithms» aplicado. Aplica a los intentos nuevos.',
      );
      expect(applied).toHaveBeenCalledTimes(1);
    });

    it('moves the focus to the section title once applied', () => {
      render();

      applyConfirmed();
      TestBed.tick();

      expect(activeElement()).toBe(title());
    });

    it('waits for unsaved edits to be saved or discarded', () => {
      render({ dirty: true });

      expect(button(APPLY_ALGORITHMS)?.disabled).toBe(true);
      expect(host().textContent).toContain('Tenés cambios sin guardar');
      component().apply(profile('p-1', 'Algorithms'));
      expect(service.apply).not.toHaveBeenCalled();
    });

    it('does not reset the editor when the professor edited while the request ran', () => {
      const response = new Subject<EvaluationRubricResponse>();
      service.apply.mockReturnValue(response);
      render();
      const applied = vi.fn();
      component().applied.subscribe(applied);

      applyConfirmed();
      fixture.componentRef.setInput('dirty', true);
      response.next(profile('p-1', 'Algorithms'));
      response.complete();
      fixture.detectChanges();

      expect(applied).not.toHaveBeenCalled();
      expect(toast.success).not.toHaveBeenCalled();
      expect(host().textContent).toContain('no lo recargamos');
    });

    it('explains a 400 in its own words and reads the library again', () => {
      service.apply.mockReturnValue(throwError(() => new LibraryWriteError(400, 'invalid')));
      render();
      const applied = vi.fn();
      component().applied.subscribe(applied);

      applyConfirmed();
      fixture.detectChanges();

      expect(host().textContent).toContain(
        'No se pudo aplicar el perfil. Puede haber sido eliminado',
      );
      expect(service.reload).toHaveBeenCalledTimes(1);
      expect(applied).not.toHaveBeenCalled();
      expect(component().applyingId()).toBeNull();
    });

    it('shows a generic message for any other failure', () => {
      service.apply.mockReturnValue(throwError(() => new LibraryWriteError(503, 'down')));
      render();

      applyConfirmed();
      fixture.detectChanges();

      expect(host().textContent).toContain('No se pudo aplicar el perfil. Volvé a intentar.');
      expect(service.reload).not.toHaveBeenCalled();
      expect(component().applyingId()).toBeNull();
    });

    it('locks every action while the request runs and sends it once', () => {
      const response = new Subject<EvaluationRubricResponse>();
      service.apply.mockReturnValue(response);
      render();

      const apply = button(APPLY_ALGORITHMS)!;
      applyConfirmed();
      fixture.detectChanges();
      apply.click();

      expect(service.apply).toHaveBeenCalledTimes(1);
      expect(component().applyingId()).toBe('p-1');
      expect(component().busy()).toBe(true);
      const applying = button('Aplicando… Algorithms');
      expect(applying?.textContent?.trim()).toBe('Aplicando…');
      expect(button(DELETE_ALGORITHMS)?.disabled).toBe(true);
      expect(host().querySelector<HTMLButtonElement>('button[type="submit"]')?.disabled).toBe(true);
    });

    it('stops listening when the panel is destroyed during the request', () => {
      const response = new Subject<EvaluationRubricResponse>();
      service.apply.mockReturnValue(response);
      render();
      const applied = vi.fn();
      component().applied.subscribe(applied);

      applyConfirmed();
      expect(response.observed).toBe(true);
      fixture.destroy();

      expect(response.observed).toBe(false);
      response.next(profile('p-1', 'Algorithms'));
      expect(applied).not.toHaveBeenCalled();
      expect(toast.success).not.toHaveBeenCalled();
    });
  });

  describe('save', () => {
    it('sends the trimmed name with the custom rubric on screen and does not select it', () => {
      render();

      type('  Brand new  ');
      submit();

      expect(service.save).toHaveBeenCalledWith({
        name: 'Brand new',
        presetName: 'introductory',
        presetVersion: 1,
        weights: { correctness: 60, performance: 0, complexity: 20, style: 20 },
        styleChecks: ['NAMING'],
      });
      expect(service.apply).not.toHaveBeenCalled();
      expect(toast.success).toHaveBeenCalledWith(
        'Perfil «Brand new» guardado. Para usarlo en este desafío, aplicalo desde la lista.',
      );
      expect(component().name()).toBe('');
      expect(component().saving()).toBe(false);
    });

    it('sends a double submit once and locks the button meanwhile', () => {
      const response = new Subject<EvaluationRubricResponse>();
      service.save.mockReturnValue(response);
      render();

      type('Brand new');
      submit();
      submit();

      expect(service.save).toHaveBeenCalledTimes(1);
      expect(component().saving()).toBe(true);
      const submitButton = host().querySelector<HTMLButtonElement>('button[type="submit"]');
      expect(submitButton?.disabled).toBe(true);
      expect(submitButton?.textContent).toContain('Guardando');
    });

    it('asks for a name before sending anything and focuses the field', () => {
      render();

      submit();
      TestBed.tick();

      expect(service.save).not.toHaveBeenCalled();
      expect(host().textContent).toContain('Escribí un nombre para el perfil.');
      expect(activeElement()).toBe(host().querySelector('input'));
    });

    it('refuses a name longer than 100 characters', () => {
      render();

      component().name.set('x'.repeat(101));
      submit();

      expect(service.save).not.toHaveBeenCalled();
      expect(host().textContent).toContain('El nombre puede tener hasta 100 caracteres.');
    });

    it('refuses a name the professor already uses, ignoring case', () => {
      render();

      type('algorithms');
      submit();

      expect(service.save).not.toHaveBeenCalled();
      expect(host().textContent).toContain('Ya tenés un perfil con ese nombre');
    });

    it('explains a rejected save, keeps the typed name and reads the library again', () => {
      service.save.mockReturnValue(throwError(() => new LibraryWriteError(400, 'invalid')));
      render();

      type('Brand new');
      submit();

      expect(host().textContent).toContain('No se pudo guardar el perfil. Revisá que el nombre');
      expect(component().name()).toBe('Brand new');
      expect(component().saving()).toBe(false);
      expect(service.reload).toHaveBeenCalledTimes(1);
      expect(toast.success).not.toHaveBeenCalled();
    });

    it('does not reload the library after a failure that is not a rejection', () => {
      service.save.mockReturnValue(throwError(() => new LibraryWriteError(503, 'down')));
      render();

      type('Brand new');
      submit();

      expect(host().textContent).toContain('No se pudo guardar el perfil. Volvé a intentar.');
      expect(service.reload).not.toHaveBeenCalled();
    });

    it('cannot save a rubric that uses the criteria block', () => {
      render({ candidate: { ...document, criteria: { blockWeight: 20, items: [] } } });

      expect(host().querySelector('form input')).toBeNull();
      expect(host().textContent).toContain('criterios personalizados');
    });

    it('cannot save while every weight is at 0', () => {
      render({ candidate: null });

      expect(host().querySelector('form input')).toBeNull();
      expect(host().textContent).toContain('Asigná peso a al menos una dimensión');
    });

    it('cannot save while the editor says the draft is invalid', () => {
      render({ rubricInvalid: true });

      expect(host().querySelector('form input')).toBeNull();
      expect(host().querySelector('button[type="submit"]')).toBeNull();
      expect(host().textContent).toContain('Corregí los problemas de la rúbrica');
    });
  });

  describe('delete', () => {
    const modal = (): GenericConfirmModal =>
      fixture.debugElement.query(By.directive(GenericConfirmModal))
        .componentInstance as GenericConfirmModal;

    it('keeps the confirmation mounted and closed until a delete is asked for', () => {
      render();

      expect(host().querySelector('generic-confirm-modal')).not.toBeNull();
      expect(modal().open()).toBe(false);
    });

    it('asks for a destructive confirmation naming the profile before deleting anything', () => {
      render();

      button(DELETE_ALGORITHMS)?.click();
      fixture.detectChanges();

      expect(modal().open()).toBe(true);
      expect(modal().destructive()).toBe(true);
      expect(modal().message()).toContain('«Algorithms»');
      expect(service.retire).not.toHaveBeenCalled();
    });

    it('retires the profile once confirmed and moves the focus to the section title', () => {
      render();
      button(DELETE_ALGORITHMS)?.click();
      fixture.detectChanges();

      modal().confirm();
      TestBed.tick();

      expect(service.retire).toHaveBeenCalledWith('p-1');
      expect(toast.success).toHaveBeenCalledWith('Perfil «Algorithms» eliminado de tu biblioteca.');
      expect(component().deletingId()).toBeNull();
      expect(modal().open()).toBe(false);
      expect(activeElement()).toBe(title());
    });

    it('sends a double confirmation once', () => {
      const response = new Subject<void>();
      service.retire.mockReturnValue(response);
      render();
      button(DELETE_ALGORITHMS)?.click();
      fixture.detectChanges();

      component().confirmDelete();
      component().confirmDelete();

      expect(service.retire).toHaveBeenCalledTimes(1);
      expect(component().deletingId()).toBe('p-1');
    });

    it('does not open a second confirmation while one action runs', () => {
      const response = new Subject<EvaluationRubricResponse>();
      service.apply.mockReturnValue(response);
      render();

      applyConfirmed();
      component().askDelete(profile('p-2', 'Data structures'));

      expect(component().deleteOpen()).toBe(false);
    });

    it('leaves everything as it was when cancelled', () => {
      render();
      button(DELETE_ALGORITHMS)?.click();
      fixture.detectChanges();

      modal().cancel();
      fixture.detectChanges();

      expect(service.retire).not.toHaveBeenCalled();
      expect(component().deleteOpen()).toBe(false);
    });

    it('explains that a challenge still uses the profile on a 409', () => {
      service.retire.mockReturnValue(throwError(() => new LibraryWriteError(409, 'in use')));
      render();
      button(DELETE_ALGORITHMS)?.click();
      fixture.detectChanges();

      modal().confirm();
      fixture.detectChanges();

      expect(host().textContent).toContain(
        'No se puede eliminar «Algorithms» porque todavía lo usa uno de tus desafíos',
      );
      expect(toast.success).not.toHaveBeenCalled();
      expect(service.reload).not.toHaveBeenCalled();
      expect(component().deletingId()).toBeNull();
    });

    it('reads the library again when the profile is already gone (404)', () => {
      service.retire.mockReturnValue(throwError(() => new LibraryWriteError(404, 'missing')));
      render();
      button(DELETE_ALGORITHMS)?.click();
      fixture.detectChanges();

      modal().confirm();
      fixture.detectChanges();

      expect(host().textContent).toContain('ya no está en tu biblioteca');
      expect(service.reload).toHaveBeenCalledTimes(1);
    });

    it('shows a generic message for any other failure', () => {
      service.retire.mockReturnValue(throwError(() => new LibraryWriteError(500, 'boom')));
      render();
      button(DELETE_ALGORITHMS)?.click();
      fixture.detectChanges();

      modal().confirm();
      fixture.detectChanges();

      expect(host().textContent).toContain('No se pudo eliminar «Algorithms»');
      expect(component().deletingId()).toBeNull();
    });

    it('stops listening when the panel is destroyed during the request', () => {
      const response = new Subject<void>();
      service.retire.mockReturnValue(response);
      render();
      button(DELETE_ALGORITHMS)?.click();
      fixture.detectChanges();
      component().confirmDelete();

      expect(response.observed).toBe(true);
      fixture.destroy();

      expect(response.observed).toBe(false);
      expect(toast.success).not.toHaveBeenCalled();
    });
  });
});
