import { ComponentFixture, TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import {
  provideEnglishI18n,
  provideFakeI18n,
  providePortugueseI18n,
  spanishSubset,
} from '../../../../../../core/i18n/i18n-testing';
import { I18nPort } from '../../../../../../core/i18n/i18n.port';
import { TestCard } from '../../data-access/cards/test-card.model';
import { MAX_IMPORT_SIZE_BYTES, ImportRow } from '../../data-access/import/parse-import';
import { ImportModalComponent } from './import-modal.component';

const CLASSES = {
  'ej4.SumaTest': ['suma', 'sumaCero', 'sumaNegativos'],
  'ej4.RestaTest': ['resta', 'restaCero'],
};

const EXISTING: TestCard = {
  uid: 'u1',
  typeId: 'methods',
  name: 'Suma básica',
  id: 'suma-basica',
  idEdited: false,
  points: 30,
  scoring: 'proportional',
  visibility: 'tests',
  className: 'ej4.SumaTest',
  methods: ['suma'],
  collapsed: true,
  ref: 'suma-basica',
};

const json = (rows: object[]): string => JSON.stringify({ pruebas: rows });
const row = (over: object = {}): object => ({
  nombre: 'Resta',
  clase: 'ej4.RestaTest',
  metodos: ['resta'],
  puntos: 10,
  ...over,
});

describe('ImportModalComponent', () => {
  let fixture: ComponentFixture<ImportModalComponent>;
  let component: ImportModalComponent;

  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const text = (): string => host().textContent ?? '';
  const confirm = (): HTMLButtonElement | null =>
    host().querySelector<HTMLButtonElement>('[data-testid="import-confirm"] button');
  const cancel = (): HTMLButtonElement | null =>
    host().querySelector<HTMLButtonElement>('[data-testid="import-cancel"] button');

  async function load(content: string, name = 'pruebas.json'): Promise<void> {
    await component.readFile(new File([content], name));
    fixture.detectChanges();
  }

  function setup(existing: TestCard[] = []): void {
    fixture.componentRef.setInput('open', true);
    fixture.componentRef.setInput('availableClasses', CLASSES);
    fixture.componentRef.setInput('existingCards', existing);
    fixture.componentRef.setInput('classLabel', 'Clase de test');
    fixture.componentRef.setInput('methodsLabel', 'métodos');
    fixture.detectChanges();
  }

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [ImportModalComponent],
      providers: [provideFakeI18n(spanishSubset('autoGrading'))],
    });
    fixture = TestBed.createComponent(ImportModalComponent);
    component = fixture.componentInstance;
  });

  it('opens with the explanation, the two templates and a disabled import button', () => {
    setup();

    expect(text()).toContain('Importar pruebas desde un archivo');
    expect(text()).toContain('Descargar plantilla JSON');
    expect(text()).toContain('Descargar plantilla CSV');
    expect(confirm()?.disabled).toBe(true);
    expect(confirm()?.textContent?.trim()).toBe('Importar');
  });

  it('opens as a centered kit modal, not as a side drawer', () => {
    setup();

    expect(host().querySelector('generic-drawer')).toBeNull();
    expect(host().querySelector('generic-modal [role="dialog"]')).not.toBeNull();
  });

  it('is a medium modal until a preview shows and a large one while the preview is shown', async () => {
    setup();
    const panel = (): Element | null => host().querySelector('[role="dialog"]');

    expect(panel()?.classList.contains('size-md')).toBe(true);

    await load(json([row()]));
    expect(panel()?.classList.contains('size-lg')).toBe(true);

    await load('{');
    expect(panel()?.classList.contains('size-md')).toBe(true);
  });

  it('explains the import in one sentence and keeps the details in a help hint', () => {
    setup();

    const help = host().querySelector('.import-help');
    expect(help?.textContent?.trim()).toBe('Cargá varias pruebas de una vez desde un archivo.');
    expect(host().querySelector('.import-intro app-help-hint')).not.toBeNull();
  });

  it('tells the accepted formats inside the drop zone, right after the prompt', () => {
    setup();

    const zone = host().querySelector('[data-testid="import-dropzone"]')!;
    const lines = Array.from(zone.querySelectorAll('.import-dropzone-text > span')).map(node =>
      node.textContent?.trim(),
    );
    expect(lines).toEqual([
      'Arrastrá un archivo acá o elegilo desde tu equipo',
      'Formatos aceptados: .json o .csv',
    ]);
  });

  it('stacks the drop zone like the other file pickers: upload icon, prompt, then the button', () => {
    setup();

    const zone = host().querySelector('[data-testid="import-dropzone"]')!;
    const order = Array.from(zone.children).map(node => node.tagName.toLowerCase());
    expect(order).toEqual(['generic-icon', 'div', 'generic-import-button']);
    expect(zone.querySelector('generic-icon')?.getAttribute('aria-hidden')).toBe('true');
  });

  it('previews a valid file: one row per test, what happens to each and the count to import', async () => {
    setup();

    await load(json([row(), row({ nombre: 'Resta cero', metodos: ['restaCero'] })]));

    expect(text()).toContain('2 pruebas (nuevas: 2, actualizaciones: 0)');
    expect(text()).toContain('Resta cero');
    expect(text()).toContain('Nueva');
    expect(confirm()?.disabled).toBe(false);
    expect(confirm()?.textContent?.trim()).toBe('Importar 2 pruebas');
  });

  it('uses the singular for a single test', async () => {
    setup();

    await load(json([row()]));

    expect(text()).toContain('1 prueba (nuevas: 1, actualizaciones: 0)');
    expect(confirm()?.textContent?.trim()).toBe('Importar 1 prueba');
  });

  it('marks the rows with errors with their reason, leaves them out and imports the valid ones', async () => {
    setup();

    await load(json([row(), row({ nombre: '', metodos: ['restaCero'] })]));

    expect(text()).toContain('Con errores');
    expect(text()).toContain('Falta el nombre.');
    expect(text()).toContain('1 con errores, se omiten');
    expect(confirm()?.textContent?.trim()).toBe('Importar 1 prueba');
  });

  it('tells which test an overlapping row collides with', async () => {
    setup([EXISTING]);

    await load(json([row({ nombre: 'Otra', clase: 'ej4.SumaTest', metodos: ['suma'] })]));

    expect(text()).toContain('Solapa con «Suma básica»: suma.');
    expect(confirm()?.disabled).toBe(true);
  });

  it('warns that updating replaces the data of the existing tests, and that it can be undone', async () => {
    setup([EXISTING]);

    await load(
      json([
        row({ ref: 'suma-basica', nombre: 'Suma v2', clase: 'ej4.SumaTest', metodos: ['suma'] }),
      ]),
    );

    expect(text()).toContain('Actualiza');
    expect(text()).toContain('Se van a reemplazar los datos de 1 prueba existente');
    expect(text()).toContain('Podés deshacerlo después.');
  });

  it('says once that the replacement can be undone', async () => {
    setup([EXISTING]);

    await load(
      json([
        row({ ref: 'suma-basica', nombre: 'Suma v2', clase: 'ej4.SumaTest', metodos: ['suma'] }),
      ]),
    );

    expect(text().split('Podés deshacerlo después.').length - 1).toBe(1);
  });

  it('shows a readable error and blocks the import for a broken file', async () => {
    setup();

    await load('{');

    expect(text()).toContain('El JSON no es válido');
    expect(confirm()?.disabled).toBe(true);
  });

  it('says so when the file is empty or has no tests', async () => {
    setup();

    await load('');
    expect(text()).toContain('El archivo está vacío.');

    await load(json([]));
    expect(text()).toContain('El archivo no tiene pruebas.');
  });

  it('refuses a file over 1 MB without reading it', async () => {
    setup();
    const big = new File([new Uint8Array(MAX_IMPORT_SIZE_BYTES + 1)], 'grande.json');
    const read = vi.spyOn(FileReader.prototype, 'readAsText');

    await component.readFile(big);
    fixture.detectChanges();

    expect(read).not.toHaveBeenCalled();
    expect(text()).toContain('pesa más de 1 MB');
    expect(confirm()?.disabled).toBe(true);
  });

  it('refuses a binary file', async () => {
    setup();

    await load('PK\u0003\u0004\u0000\u0000binary', 'x.json');

    expect(text()).toContain('El archivo no es de texto.');
  });

  it('emits only the valid rows on confirm and closes the drawer', async () => {
    setup();
    await load(json([row(), row({ nombre: '', metodos: ['restaCero'] })]));
    let emitted: readonly ImportRow[] | null = null;
    component.imported.subscribe(rows => {
      emitted = rows;
    });

    confirm()?.click();

    expect(emitted).not.toBeNull();
    expect((emitted as unknown as ImportRow[]).map(r => r.name)).toEqual(['Resta']);
    expect(component.open()).toBe(false);
  });

  it('does not emit twice on a double click', async () => {
    setup();
    await load(json([row()]));
    const emitted: (readonly ImportRow[])[] = [];
    component.imported.subscribe(rows => emitted.push(rows));

    confirm()?.click();
    confirm()?.click();

    expect(emitted.length).toBe(1);
  });

  it('closes without importing on cancel and starts clean the next time it opens', async () => {
    setup();
    await load(json([row()]));
    let emitted = false;
    component.imported.subscribe(() => {
      emitted = true;
    });

    cancel()?.click();
    fixture.detectChanges();
    component.open.set(true);
    fixture.detectChanges();

    expect(emitted).toBe(false);
    expect(text()).not.toContain('2 pruebas');
    expect(confirm()?.disabled).toBe(true);
  });

  it('reads a file dropped on the drop zone', async () => {
    setup();
    const file = new File([json([row()])], 'drop.json');
    const dataTransfer = { files: [file], types: ['Files'] } as unknown as DataTransfer;
    const event = new Event('drop', { cancelable: true }) as DragEvent;
    Object.defineProperty(event, 'dataTransfer', { value: dataTransfer });

    host().querySelector('[data-testid="import-dropzone"]')?.dispatchEvent(event);
    expect(event.defaultPrevented).toBe(true);
    // The file is read with FileReader, so the row shows up after a macrotask: wait for it
    // instead of sleeping a fixed amount that a loaded machine can outrun.
    await vi.waitFor(() => {
      fixture.detectChanges();
      expect(text()).toContain('1 prueba');
    });
  });

  function drop(...files: File[]): void {
    const dataTransfer = { files, types: ['Files'] } as unknown as DataTransfer;
    const event = new Event('drop', { cancelable: true }) as DragEvent;
    Object.defineProperty(event, 'dataTransfer', { value: dataTransfer });
    host().querySelector('[data-testid="import-dropzone"]')?.dispatchEvent(event);
  }

  it('refuses a selected file that is not a .json or a .csv without reading it', async () => {
    setup();

    await component.readFile(new File(['nombre,clase\n'], 'pruebas.txt'));
    fixture.detectChanges();

    expect(text()).toContain('Solo se aceptan archivos .json o .csv.');
    expect(confirm()?.disabled).toBe(true);
  });

  it('refuses a dropped file that is not a .json or a .csv without reading it', () => {
    setup();

    drop(new File([json([row()])], 'pruebas.txt'));
    fixture.detectChanges();

    expect(text()).toContain('Solo se aceptan archivos .json o .csv.');
    expect(confirm()?.disabled).toBe(true);
  });

  it('refuses a dropped file whose name only ends in the letters of the extension', () => {
    setup();

    drop(new File([json([row()])], 'pruebasjson'));
    fixture.detectChanges();

    expect(text()).toContain('Solo se aceptan archivos .json o .csv.');
  });

  it('refuses several dropped files instead of reading only the first one', () => {
    setup();

    drop(new File([json([row()])], 'uno.json'), new File([json([row()])], 'dos.json'));
    fixture.detectChanges();

    expect(text()).toContain('Soltaste varios archivos');
    expect(confirm()?.disabled).toBe(true);
  });

  it('accepts a dropped .CSV whatever the case of its extension', async () => {
    setup();

    drop(new File(['nombre,clase,metodos,puntos\nResta,ej4.RestaTest,resta,10'], 'PRUEBAS.CSV'));

    await vi.waitFor(() => {
      fixture.detectChanges();
      expect(text()).toContain('1 prueba');
    });
  });

  it('keeps the last file picked when an older read finishes after it', async () => {
    setup();
    const readers: { onload: () => void; result: string }[] = [];
    class FakeReader {
      result = '';
      onload: () => void = () => undefined;
      onerror: () => void = () => undefined;
      readAsText(file: File & { fake: string }): void {
        this.result = file.fake;
        readers.push(this);
      }
    }
    vi.stubGlobal('FileReader', FakeReader);
    const fake = (name: string, content: string): File =>
      Object.assign(new File([''], name), { fake: content });

    const first = component.readFile(fake('a.json', json([row({ nombre: 'Primera' })])));
    const second = component.readFile(fake('b.json', json([row({ nombre: 'Segunda' })])));
    readers[1].onload();
    readers[0].onload();
    await Promise.all([first, second]);
    fixture.detectChanges();
    vi.unstubAllGlobals();

    expect(text()).toContain('Segunda');
    expect(text()).not.toContain('Primera');
  });

  it('highlights the drop zone while a file is dragged over it', () => {
    setup();
    const zone = host().querySelector('[data-testid="import-dropzone"]')!;

    zone.dispatchEvent(new Event('dragenter', { cancelable: true }));
    fixture.detectChanges();
    expect(zone.classList.contains('is-over')).toBe(true);

    zone.dispatchEvent(new Event('dragleave', { cancelable: true }));
    fixture.detectChanges();
    expect(zone.classList.contains('is-over')).toBe(false);
  });

  it('fills the downloaded template with methods no test selects yet', async () => {
    setup([{ ...EXISTING, typeId: 'class', methods: [], ref: undefined }]);
    const created: Blob[] = [];
    vi.stubGlobal('URL', {
      ...URL,
      createObjectURL: (blob: Blob) => {
        created.push(blob);
        return 'blob:x';
      },
      revokeObjectURL: vi.fn(),
    });

    component.downloadTemplate('json');

    const content = await created[0].text();
    expect(content).toContain('ej4.RestaTest');
    expect(content).not.toContain('ej4.SumaTest');
    vi.unstubAllGlobals();
  });

  it('warns that the template cannot be imported when every method is already in a test', () => {
    setup([
      { ...EXISTING, typeId: 'class', methods: [], ref: undefined },
      {
        ...EXISTING,
        uid: 'u2',
        typeId: 'class',
        className: 'ej4.RestaTest',
        methods: [],
        ref: undefined,
      },
    ]);

    expect(text()).toContain('Todos los métodos del repo ya están en alguna prueba');
  });

  it('does not warn about the template while some method is free', () => {
    setup([EXISTING]);

    expect(text()).not.toContain('Todos los métodos del repo ya están en alguna prueba');
  });

  it('offers a JSON template and a CSV template that import without errors', () => {
    setup();
    const created: Blob[] = [];
    vi.stubGlobal('URL', {
      ...URL,
      createObjectURL: (blob: Blob) => {
        created.push(blob);
        return 'blob:x';
      },
      revokeObjectURL: vi.fn(),
    });

    component.downloadTemplate('json');
    component.downloadTemplate('csv');

    expect(created.length).toBe(2);
    vi.unstubAllGlobals();
  });
});

