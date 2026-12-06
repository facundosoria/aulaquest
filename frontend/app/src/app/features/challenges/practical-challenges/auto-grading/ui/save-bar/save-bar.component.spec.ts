import { ComponentFixture, TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../../../core/i18n/i18n-testing';
import { SaveBarComponent, SaveBarStatus } from './save-bar.component';

describe('SaveBarComponent', () => {
  let fixture: ComponentFixture<SaveBarComponent>;
  let component: SaveBarComponent;

  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const statusEl = (): HTMLElement | null => host().querySelector('.save-bar-status');
  const saveButton = (): HTMLElement | null => host().querySelector('.save-bar generic-button');
  const saveNativeButton = (): HTMLButtonElement | null =>
    host().querySelector('.save-bar generic-button button');

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [SaveBarComponent],
      providers: [
        provideSpanishI18n({
          'autoGrading.saveBar.regionAria': 'Guardado',
          'autoGrading.saveBar.noChanges': 'Sin cambios',
          'autoGrading.saveBar.ready': 'Cambios sin guardar · Listo para guardar',
          'autoGrading.saveBar.blockedPrefix': 'Cambios sin guardar · ',
          'autoGrading.saveBar.blockedErrorsOne': 'Hay 1 prueba con errores',
          'autoGrading.saveBar.blockedErrorsMany': 'Hay {{ count }} pruebas con errores',
          'autoGrading.saveBar.saving': 'Guardando…',
          'autoGrading.saveBar.saved': 'Guardado',
          'autoGrading.saveBar.save': 'Guardar',
          'autoGrading.saveBar.review': 'Revisar',
          'autoGrading.saveBar.toTop': 'Volver arriba',
        }),
      ],
    });

    fixture = TestBed.createComponent(SaveBarComponent);
    component = fixture.componentInstance;
  });

  function setInputs(props: {
    status: SaveBarStatus;
    dirty?: boolean;
    blockerKey?: string | null;
    blockerText?: string | null;
    showToTop?: boolean;
  }): void {
    fixture.componentRef.setInput('status', props.status);
    if (props.dirty !== undefined) fixture.componentRef.setInput('dirty', props.dirty);
    if (props.blockerKey !== undefined)
      fixture.componentRef.setInput('blockerKey', props.blockerKey);
    if (props.blockerText !== undefined)
      fixture.componentRef.setInput('blockerText', props.blockerText);
    if (props.showToTop !== undefined) fixture.componentRef.setInput('showToTop', props.showToTop);
    fixture.detectChanges();
  }

  it('renders "Sin cambios" when status is none', () => {
    setInputs({ status: 'none', dirty: false });
    expect(statusEl()?.textContent).toContain('Sin cambios');
    expect(statusEl()?.classList.contains('is-ok')).toBe(false);
  });

  it('renders "Guardado" with is-ok class when status is saved', () => {
    setInputs({ status: 'saved', dirty: false });
    expect(statusEl()?.textContent).toContain('Guardado');
    expect(statusEl()?.classList.contains('is-ok')).toBe(true);
  });

  it('renders "Cambios sin guardar · Listo para guardar" when status is ready', () => {
    setInputs({ status: 'ready', dirty: true });
    expect(statusEl()?.textContent).toContain('Cambios sin guardar · Listo para guardar');
    expect(saveButton()?.classList.contains('is-unavailable')).toBe(false);
    expect(saveNativeButton()?.getAttribute('aria-describedby')).toBeNull();
  });

  it('renders "Guardando…" and disables the save button when status is saving', () => {
    setInputs({ status: 'saving', dirty: true });
    expect(statusEl()?.textContent).toContain('Guardando…');
    expect(saveNativeButton()?.hasAttribute('disabled')).toBe(true);
  });

  it('renders the blocked message and describes the real button with it', () => {
    setInputs({
      status: 'blocked',
      dirty: true,
      blockerKey: 'errors',
      blockerText: 'Hay 2 pruebas con errores',
    });
    expect(statusEl()?.textContent).toContain('Cambios sin guardar · Hay 2 pruebas con errores');
    expect(saveButton()?.classList.contains('is-unavailable')).toBe(true);
    // The reason reaches the focusable button, not only its host.
    expect(saveNativeButton()?.getAttribute('aria-describedby')).toBe('save-status');
    expect(saveNativeButton()?.hasAttribute('disabled')).toBe(false);
  });

  it('renders a Review link when blocked by errors and emits review on click', () => {
    const reviewSpy = vi.fn();
    component.review.subscribe(reviewSpy);

    setInputs({
      status: 'blocked',
      dirty: true,
      blockerKey: 'errors',
      blockerText: 'Hay 1 prueba con errores',
    });

    const reviewLink = host().querySelector<HTMLElement>('[data-act="review"]');
    expect(reviewLink).not.toBeNull();
    expect(reviewLink?.textContent).toContain('Revisar');

    reviewLink?.click();
    expect(reviewSpy).toHaveBeenCalledTimes(1);
  });

  it('emits save when save button is clicked in ready state', () => {
    const saveSpy = vi.fn();
    component.save.subscribe(saveSpy);

    setInputs({ status: 'ready', dirty: true });
    saveButton()?.click();

    expect(saveSpy).toHaveBeenCalledTimes(1);
  });

  it('does not emit save and emits blockedSave when save button is clicked in blocked state', () => {
    const saveSpy = vi.fn();
    const blockedSpy = vi.fn();
    component.save.subscribe(saveSpy);
    component.blockedSave.subscribe(blockedSpy);

    setInputs({
      status: 'blocked',
      dirty: true,
      blockerKey: 'errors',
      blockerText: 'Hay 1 prueba con errores',
    });

    saveButton()?.click();

    expect(saveSpy).not.toHaveBeenCalled();
    expect(blockedSpy).toHaveBeenCalledTimes(1);
  });

  it('guards against double submission: does not emit save while saving', () => {
    const saveSpy = vi.fn();
    component.save.subscribe(saveSpy);

    setInputs({ status: 'saving', dirty: true });
    saveButton()?.click();

    expect(saveSpy).not.toHaveBeenCalled();
  });

  it('shows to-top button when showToTop is true and emits toTop on click', () => {
    const toTopSpy = vi.fn();
    component.toTop.subscribe(toTopSpy);

    setInputs({ status: 'none', showToTop: false });
    expect(host().querySelector('#to-top')).toBeNull();

    setInputs({ status: 'none', showToTop: true });
    const btn = host().querySelector<HTMLElement>('#to-top');
    expect(btn).not.toBeNull();

    btn?.click();
    expect(toTopSpy).toHaveBeenCalledTimes(1);
  });

  it('keeps the to-top button without the bar when the host embeds the page with its own save', () => {
    fixture.componentRef.setInput('barVisible', false);
    setInputs({ status: 'none', showToTop: true });

    expect(host().querySelector('#editor-bar')).toBeNull();
    expect(host().querySelector('#to-top')?.classList.contains('is-bare')).toBe(true);
  });
});
