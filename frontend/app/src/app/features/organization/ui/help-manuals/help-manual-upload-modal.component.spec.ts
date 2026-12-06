import { type WritableSignal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import { GenericSelect } from '@2026-p4-fe/ui';

import { OverlayFocusDirective } from '../../../../core/a11y/overlay-focus.directive';
import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { HelpManualAudience, HELP_MANUAL_AUDIENCES } from '../../data-access/help-manuals.models';
import type { HelpManualImportResult } from '../../data-access/help-manual-import/help-manual-import.models';
import {
  HELP_MANUAL_ZIP_IMPORTER,
  HelpManualUploadModalComponent,
} from './help-manual-upload-modal.component';

const importer = vi.fn<(file: Blob) => Promise<HelpManualImportResult>>();

const zipFile = (name = 'ManualAlumno.zip'): File =>
  new File(['PK-export'], name, { type: 'application/zip' });

const importedPackage = (overrides: { sizeBytes?: number } = {}): HelpManualImportResult => {
  const file = new File(['PK-package'], 'ManualAlumno.zip', { type: 'application/zip' });
  return {
    ok: true,
    package: {
      file,
      sizeBytes: overrides.sizeBytes ?? file.size,
      preview: {
        areas: 5,
        features: 75,
        featuresWithoutNumber: 15,
        images: 9,
        problems: [{ code: 'FEATURE_NUMBER_MISSING', detail: 'Roadmap del curso' }],
      },
    },
  };
};

/** Lets the pending conversion promise settle and the view refresh. */
async function settle(fixture: ComponentFixture<unknown>): Promise<void> {
  await fixture.whenStable();
  fixture.detectChanges();
}

const pdfFile = (name: string, size: number): File => {
  const content = '%PDF-1.4 fake content'.padEnd(size, ' ');
  return new File([content], name, { type: 'application/pdf' });
};

const bigPdfFile = (): File =>
  new File(['x'.repeat(51 * 1024 * 1024)], 'grande.pdf', { type: 'application/pdf' });

interface Internals {
  open: WritableSignal<boolean>;
  selectedAudience: WritableSignal<HelpManualAudience>;
  selectedFile: WritableSignal<File | null>;
  uploading: WritableSignal<boolean>;
  fileError: WritableSignal<string | null>;
  uploadError: WritableSignal<string | null>;
  dragging: WritableSignal<boolean>;
  audienceOptions: () => { value: HelpManualAudience; label: string }[];
  audienceDisplayName: (audience: HelpManualAudience) => string;
  pickFile: (file: File) => void;
  converting: () => boolean;
  canUpload: () => boolean;
  zipPackage: () => unknown;
  chooseAnother: () => void;
  previewSelected: () => void;
  upload: () => void;
  onDragOver: (event: Event) => void;
  onDragLeave: () => void;
  onDrop: (event: DragEvent) => void;
  uploadRequested: {
    emit: (request: { file: File; audience: HelpManualAudience }) => void;
    subscribe: (listener: (request: { file: File; audience: HelpManualAudience }) => void) => void;
  };
  previewRequested: {
    emit: (file: File) => void;
    subscribe: (listener: (file: File) => void) => void;
  };
}

describe('HelpManualUploadModalComponent', () => {
  let fixture: ComponentFixture<HelpManualUploadModalComponent>;

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [HelpManualUploadModalComponent],
      providers: [provideSpanishI18n(), { provide: HELP_MANUAL_ZIP_IMPORTER, useValue: importer }],
    });
    fixture = TestBed.createComponent(HelpManualUploadModalComponent);
    fixture.componentRef.setInput('audience', 'STUDENT');
    fixture.detectChanges();
  });

  function root(): HTMLElement {
    return fixture.nativeElement as HTMLElement;
  }

  /** Disabled state of the audience selector. */
  function selectDisabled(): boolean {
    const select = fixture.debugElement.query(By.css('generic-select'))
      .componentInstance as GenericSelect;
    return select.disabled();
  }

  function internals(): Internals {
    return fixture.componentInstance as unknown as Internals;
  }

  it('ofrece las cuatro audiencias y deja cambiar la seleccionada', () => {
    const instance = internals();
    const options = instance.audienceOptions();
    expect(options.map(option => option.value)).toEqual(HELP_MANUAL_AUDIENCES);
    expect(options.map(option => option.label)).toEqual([
      'Alumnos',
      'Docentes',
      'Gestores',
      'Administradores',
    ]);
    expect(instance.selectedAudience()).toBe('STUDENT');
    instance.selectedAudience.set('GESTOR');
    expect(instance.selectedAudience()).toBe('GESTOR');
  });

  it('acepta un PDF válido y lo muestra con nombre, tamaño y listo para subir', () => {
    const instance = internals();
    const file = pdfFile('manual.pdf', 2_400_000);
    instance.pickFile(file);
    expect(instance.selectedFile()?.name).toBe('manual.pdf');
    expect(instance.fileError()).toBeNull();
    instance.open.set(true);
    fixture.detectChanges();
    expect(root().textContent).toContain('manual.pdf');
    expect(root().textContent).toContain('2.3 MB');
    expect(root().textContent).toContain('Listo para subir');
  });

  it('rechaza un archivo que no es PDF', () => {
    const instance = internals();
    const file = new File(['texto'], 'nota.txt', { type: 'text/plain' });
    instance.pickFile(file);
    expect(instance.selectedFile()).toBeNull();
    expect(instance.fileError()).toBe('El archivo tiene que ser un PDF o un ZIP de Google Docs.');
  });

  it('rechaza un PDF que supera los 25 MB', () => {
    const instance = internals();
    const file = bigPdfFile();
    instance.pickFile(file);
    expect(instance.selectedFile()).toBeNull();
    expect(instance.fileError()).toBe('El PDF supera los 25 MB. Elegí un archivo más liviano.');
  });

  it('descartar el archivo vuelve al estado inicial', () => {
    const instance = internals();
    instance.pickFile(pdfFile('manual.pdf', 1_000));
    instance.chooseAnother();
    expect(instance.selectedFile()).toBeNull();
    expect(instance.fileError()).toBeNull();
  });

  it('emitir la petición de subida con el archivo y la audiencia seleccionada', () => {
    const instance = internals();
    const requests: { file: File; audience: HelpManualAudience }[] = [];
    instance.uploadRequested.subscribe(request => requests.push(request));
    const file = pdfFile('manual.pdf', 1_000);
    instance.pickFile(file);
    instance.selectedAudience.set('ADMIN');
    instance.upload();
    expect(requests).toEqual([{ file, audience: 'ADMIN' }]);
  });

  it('al actualizar muestra la audiencia del manual y no deja cambiarla', () => {
    const instance = internals();
    fixture.componentRef.setInput('audience', 'PROFESSOR');
    fixture.componentRef.setInput('audienceLocked', true);
    instance.open.set(true);
    fixture.detectChanges();
    expect(instance.selectedAudience()).toBe('PROFESSOR');
    expect(selectDisabled()).toBe(true);
    const requests: { file: File; audience: HelpManualAudience }[] = [];
    instance.uploadRequested.subscribe(request => requests.push(request));
    const file = pdfFile('manual.pdf', 1_000);
    instance.pickFile(file);
    instance.selectedAudience.set('ADMIN');
    instance.upload();
    expect(requests).toEqual([{ file, audience: 'PROFESSOR' }]);
  });

  it('al subir un manual nuevo deja elegir la audiencia', () => {
    internals().open.set(true);
    fixture.detectChanges();
    expect(selectDisabled()).toBe(false);
  });

  it('no emite nada si no hay archivo elegido', () => {
    const instance = internals();
    const requests: unknown[] = [];
    instance.uploadRequested.subscribe(() => requests.push('emitió'));
    instance.upload();
    expect(requests).toEqual([]);
  });

  it('muestra el error de subida y no permite cerrar mientras sube', () => {
    const instance = internals();
    fixture.componentRef.setInput('uploadError', 'Ya hay una carga en curso para esta audiencia');
    fixture.componentRef.setInput('uploading', true);
    instance.open.set(true);
    fixture.detectChanges();
    expect(root().textContent).toContain('Ya hay una carga en curso para esta audiencia');
    expect(instance.uploading()).toBe(true);
  });

  it('el arrastre sobre la zona activa y desactiva el estado de soltar', () => {
    const instance = internals();
    instance.onDragOver({ preventDefault: () => undefined } as unknown as Event);
    expect(instance.dragging()).toBe(true);
    instance.onDragLeave();
    expect(instance.dragging()).toBe(false);
  });

  it('al soltar un PDF lo elige', () => {
    const instance = internals();
    const file = pdfFile('manual.pdf', 1_000);
    const event = {
      preventDefault: () => undefined,
      dataTransfer: { files: [file] },
    } as unknown as DragEvent;
    instance.onDrop(event);
    expect(instance.selectedFile()?.name).toBe('manual.pdf');
  });

  describe('ZIP de Google Docs', () => {
    beforeEach(() => importer.mockReset());

    async function pickZip(file: File = zipFile()): Promise<void> {
      const instance = internals();
      instance.open.set(true);
      instance.pickFile(file);
      fixture.detectChanges();
      await settle(fixture);
    }

    it('convierte el ZIP, muestra la vista previa y recién ahí habilita confirmar', async () => {
      let finish: (value: HelpManualImportResult) => void = () => undefined;
      importer.mockReturnValue(new Promise(resolve => (finish = resolve)));
      const instance = internals();
      instance.open.set(true);
      instance.pickFile(zipFile());
      fixture.detectChanges();

      expect(instance.converting()).toBe(true);
      expect(root().textContent).toContain('Convirtiendo el ZIP de Google Docs');
      expect(instance.canUpload()).toBe(false);

      finish(importedPackage());
      await settle(fixture);

      expect(instance.converting()).toBe(false);
      expect(instance.canUpload()).toBe(true);
      const text = root().textContent ?? '';
      expect(text).toContain('Esto se va a publicar');
      expect(text).toContain('5 áreas');
      expect(text).toContain('75 funcionalidades');
      expect(text).toContain('9 imágenes');
      expect(text).toContain('15 sin número');
      expect(text).toContain('Avisos de la conversión (1)');
    });

    it('al confirmar emite el paquete convertido, no el ZIP original, con la audiencia', async () => {
      const result = importedPackage();
      importer.mockResolvedValue(result);
      const requests: { file: File; audience: HelpManualAudience }[] = [];
      internals().uploadRequested.subscribe(request => requests.push(request));
      await pickZip();
      internals().selectedAudience.set('PROFESSOR');
      internals().upload();

      expect(requests).toHaveLength(1);
      expect(requests[0].file).toBe(result.ok ? result.package.file : null);
      expect(requests[0].audience).toBe('PROFESSOR');
    });

    it('un ZIP que no es de Docs se rechaza con un mensaje claro y no se sube nada', async () => {
      importer.mockResolvedValue({ ok: false, error: { code: 'EXPORT_WITHOUT_HTML' } });
      const requests: unknown[] = [];
      internals().uploadRequested.subscribe(request => requests.push(request));
      await pickZip();

      expect(internals().selectedFile()).toBeNull();
      expect(internals().fileError()).toContain('no es una exportación de Google Docs');
      expect(internals().canUpload()).toBe(false);
      internals().upload();
      expect(requests).toEqual([]);
    });

    it('un navegador sin soporte se rechaza con su propio mensaje', async () => {
      importer.mockResolvedValue({ ok: false, error: { code: 'WEBP_UNAVAILABLE' } });
      await pickZip();
      expect(internals().fileError()).toContain('no puede convertir las imágenes a WebP');
    });

    it('un paquete de más de 25 MB se rechaza y no se sube nada', async () => {
      importer.mockResolvedValue(importedPackage({ sizeBytes: 26 * 1024 * 1024 }));
      await pickZip();
      expect(internals().selectedFile()).toBeNull();
      expect(internals().fileError()).toContain('supera los 25 MB');
      expect(internals().canUpload()).toBe(false);
    });

    it('un código de error que no conoce se rechaza con el mensaje genérico', async () => {
      importer.mockResolvedValue({
        ok: false,
        error: { code: 'SOMETHING_NEW' as unknown as 'ZIP_CORRUPT' },
      });
      await pickZip();
      expect(internals().selectedFile()).toBeNull();
      expect(internals().fileError()).toContain('No pudimos convertir el archivo');
    });

    it('no ofrece Vista previa para un ZIP, sí para un PDF', async () => {
      importer.mockResolvedValue(importedPackage());
      await pickZip();
      const labels = (): string[] =>
        Array.from(root().querySelectorAll('generic-button')).map(b =>
          (b.textContent ?? '').trim(),
        );
      expect(labels()).not.toContain('Vista previa');

      internals().chooseAnother();
      internals().pickFile(pdfFile('manual.pdf', 1_000));
      fixture.detectChanges();
      expect(labels()).toContain('Vista previa');
    });

    it('descarta la respuesta de una conversión que ya se reemplazó', async () => {
      let finish: (value: HelpManualImportResult) => void = () => undefined;
      importer.mockReturnValue(new Promise(resolve => (finish = resolve)));
      const instance = internals();
      instance.pickFile(zipFile());
      instance.chooseAnother();
      instance.pickFile(pdfFile('manual.pdf', 1_000));
      finish(importedPackage());
      await settle(fixture);

      expect(instance.selectedFile()?.name).toBe('manual.pdf');
      expect(instance.zipPackage()).toBeNull();
    });

    it('muestra el progreso de la subida', () => {
      fixture.componentRef.setInput('uploading', true);
      fixture.componentRef.setInput('uploadProgress', 40);
      internals().open.set(true);
      fixture.detectChanges();
      expect(root().querySelector('generic-progress')).not.toBeNull();
      expect(root().textContent).toContain('Enviando el archivo… 40 %');

      fixture.componentRef.setInput('uploadProgress', 100);
      fixture.detectChanges();
      expect(root().textContent).toContain('El servidor lo está validando');
    });
  });

  it('traps the focus of its modal through OverlayFocusDirective', () => {
    expect(fixture.debugElement.query(By.directive(OverlayFocusDirective))).not.toBeNull();
  });
});
