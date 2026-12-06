import { TestBed, ComponentFixture } from '@angular/core/testing';
import { provideRouter } from '@angular/router';

import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { RegionalFormatService } from '../../../../../core/format';
import { provideFakeI18n } from '../../../../../core/i18n/i18n-testing';
import {
  ChallengeVariantRow,
  VariantsLoadState,
} from '../../data-access/challenge-variants.models';
import { ChallengeVariantsPanelComponent } from './challenge-variants-panel.component';

const DICTIONARY: Record<string, string> = {
  'challengeVariants.base': 'Base',
  'challengeVariants.variantNumber': 'Variante {{ number }}',
  'challengeVariants.status.PROVISIONING': 'Creándose',
  'challengeVariants.status.READY': 'Lista',
  'challengeVariants.status.FAILED': 'Falló',
  'challengeVariants.failure.withCode': 'No se pudo crear (código {{ code }}).',
  'challengeVariants.failure.withoutCode': 'No se pudo crear y no se informó el motivo.',
  'challengeVariants.failure.retryable': 'Podés reintentar.',
  'challengeVariants.failure.final': 'Consultá con soporte.',
  'challengeVariants.add': 'Agregar variante',
  'challengeVariants.adding': 'Agregando variante…',
  'challengeVariants.addBlocked.baseNotReady': 'La base todavía se está creando.',
  'challengeVariants.addBlocked.readOnly': 'Solo lectura.',
  'challengeVariants.caption': 'Variantes del desafío',
  'challengeVariants.edit': 'Editar contenido',
  'challengeVariants.editAria': 'Editar el contenido de {{ label }}',
  'challengeVariants.retry': 'Reintentar',
  'challengeVariants.retryAria': 'Reintentar la creación de {{ label }}',
  'challengeVariants.provisioningTitle': 'Creando variante',
  'challengeVariants.loadError.title': 'No pudimos cargar las variantes',
  'challengeVariants.loadError.retry': 'Reintentar carga',
  'challengeVariants.notFound.title': 'Variantes no disponibles',
  'challengeVariants.actionError.forbidden': 'Sin permiso.',
  'challengeVariants.columns.label': 'Variante',
  'challengeVariants.columns.status': 'Estado',
  'challengeVariants.columns.created': 'Creada',
  'challengeVariants.columns.actions': 'Acciones',
};

const BASE: ChallengeVariantRow = {
  id: 'challenge-1',
  isBase: true,
  label: { kind: 'base' },
  name: null,
  provisioningStatus: 'READY',
  creationDatetime: '2026-10-30T12:00:00Z',
  retryable: false,
  errorCode: null,
};

const READY_VARIANT: ChallengeVariantRow = {
  id: 'variant-a',
  isBase: false,
  label: { kind: 'variant', number: 1 },
  name: null,
  provisioningStatus: 'READY',
  creationDatetime: '2026-10-30T12:05:00Z',
  retryable: false,
  errorCode: null,
};

const FAILED_VARIANT: ChallengeVariantRow = {
  id: 'variant-b',
  isBase: false,
  label: { kind: 'variant', number: 2 },
  name: null,
  provisioningStatus: 'FAILED',
  creationDatetime: '2026-10-30T12:10:00Z',
  retryable: true,
  errorCode: 'git-unavailable',
};

