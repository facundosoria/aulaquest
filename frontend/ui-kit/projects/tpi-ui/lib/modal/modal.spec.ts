import { Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, describe, expect, it } from 'vitest';
// @ts-expect-error Node types are not part of the spec tsconfig; the specs run in Node.
import { readFileSync } from 'node:fs';
import { contrastRatio } from '../theme/accent-color';
import { GenericModal, GenericModalTone } from './modal';

@Component({
  imports: [GenericModal],
  template: `
    <button type="button" id="opener" (click)="open.set(true)">Abrir</button>
    <generic-modal
      [(open)]="open"
      [title]="title()"
      [subtitle]="subtitle()"
      [size]="size()"
      [dismissable]="dismissable()"
      [closeLabel]="closeLabel()"
      [ariaLabel]="ariaLabel()"
      [tone]="tone()"
      [describedByBody]="describedByBody()"
      (closed)="closedCount = closedCount + 1"
    >
      <div hero class="test-hero">Hero Scene</div>
      <p class="test-body">Main modal body content</p>
      <div footer>
        <button type="button" class="tpi-btn tpi-btn-secondary" id="secondary-btn">Cancelar</button>
        <button type="button" class="tpi-btn tpi-btn-primary" id="primary-btn">Aceptar</button>
      </div>
    </generic-modal>
  `,
})
class TestModalHost {
  readonly open = signal(false);
  readonly title = signal('Título del modal');
  readonly subtitle = signal('Subtítulo descriptivo');
  readonly size = signal<'sm' | 'md' | 'lg' | 'xl'>('md');
  readonly dismissable = signal(true);
  readonly closeLabel = signal('Cerrar');
  readonly ariaLabel = signal('');
  readonly describedByBody = signal(true);
  readonly tone = signal<GenericModalTone | null>(null);
  closedCount = 0;
}

@Component({
  imports: [GenericModal],
  template: `
    <generic-modal [open]="true" [title]="''" [dismissable]="false">
      <p class="body-only">Cuerpo sin encabezado ni hero</p>
    </generic-modal>
  `,
})
class SimpleModalHost {}

