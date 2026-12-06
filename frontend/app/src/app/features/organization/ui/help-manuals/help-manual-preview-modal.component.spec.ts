import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import { OverlayFocusDirective } from '../../../../core/a11y/overlay-focus.directive';
import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { HelpManualPreviewModalComponent } from './help-manual-preview-modal.component';

describe('HelpManualPreviewModalComponent', () => {
  let fixture: ComponentFixture<HelpManualPreviewModalComponent>;
  const revokeSpy = vi.spyOn(URL, 'revokeObjectURL');

  beforeEach(() => {
    revokeSpy.mockClear();
    TestBed.configureTestingModule({
      imports: [HelpManualPreviewModalComponent],
      providers: [provideSpanishI18n()],
    });
    fixture = TestBed.createComponent(HelpManualPreviewModalComponent);
    fixture.componentRef.setInput('pdfSource', null);
    fixture.componentRef.setInput('fileName', '');
    fixture.componentRef.setInput('audience', '');
    fixture.componentRef.setInput('fileSize', null);
    fixture.detectChanges();
  });

  function root(): HTMLElement {
    return fixture.nativeElement as HTMLElement;
  }

  it('título con el nombre del archivo y audiencia (una sola vez) y tamaño', () => {
    fixture.componentRef.setInput('fileName', 'manual-alumnos.pdf');
    fixture.componentRef.setInput('audience', 'Alumnos');
    fixture.componentRef.setInput('fileSize', 2_400_000);
    fixture.componentRef.setInput('open', true);
    fixture.detectChanges();
    expect(root().textContent).toContain('Vista previa · manual-alumnos.pdf');
    expect(root().textContent).toContain('Alumnos');
    expect(root().textContent?.match(/Alumnos/g)?.length).toBe(1);
    expect(root().textContent).toContain('2.3 MB');
  });

  function footerButtons(): string[] {
    return Array.from(root().querySelectorAll('.preview-actions generic-button')).map(b =>
      (b.textContent ?? '').trim(),
    );
  }

  it('al crear ofrece Cancelar y Subir, sin botón Cerrar', () => {
    fixture.componentRef.setInput('uploadable', true);
    fixture.componentRef.setInput('open', true);
    fixture.detectChanges();
    expect(footerButtons()).toEqual(['Cancelar', 'Subir']);
  });

  it('sobre un manual guardado ofrece Borrar y Actualizar', () => {
    fixture.componentRef.setInput('updatable', true);
    fixture.componentRef.setInput('deletable', true);
    fixture.componentRef.setInput('open', true);
    fixture.detectChanges();
    expect(footerButtons()).toEqual(['Borrar', 'Actualizar']);
  });

  it('sobre un manual activo ofrece solo Actualizar', () => {
    fixture.componentRef.setInput('updatable', true);
    fixture.componentRef.setInput('open', true);
    fixture.detectChanges();
    expect(footerButtons()).toEqual(['Actualizar']);
  });

  it('sin fuente de PDF muestra el estado no disponible', () => {
    fixture.componentRef.setInput('open', true);
    fixture.detectChanges();
    expect(root().textContent).toContain('Vista previa no disponible');
    expect(root().querySelector('iframe')).toBeNull();
  });

  it('con una URL de objeto renderiza el visor nativo del navegador', () => {
    const url = URL.createObjectURL(new File(['%PDF-1.4'], 'x.pdf', { type: 'application/pdf' }));
    fixture.componentRef.setInput('pdfSource', url);
    fixture.componentRef.setInput('fileName', 'x.pdf');
    fixture.componentRef.setInput('open', true);
    fixture.detectChanges();
    const iframe = root().querySelector('iframe');
    expect(iframe).not.toBeNull();
    expect(iframe?.getAttribute('src')).toBe(url);
    expect(root().textContent).not.toContain('Vista previa no disponible');
    URL.revokeObjectURL(url);
  });

  it('al cerrarse, la pantalla revoca la URL de objeto', async () => {
    const url = URL.createObjectURL(new File(['%PDF-1.4'], 'x.pdf', { type: 'application/pdf' }));
    fixture.componentRef.setInput('pdfSource', url);
    fixture.componentRef.setInput('fileName', 'x.pdf');
    fixture.componentRef.setInput('open', true);
    fixture.componentRef.setInput('open', false);
    fixture.detectChanges();
    await fixture.whenStable();
    expect(revokeSpy).toHaveBeenCalledWith(url);
    URL.revokeObjectURL(url);
  });

  it('revokes the object URL when the component is destroyed while open', () => {
    const url = URL.createObjectURL(new File(['%PDF-1.4'], 'x.pdf', { type: 'application/pdf' }));
    fixture.componentRef.setInput('pdfSource', url);
    fixture.componentRef.setInput('open', true);
    fixture.detectChanges();
    revokeSpy.mockClear();
    fixture.destroy();
    expect(revokeSpy).toHaveBeenCalledWith(url);
  });

  it('muestra el indicador de carga mientras se pide el PDF', () => {
    fixture.componentRef.setInput('open', true);
    fixture.componentRef.setInput('loading', true);
    fixture.detectChanges();
    expect(root().textContent).toContain('Cargando el PDF');
    expect(root().querySelector('iframe')).toBeNull();
  });

  it('muestra el mensaje de error recibido en lugar del visor', () => {
    fixture.componentRef.setInput('open', true);
    fixture.componentRef.setInput('errorMessage', 'El manual ya no existe.');
    fixture.detectChanges();
    expect(root().textContent).toContain('El manual ya no existe.');
    expect(root().querySelector('iframe')).toBeNull();
  });

  it('traps the focus of its modal through OverlayFocusDirective', () => {
    expect(fixture.debugElement.query(By.directive(OverlayFocusDirective))).not.toBeNull();
  });
});