describe('ChallengeVariantsPanelComponent', () => {
  let fixture: ComponentFixture<ChallengeVariantsPanelComponent>;

  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const button = (text: string): HTMLButtonElement | undefined =>
    Array.from(host().querySelectorAll<HTMLButtonElement>('button')).find(item =>
      item.textContent?.includes(text),
    );

  const mount = (inputs: {
    rows?: ChallengeVariantRow[];
    loadState?: VariantsLoadState;
    addBlock?: 'read-only' | 'base-not-ready' | 'unsupported' | null;
    creating?: boolean;
    retryingId?: string | null;
    focusRowId?: string | null;
  }): void => {
    fixture = TestBed.createComponent(ChallengeVariantsPanelComponent);
    fixture.componentRef.setInput('rows', inputs.rows ?? [BASE, READY_VARIANT]);
    fixture.componentRef.setInput('loadState', inputs.loadState ?? 'ready');
    fixture.componentRef.setInput('addBlock', inputs.addBlock ?? null);
    fixture.componentRef.setInput('creating', inputs.creating ?? false);
    fixture.componentRef.setInput('retryingId', inputs.retryingId ?? null);
    fixture.componentRef.setInput('focusRowId', inputs.focusRowId ?? null);
    fixture.detectChanges();
  };

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        provideFakeI18n(DICTIONARY),
        {
          provide: RegionalFormatService,
          useValue: { dateTime: (value: unknown): string => `fmt ${String(value)}` },
        },
      ],
    });
  });

  afterEach(() => TestBed.resetTestingModule());

  it('names the base as the base and numbers the variants, with the state in words', () => {
    mount({ rows: [BASE, READY_VARIANT, FAILED_VARIANT] });

    const text = host().textContent ?? '';
    expect(text).toContain('Base');
    expect(text).toContain('Variante 1');
    expect(text).toContain('Variante 2');
    expect(text).toContain('Lista');
    expect(text).toContain('Falló');
  });

  it('shows the creation date through the regional format', () => {
    mount({ rows: [BASE, READY_VARIANT] });

    expect(host().textContent).toContain('fmt 2026-10-30T12:05:00Z');
  });

  it('links each variant to its own editor and offers no edit link for the base', () => {
    mount({ rows: [BASE, READY_VARIANT] });

    const links = Array.from(host().querySelectorAll<HTMLAnchorElement>('a'));
    expect(links).toHaveLength(1);
    expect(links[0].getAttribute('href')).toBe('/challenges/practical/edit/variant-a');
  });

  it('exposes the table with a caption and column headers', () => {
    mount({ rows: [BASE, READY_VARIANT] });

    expect(host().querySelector('table caption')?.textContent).toContain('Variantes del desafío');
    const headers = Array.from(host().querySelectorAll('th')).map(header =>
      header.textContent?.trim(),
    );
    expect(headers).toEqual(expect.arrayContaining(['Variante', 'Estado', 'Creada', 'Acciones']));
  });

  it('disables adding with the visible reason when the base is not ready', () => {
    mount({ addBlock: 'base-not-ready' });

    const add = button('Agregar variante');
    expect(add?.disabled).toBe(true);
    const reason = host().querySelector('#variants-add-reason');
    expect(reason?.textContent).toContain('La base todavía se está creando.');
    expect(add?.getAttribute('aria-describedby')).toBe('variants-add-reason');
  });

  it('disables adding for a read-only teacher and says why', () => {
    mount({ addBlock: 'read-only' });

    expect(button('Agregar variante')?.disabled).toBe(true);
    expect(host().textContent).toContain('Solo lectura.');
  });

  it('opens the name dialog instead of adding at once, and emits the typed name once confirmed', () => {
    mount({ addBlock: null });
    const requested = vi.fn();
    fixture.componentInstance.addRequested.subscribe(requested);

    button('Agregar variante')?.click();
    expect(requested).not.toHaveBeenCalled();
    expect(fixture.componentInstance.nameDialogOpen()).toBe(true);

    fixture.componentInstance.draftName.set('  Con recursión ');
    fixture.componentInstance.confirmAdd();

    expect(requested).toHaveBeenCalledExactlyOnceWith('Con recursión');
    expect(fixture.componentInstance.nameDialogOpen()).toBe(false);
  });

  it('emits an empty name when the dialog is confirmed without typing one', () => {
    mount({ addBlock: null });
    const requested = vi.fn();
    fixture.componentInstance.addRequested.subscribe(requested);

    fixture.componentInstance.openNameDialog();
    fixture.componentInstance.confirmAdd();

    expect(requested).toHaveBeenCalledExactlyOnceWith('');
  });

  it('starts every dialog with an empty name and cancelling emits nothing', () => {
    mount({ addBlock: null });
    const requested = vi.fn();
    fixture.componentInstance.addRequested.subscribe(requested);

    fixture.componentInstance.openNameDialog();
    fixture.componentInstance.draftName.set('Borrador');
    fixture.componentInstance.closeNameDialog();
    fixture.componentInstance.openNameDialog();

    expect(fixture.componentInstance.draftName()).toBe('');
    expect(requested).not.toHaveBeenCalled();
  });

  it('shows the adding state while the request runs', () => {
    mount({ addBlock: null });

    fixture.componentRef.setInput('creating', true);
    fixture.detectChanges();
    expect(button('Agregando variante')?.disabled).toBe(true);
    expect(host().querySelector('#variants-add-reason')).toBeNull();
  });

  it('shows the name of a named variant instead of its number', () => {
    mount({ rows: [BASE, { ...READY_VARIANT, name: 'Con recursión' }] });

    const text = host().textContent ?? '';
    expect(text).toContain('Con recursión');
    expect(text).not.toContain('Variante 1');
  });

  it('shows a provisioning notice in a polite status region while a row is being created', () => {
    mount({
      rows: [BASE, { ...READY_VARIANT, id: 'variant-new', provisioningStatus: 'PROVISIONING' }],
    });

    const region = host().querySelector('[role="status"][aria-live="polite"]');
    expect(region?.textContent).toContain('Creando variante');
    expect(host().textContent).toContain('Creándose');
  });

  it('offers a retry only for a FAILED row that can be retried, and emits its id', () => {
    mount({ rows: [BASE, FAILED_VARIANT] });
    const retried = vi.fn();
    fixture.componentInstance.retryRequested.subscribe(retried);

    button('Reintentar')?.click();
    expect(retried).toHaveBeenCalledWith('variant-b');
  });

  it('says why a row failed, with the code when there is one, and what to do next', () => {
    mount({ rows: [BASE, FAILED_VARIANT] });
    expect(host().querySelector('.variant-reason')?.textContent).toContain(
      'No se pudo crear (código git-unavailable). Podés reintentar.',
    );
  });

  it('says the reason was not reported when the failed row has no code, and points to support when it is final', () => {
    mount({ rows: [BASE, { ...FAILED_VARIANT, errorCode: null, retryable: false }] });
    expect(host().querySelector('.variant-reason')?.textContent).toContain(
      'No se pudo crear y no se informó el motivo. Consultá con soporte.',
    );
  });

  it('gives no reason to a row that did not fail', () => {
    mount({ rows: [BASE, READY_VARIANT] });
    expect(host().querySelector('.variant-reason')).toBeNull();
  });

  it('hides the retry when the failure cannot be retried', () => {
    mount({ rows: [BASE, { ...FAILED_VARIANT, retryable: false }] });

    expect(button('Reintentar')).toBeUndefined();
  });

  it('moves focus once to the edit link of the row the page names', () => {
    mount({ rows: [BASE, READY_VARIANT] });

    fixture.componentRef.setInput('focusRowId', 'variant-a');
    fixture.detectChanges();
    TestBed.tick();

    expect(document.activeElement).toBe(host().querySelector('[data-variant-focus="variant-a"]'));
  });

  it('shows the loading state as busy with a labelled spinner', () => {
    mount({ rows: [], loadState: 'loading' });

    const section = host().querySelector('section');
    expect(section?.getAttribute('aria-busy')).toBe('true');
    expect(host().querySelector('generic-spinner')).not.toBeNull();
    expect(host().querySelector('table')).toBeNull();
  });

  it('shows a load error as an alert with a retry that asks the page to reload', () => {
    mount({ rows: [], loadState: 'error' });
    const reloaded = vi.fn();
    fixture.componentInstance.reloadRequested.subscribe(reloaded);

    const alert = host().querySelector('[role="alert"]');
    expect(alert?.textContent).toContain('No pudimos cargar las variantes');
    button('Reintentar carga')?.click();
    expect(reloaded).toHaveBeenCalledTimes(1);
  });

  it('shows a missing challenge as an alert without a retry', () => {
    mount({ rows: [], loadState: 'not-found' });

    expect(host().querySelector('[role="alert"]')?.textContent).toContain(
      'Variantes no disponibles',
    );
    expect(button('Reintentar carga')).toBeUndefined();
  });

  it('shows a failed action as an alert with its own text', () => {
    mount({});
    fixture.componentRef.setInput('actionError', 'forbidden');
    fixture.detectChanges();

    expect(host().querySelector('[role="alert"]')?.textContent).toContain('Sin permiso.');
  });
});