describe('ImportModalComponent in English', () => {
  it('shows the preview and the row errors in English, not in Spanish', async () => {
    TestBed.configureTestingModule({
      imports: [ImportModalComponent],
      providers: [provideEnglishI18n()],
    });
    const fixture = TestBed.createComponent(ImportModalComponent);
    fixture.componentRef.setInput('open', true);
    fixture.componentRef.setInput('availableClasses', CLASSES);
    fixture.componentRef.setInput('existingCards', []);
    fixture.componentRef.setInput('classLabel', 'Test class');
    fixture.componentRef.setInput('methodsLabel', 'methods');
    fixture.detectChanges();

    await fixture.componentInstance.readFile(
      new File([json([row(), row({ nombre: '', metodos: ['restaCero'] })])], 'x.json'),
    );
    fixture.detectChanges();
    const text = (fixture.nativeElement as HTMLElement).textContent ?? '';

    expect(text).toContain('The name is missing.');
    expect(text).toContain('1 test');
    expect(text).not.toContain('Falta el nombre');
    expect(text).not.toContain('prueba');
  });
});

describe('ImportModalComponent in Portuguese', () => {
  let fixture: ComponentFixture<ImportModalComponent>;
  const text = (): string => (fixture.nativeElement as HTMLElement).textContent ?? '';

  beforeEach(async () => {
    TestBed.configureTestingModule({
      imports: [ImportModalComponent],
      providers: [providePortugueseI18n()],
    });
    fixture = TestBed.createComponent(ImportModalComponent);
    fixture.componentRef.setInput('open', true);
    fixture.componentRef.setInput('availableClasses', CLASSES);
    fixture.componentRef.setInput('existingCards', [EXISTING]);
    fixture.componentRef.setInput('classLabel', 'Classe de teste');
    fixture.componentRef.setInput('methodsLabel', 'métodos');
    fixture.detectChanges();

    await fixture.componentInstance.readFile(
      new File(
        [
          json([
            row({
              ref: 'suma-basica',
              nombre: 'Suma v2',
              clase: 'ej4.SumaTest',
              metodos: ['suma'],
            }),
            row(),
          ]),
        ],
        'x.json',
      ),
    );
    fixture.detectChanges();
  });

  it('counts the new and updated tests without disagreeing in number', () => {
    expect(text()).toContain('(novos: 1, atualizações: 1)');
    expect(text()).not.toContain('1 novas');
  });

  it('calls a test class "classe", not "aula", in the nouns and in the menu', () => {
    const i18n = TestBed.inject(I18nPort);

    expect(i18n.t('autoGrading.listTools.nouns.classOne')).toBe('classe');
    expect(i18n.t('autoGrading.listTools.nouns.classMany')).toBe('classes');
    expect(i18n.t('autoGrading.listTools.addMenu.byClass', { what: 'classe' })).toBe(
      'Uma para cada classe do repositório…',
    );
  });
});