describe('GenericModal', () => {
  let fixture: ComponentFixture<TestModalHost>;

  const query = <T extends HTMLElement>(selector: string) =>
    fixture.nativeElement.querySelector(selector) as T;
  const panel = () => query<HTMLElement>('[role="dialog"]');

  const setup = () => {
    fixture = TestBed.createComponent(TestModalHost);
    document.body.appendChild(fixture.nativeElement);
    fixture.detectChanges();
  };

  const openModal = async () => {
    fixture.componentInstance.open.set(true);
    fixture.detectChanges();
    await fixture.whenStable();
  };

  afterEach(() => {
    fixture?.nativeElement?.remove();
  });

  it('renders nothing while closed', () => {
    setup();
    expect(panel()).toBeNull();
  });

  it('renders dialog with ARIA attributes and links body with aria-describedby', async () => {
    setup();
    await openModal();
    const dialog = panel();
    expect(dialog).toBeTruthy();
    expect(dialog.getAttribute('role')).toBe('dialog');
    expect(dialog.getAttribute('aria-modal')).toBe('true');
    expect(dialog.getAttribute('aria-label')).toBe('Título del modal');

    const body = query('.tpi-modal-body');
    expect(body).toBeTruthy();
    expect(dialog.getAttribute('aria-describedby')).toBe(body.id);
    expect(body.textContent).toContain('Main modal body content');
  });

  it('uses ariaLabel as dialog name when title is empty', async () => {
    setup();
    fixture.componentInstance.title.set('');
    fixture.componentInstance.ariaLabel.set('Filtros avanzados');
    await openModal();
    expect(panel().getAttribute('aria-label')).toBe('Filtros avanzados');
  });

  it('projects content into the hero and footer slots', async () => {
    setup();
    await openModal();
    const hero = query('.tpi-modal-hero');
    expect(hero).toBeTruthy();
    expect(hero.querySelector('.test-hero')?.textContent).toBe('Hero Scene');

    const footer = query('.tpi-modal-foot');
    expect(footer).toBeTruthy();
    expect(footer.querySelector('#primary-btn')?.textContent).toBe('Aceptar');
    expect(footer.querySelector('#secondary-btn')?.textContent).toBe('Cancelar');
  });

  it('closes when the close button is clicked', async () => {
    setup();
    await openModal();
    const closeBtn = query<HTMLButtonElement>('.tpi-icon-btn');
    expect(closeBtn).toBeTruthy();
    expect(closeBtn.getAttribute('aria-label')).toBe('Cerrar');

    closeBtn.click();
    fixture.detectChanges();
    expect(fixture.componentInstance.open()).toBe(false);
    expect(fixture.componentInstance.closedCount).toBe(1);
    expect(panel()).toBeNull();
  });

  it('closes when clicking the backdrop', async () => {
    setup();
    await openModal();
    const backdrop = query<HTMLElement>('.backdrop');
    expect(backdrop).toBeTruthy();

    backdrop.click();
    fixture.detectChanges();
    expect(fixture.componentInstance.open()).toBe(false);
    expect(fixture.componentInstance.closedCount).toBe(1);
  });

  it('does not render close button and ignores close when dismissable is false', async () => {
    setup();
    fixture.componentInstance.dismissable.set(false);
    await openModal();
    expect(query('.tpi-icon-btn')).toBeNull();

    const backdrop = query<HTMLElement>('.backdrop');
    backdrop.click();
    fixture.detectChanges();
    expect(fixture.componentInstance.open()).toBe(true);
    expect(fixture.componentInstance.closedCount).toBe(0);
  });

  describe('tone input and accessibility clamping', () => {
    it('applies semantic tone variables to the panel', async () => {
      setup();
      fixture.componentInstance.tone.set('gold');
      await openModal();
      const dialog = panel();
      expect(dialog.style.getPropertyValue('--modal-tone-frame')).toBe(
        'var(--accent-gold-semantic-fill)',
      );
      expect(dialog.style.getPropertyValue('--modal-tone-accent')).toBe(
        'var(--accent-gold-semantic-fill)',
      );
      expect(dialog.style.getPropertyValue('--modal-tone-on-accent')).toContain('on-accent-gold');
    });

    it('applies danger tone variables to the panel', async () => {
      setup();
      fixture.componentInstance.tone.set('danger');
      await openModal();
      const dialog = panel();
      expect(dialog.style.getPropertyValue('--modal-tone-frame')).toBe('var(--accent-danger-fill)');
      expect(dialog.style.getPropertyValue('--modal-tone-accent')).toBe(
        'var(--accent-danger-fill)',
      );
      expect(dialog.style.getPropertyValue('--modal-tone-on-accent')).toBe(
        'var(--on-accent-danger)',
      );
    });

    it('clamps caller-provided hex tone to meet WCAG 2.2 AA (>= 4.5:1) against on-text', async () => {
      setup();
      // Mid-blue (#0284c7) would normally fail 4.5:1 against white without clamping
      fixture.componentInstance.tone.set('#0284c7');
      await openModal();
      const dialog = panel();

      const accent = dialog.style.getPropertyValue('--modal-tone-accent');
      const onAccent = dialog.style.getPropertyValue('--modal-tone-on-accent');
      expect(dialog.style.getPropertyValue('--modal-tone-frame')).toBe('#0284c7');
      expect(accent).toMatch(/^#[0-9a-fA-F]{6}$/);
      expect(onAccent).toMatch(/^#[0-9a-fA-F]{6}$/);

      const ratio = contrastRatio(accent, onAccent);
      expect(ratio).toBeGreaterThanOrEqual(4.5);
    });

    it('clamps bright yellow tone with dark text to meet WCAG 2.2 AA', async () => {
      setup();
      fixture.componentInstance.tone.set('#fde047');
      await openModal();
      const dialog = panel();

      const accent = dialog.style.getPropertyValue('--modal-tone-accent');
      const onAccent = dialog.style.getPropertyValue('--modal-tone-on-accent');
      expect(onAccent).toBe('#0f172a');
      expect(contrastRatio(accent, onAccent)).toBeGreaterThanOrEqual(4.5);
    });

    it('leaves panel without tone styles when tone is null', async () => {
      setup();
      fixture.componentInstance.tone.set(null);
      await openModal();
      const dialog = panel();
      expect(dialog.style.getPropertyValue('--modal-tone-frame')).toBe('');
      expect(dialog.style.getPropertyValue('--modal-tone-accent')).toBe('');
    });
  });

  describe('CSS custom properties contract', () => {
    it('declares fallbacks to --modal-frame, --modal-surface-1/2 and --modal-accent in modal.css', () => {
      const css = readFileSync('projects/tpi-ui/lib/modal/modal.css', 'utf8') as string;
      expect(css).toContain('--modal-frame');
      expect(css).toContain('--modal-surface-1');
      expect(css).toContain('--modal-surface-2');
      expect(css).toContain('--modal-accent');
      expect(css).toContain('.tpi-modal-hero');
    });
  });

  it('renders correctly without header when title is empty and dismissable is false', () => {
    const simpleFixture = TestBed.createComponent(SimpleModalHost);
    simpleFixture.detectChanges();
    const element = simpleFixture.nativeElement;
    expect(element.querySelector('.tpi-modal-head')).toBeNull();
    expect(element.querySelector('.body-only')?.textContent).toBe('Cuerpo sin encabezado ni hero');
    simpleFixture.destroy();
  });

  it('does not describe the dialog by its body by default', () => {
    const modal = TestBed.createComponent(GenericModal);
    expect(modal.componentInstance.describedByBody()).toBe(false);
  });

  it('drops aria-describedby when describedByBody is off', async () => {
    setup();
    fixture.componentInstance.describedByBody.set(false);
    await openModal();
    expect(panel().hasAttribute('aria-describedby')).toBe(false);
  });

  it('leaves buttons unstyled by the tone when the modal has no tone', async () => {
    setup();
    await openModal();
    expect(panel().classList.contains('toned')).toBe(false);
    fixture.componentInstance.tone.set('danger');
    fixture.detectChanges();
    expect(panel().classList.contains('toned')).toBe(true);
  });
});
