import { ComponentFixture, TestBed } from '@angular/core/testing';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';

import { vi } from 'vitest';

import { WorkspaceFileDto } from '../../data-access/practical-challenges.models';
import { ResolutionSpaceComponent } from './resolution-space.component';

describe('ResolutionSpaceComponent', () => {
  let fixture: ComponentFixture<ResolutionSpaceComponent>;

  const nativeText = (): string => (fixture.nativeElement as HTMLElement).textContent ?? '';

  const tabs = (): HTMLButtonElement[] =>
    Array.from((fixture.nativeElement as HTMLElement).querySelectorAll('[role="tab"]'));

  /** File tabs whose label says the file has unsaved changes. */
  const dirtyDots = (): HTMLButtonElement[] =>
    tabs().filter(tab => tab.textContent?.includes('Con cambios sin guardar'));

  const files: WorkspaceFileDto[] = [
    { path: 'src/Main.java', content: 'class Main {}' },
    { path: 'src/Solver.java', content: 'class Solver {}' },
  ];

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [ResolutionSpaceComponent],
      providers: [provideSpanishI18n()],
    });
    fixture = TestBed.createComponent(ResolutionSpaceComponent);
  });

  it('renders the resolution space with its title and header', () => {
    fixture.detectChanges();

    expect(nativeText()).toContain('Espacio de resolución');
    expect(nativeText()).toContain('Todo guardado.');
  });

  it('seeds the active file with the first file and exposes a tab per file', () => {
    fixture.componentRef.setInput('files', files);
    fixture.detectChanges();

    const component = fixture.componentInstance;
    expect(component.activePath()).toBe('src/Main.java');
    expect(component.activeContent()).toBe('class Main {}');

    const labels = tabs().map(tab => tab.textContent?.trim());
    expect(labels).toEqual(['Main.java', 'Solver.java']);
  });

  it('switches the active content to the selected file tab', () => {
    fixture.componentRef.setInput('files', files);
    fixture.detectChanges();

    tabs()[1].click();
    fixture.detectChanges();

    const component = fixture.componentInstance;
    expect(component.activePath()).toBe('src/Solver.java');
    expect(component.activeContent()).toBe('class Solver {}');
  });

  it('keeps edits of a file when switching to another tab and back', () => {
    fixture.componentRef.setInput('files', files);
    fixture.detectChanges();

    const component = fixture.componentInstance;
    component.onContentChange('class Main { /* edited */ }');
    fixture.componentRef.setInput('files', [
      { path: 'src/Main.java', content: 'class Main { /* edited */ }' },
      files[1],
    ]);
    fixture.detectChanges();

    tabs()[1].click();
    fixture.detectChanges();
    tabs()[0].click();
    fixture.detectChanges();

    expect(component.activeContent()).toBe('class Main { /* edited */ }');
  });

  it('emits the working copy with the active edit merged in', () => {
    fixture.componentRef.setInput('files', files);
    fixture.detectChanges();

    let emitted: WorkspaceFileDto[] | undefined;
    fixture.componentInstance.filesChanged.subscribe(value => (emitted = value));

    fixture.componentInstance.onContentChange('class Main { void run() {} }');

    expect(emitted).toEqual([
      { path: 'src/Main.java', content: 'class Main { void run() {} }' },
      { path: 'src/Solver.java', content: 'class Solver {}' },
    ]);
  });

  it('emits the whole working copy on save', () => {
    fixture.componentRef.setInput('files', files);
    fixture.detectChanges();

    let emitted: WorkspaceFileDto[] | undefined;
    fixture.componentInstance.saveRequested.subscribe(value => (emitted = value));
    fixture.componentInstance.requestSave();

    expect(emitted).toEqual(files);
  });

  it('flags the files with unsaved changes', () => {
    fixture.componentRef.setInput('files', files);
    fixture.componentRef.setInput('dirtyPaths', ['src/Main.java']);
    fixture.detectChanges();

    expect(fixture.componentInstance.hasUnsavedChanges()).toBe(true);
    expect(nativeText()).toContain('Tenés cambios sin guardar.');
    expect(dirtyDots().length).toBe(1);
    expect(fixture.componentInstance.isDirty('src/Solver.java')).toBe(false);
  });

  it('disables delivery and explains that pending changes must be saved', () => {
    fixture.componentRef.setInput('files', files);
    fixture.componentRef.setInput('dirtyPaths', ['src/Main.java']);
    fixture.detectChanges();

    const deliverButton = (fixture.nativeElement as HTMLElement).querySelector<HTMLButtonElement>(
      '.resolution-space-actions generic-button:last-child button',
    )!;

    expect(deliverButton.disabled).toBe(true);
    expect(nativeText()).toContain('Usá Guardar o Ctrl+S antes de entregar');
    expect(fixture.componentInstance.canSubmit()).toBe(false);
  });

  it('shows a reading-only hint on submitted attempts', () => {
    fixture.componentRef.setInput('readOnly', true);
    fixture.detectChanges();

    expect(nativeText()).toContain('solo lectura');
  });

  it('shows an empty-project message when there are no files', () => {
    fixture.componentRef.setInput('files', []);
    fixture.detectChanges();

    expect(nativeText()).toContain('aún no tiene archivos');
    expect(tabs().length).toBe(0);
  });

  it('keeps a trackable basename for every file path', () => {
    const component = fixture.componentInstance;
    expect(component.basename('src/Main.java')).toBe('Main.java');
    expect(component.basename('Main.java')).toBe('Main.java');
  });

  describe('reset actions', () => {
    const actionButtons = (): HTMLElement[] =>
      Array.from(
        (fixture.nativeElement as HTMLElement).querySelectorAll(
          '.resolution-space-actions generic-button',
        ),
      );

    const nativeButtons = (): HTMLButtonElement[] =>
      Array.from(
        (fixture.nativeElement as HTMLElement).querySelectorAll(
          '.resolution-space-actions generic-button button',
        ),
      );

    it('disables Descartar cambios until there are unsaved changes', () => {
      fixture.componentRef.setInput('files', files);
      fixture.detectChanges();
      expect(nativeButtons()[0].disabled).toBe(true);

      fixture.componentRef.setInput('dirtyPaths', ['src/Main.java']);
      fixture.detectChanges();
      expect(nativeButtons()[0].disabled).toBe(false);
    });

    it('emits discardRequested from the Descartar cambios button', () => {
      fixture.componentRef.setInput('files', files);
      fixture.componentRef.setInput('dirtyPaths', ['src/Main.java']);
      fixture.detectChanges();
      let emitted = false;
      fixture.componentInstance.discardRequested.subscribe(() => (emitted = true));

      actionButtons()[0].click();

      expect(emitted).toBe(true);
    });

    it('emits resetRequested from the Restablecer originales button', () => {
      fixture.componentRef.setInput('files', files);
      fixture.detectChanges();
      let emitted = false;
      fixture.componentInstance.resetRequested.subscribe(() => (emitted = true));

      actionButtons()[1].click();

      expect(emitted).toBe(true);
    });
  });

  describe('submit action', () => {
    const actionButtons = (): HTMLElement[] =>
      Array.from(
        (fixture.nativeElement as HTMLElement).querySelectorAll(
          '.resolution-space-actions generic-button',
        ),
      );

    it('hides save and submit actions when read-only', () => {
      fixture.componentRef.setInput('files', files);
      fixture.componentRef.setInput('readOnly', true);
      fixture.detectChanges();

      expect(actionButtons().length).toBe(0);
    });

    it('opens the confirmation modal without emitting submitRequested on Entregar', () => {
      fixture.componentRef.setInput('files', files);
      fixture.detectChanges();
      const component = fixture.componentInstance;
      let emitted = false;
      component.submitRequested.subscribe(() => (emitted = true));

      actionButtons()[3].click();

      expect(component.confirmOpen()).toBe(true);
      expect(emitted).toBe(false);
    });

    it('emits submitRequested with the whole working copy once confirmed', () => {
      fixture.componentRef.setInput('files', files);
      fixture.detectChanges();
      const component = fixture.componentInstance;
      component.confirmOpen.set(true);

      let emitted: WorkspaceFileDto[] | undefined;
      component.submitRequested.subscribe(value => (emitted = value));
      component.confirmSubmit();

      expect(emitted).toEqual(files);
      expect(component.confirmOpen()).toBe(false);
    });

    /** Buttons of the delivery confirmation: [cancel, confirm]. */
    const dialogButtons = (): HTMLButtonElement[] =>
      Array.from(
        (fixture.nativeElement as HTMLElement).querySelectorAll<HTMLButtonElement>(
          'generic-confirm-modal button',
        ),
      );

    it('asks for the delivery with the destructive kit confirmation and submits once confirmed', () => {
      fixture.componentRef.setInput('files', files);
      fixture.detectChanges();
      const component = fixture.componentInstance;
      component.requestSubmit();
      fixture.detectChanges();

      let emitted: WorkspaceFileDto[] | undefined;
      component.submitRequested.subscribe(value => (emitted = value));
      const dialog = (fixture.nativeElement as HTMLElement).querySelector(
        'generic-confirm-modal [role="alertdialog"]',
      );
      expect(dialog?.textContent).toContain('¿Entregar el intento?');
      expect(dialog?.textContent).toContain('Esta acción es irreversible');
      const [cancel, confirm] = dialogButtons();
      expect(cancel.textContent).toContain('Cancelar');
      expect(confirm.classList).toContain('tpi-btn-danger');

      confirm.click();
      fixture.detectChanges();

      expect(emitted).toEqual(files);
      expect(component.confirmOpen()).toBe(false);
      expect(
        (fixture.nativeElement as HTMLElement).querySelector('generic-confirm-modal'),
      ).toBeNull();
    });

    it('closes without submitting when the delivery is cancelled', () => {
      fixture.componentRef.setInput('files', files);
      fixture.detectChanges();
      const component = fixture.componentInstance;
      let emitted = false;
      component.submitRequested.subscribe(() => (emitted = true));
      component.requestSubmit();
      fixture.detectChanges();

      dialogButtons()[0].click();
      fixture.detectChanges();

      expect(emitted).toBe(false);
      expect(component.confirmOpen()).toBe(false);
    });

    it('never opens the confirmation while the snapshot cannot be submitted', () => {
      fixture.componentRef.setInput('files', files);
      fixture.componentRef.setInput('dirtyPaths', ['src/Main.java']);
      fixture.detectChanges();

      fixture.componentInstance.requestSubmit();

      expect(fixture.componentInstance.confirmOpen()).toBe(false);
    });

    it('ignores Ctrl+S while the confirmation is open, so the snapshot cannot change under it', () => {
      fixture.componentRef.setInput('files', files);
      fixture.detectChanges();
      const saveSpy = vi.spyOn(fixture.componentInstance.saveRequested, 'emit');
      fixture.componentInstance.requestSubmit();

      document.dispatchEvent(
        new KeyboardEvent('keydown', { key: 's', ctrlKey: true, bubbles: true, cancelable: true }),
      );

      expect(saveSpy).not.toHaveBeenCalled();
    });

    it('drops a stale confirmation and says the entrega did not happen', () => {
      fixture.componentRef.setInput('files', files);
      fixture.detectChanges();
      const component = fixture.componentInstance;
      component.requestSubmit();
      fixture.componentRef.setInput('dirtyPaths', ['src/Main.java']);
      let emitted = false;
      component.submitRequested.subscribe(() => (emitted = true));

      component.confirmSubmit();
      fixture.detectChanges();

      expect(emitted).toBe(false);
      expect(component.confirmOpen()).toBe(false);
      const element = fixture.nativeElement as HTMLElement;
      expect(element.querySelector('generic-callout')?.textContent).toContain('No se entregó');

      component.requestSubmit();
      fixture.detectChanges();
      expect(component.submitNotDone()).toBe(false);
    });

    it('routes Ctrl+S and Cmd+S through the explicit save action', () => {
      fixture.componentRef.setInput('files', files);
      fixture.detectChanges();
      const saveSpy = vi.spyOn(fixture.componentInstance.saveRequested, 'emit');

      for (const modifiers of [
        { ctrlKey: true, metaKey: false },
        { ctrlKey: false, metaKey: true },
      ]) {
        const event = new KeyboardEvent('keydown', {
          key: 's',
          ...modifiers,
          bubbles: true,
          cancelable: true,
        });

        document.dispatchEvent(event);

        expect(event.defaultPrevented).toBe(true);
      }
      expect(saveSpy).toHaveBeenCalledTimes(2);
      expect(saveSpy).toHaveBeenCalledWith(files);
    });

    it('does not save through the keyboard shortcut when the space is read-only', () => {
      fixture.componentRef.setInput('files', files);
      fixture.componentRef.setInput('readOnly', true);
      fixture.detectChanges();
      const saveSpy = vi.spyOn(fixture.componentInstance.saveRequested, 'emit');
      const event = new KeyboardEvent('keydown', {
        key: 's',
        ctrlKey: true,
        bubbles: true,
        cancelable: true,
      });

      document.dispatchEvent(event);

      expect(event.defaultPrevented).toBe(false);
      expect(saveSpy).not.toHaveBeenCalled();
    });
  });
});
