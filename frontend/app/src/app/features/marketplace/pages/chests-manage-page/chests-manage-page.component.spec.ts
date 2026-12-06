import { HttpErrorResponse } from '@angular/common/http';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { Router, provideRouter } from '@angular/router';

import { Observable, Subject } from 'rxjs';
import { expect, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { PermissionsService } from '../../../../core/services/permissions.service';
import { ToastService } from '../../../../core/services/toast.service';
import { courseMarketContextDouble } from '../../../../testing/course-market-context.testing';
import { ChestManageService, ChestPageQuery } from '../../data-access/chest-manage.service';
import { ChestPageResponse } from '../../data-access/chest.models';
import { ManageMarketFrameComponent } from '../../ui/manage-market-frame/manage-market-frame.component';
import { ChestManageCardComponent } from '../../ui/chest-manage-card/chest-manage-card.component';
import { ManageEditorDrawerComponent } from '../../ui/manage-editor-drawer/manage-editor-drawer.component';
import { ChestsManagePageComponent } from './chests-manage-page.component';

const MOCK_PAGE: ChestPageResponse = {
  content: [
    {
      chestId: 1,
      courseId: 'C1',
      name: 'Cofre Novato',
      coinPrice: 100,
      status: 'PUBLISHED',
      showProbabilities: true,
      rarityWeights: { common: 60, rare: 25, epic: 12, legendary: 3 },
      prizes: [
        {
          prizeId: 10,
          rewardKind: 'ITEM',
          position: 0,
          rarity: 'COMMON',
          suggestedRarity: 'COMMON',
          probability: 100,
          sourceOfferId: 1,
          itemValue: 50,
          itemType: 'SHIELD',
          name: 'Escudo',
        },
      ],
      warnings: [],
      createdAt: '',
      updatedAt: '',
      version: 1,
    },
    {
      chestId: 2,
      courseId: 'C1',
      name: 'Cofre Maestro',
      coinPrice: 500,
      status: 'DRAFT',
      showProbabilities: true,
      rarityWeights: { common: 60, rare: 25, epic: 12, legendary: 3 },
      prizes: [],
      warnings: [],
      createdAt: '',
      updatedAt: '',
      version: 1,
    },
  ],
  page: {
    size: 6,
    totalElements: 2,
    totalPages: 1,
    number: 0,
  },
};

describe('ChestsManagePageComponent', () => {
  let fixture: ComponentFixture<ChestsManagePageComponent>;
  let mockChestsResource: {
    value: ReturnType<typeof signal<ChestPageResponse | undefined>>;
    isLoading: ReturnType<typeof signal<boolean>>;
    error: ReturnType<typeof signal<unknown>>;
    hasValue: () => boolean;
    reload: () => void;
  };

  beforeEach(async () => {
    mockChestsResource = {
      value: signal(MOCK_PAGE),
      isLoading: signal(false),
      error: signal(null),
      hasValue: (): boolean => mockChestsResource.value() !== undefined,
      reload: vi.fn(),
    };

    const mockChestService = {
      chests: vi.fn(() => mockChestsResource),
    };

    const mockPermissions = {
      can: vi.fn((perm: string) => perm === 'manageCourseCatalog'),
    };

    await TestBed.configureTestingModule({
      imports: [ChestsManagePageComponent],
      providers: [
        provideRouter([]),
        provideSpanishI18n(),
        { provide: ChestManageService, useValue: mockChestService },
        courseMarketContextDouble(signal(false), {
          name: signal('Curso de Prueba'),
        }),
        { provide: PermissionsService, useValue: mockPermissions },
      ],
    }).compileComponents();

    fixture = TestBed.createComponent(ChestsManagePageComponent);
    fixture.componentRef.setInput('courseId', 'C1');
    fixture.detectChanges();
  });

  afterEach(() => TestBed.resetTestingModule());

  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;

  it('handles card menu navigation in the page', () => {
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    const card = fixture.debugElement.query(By.directive(ChestManageCardComponent))
      .componentInstance as ChestManageCardComponent;
    card.pick({ id: 'viewDetail', label: 'View' });
    card.pick({ id: 'edit', label: 'Edit' });
    expect(navigate).toHaveBeenCalledTimes(2);
    expect(navigate).toHaveBeenNthCalledWith(1, ['/courses', 'C1', 'market', 'chests', 1]);
    expect(navigate).toHaveBeenNthCalledWith(2, ['/courses', 'C1', 'market', 'chests', 1, 'edit']);
  });

  it('renders the chests cards by default', () => {
    expect(host().textContent).toContain('Cofre Novato');
    expect(host().textContent).toContain('Cofre Maestro');
    expect(host().textContent).toContain('2 cofres');
  });

  it('keeps every server result and pagination available next to the server search', () => {
    mockChestsResource.value.set({
      ...MOCK_PAGE,
      page: { size: 12, totalElements: 13, totalPages: 2, number: 0 },
    });
    fixture.detectChanges();

    expect(host().textContent).toContain('Cofre Novato');
    expect(host().textContent).toContain('Cofre Maestro');
    expect(host().textContent).toContain('13 cofres');
    expect(host().querySelector('generic-search-field')).toBeTruthy();
    expect(host().querySelector('generic-pagination')).toBeTruthy();
  });

  it('asks for the size picked in each view, from the first page', () => {
    interface Paging {
      pageSizeOptions(): number[];
      pageSize(): number;
      setPageSize(size: number): void;
      onViewModeChange(mode: 'cards' | 'list'): void;
    }
    const page = fixture.componentInstance;
    const paging = page as unknown as Paging;
    expect(paging.pageSizeOptions()).toEqual([12, 24, 48]);
    expect(paging.pageSize()).toBe(12);
    page.page.set(2);

    paging.setPageSize(24);
    expect(paging.pageSize()).toBe(24);
    expect(page.page()).toBe(0);

    paging.onViewModeChange('list');
    expect(paging.pageSizeOptions()).toEqual([10, 20, 50]);
    expect(paging.pageSize()).toBe(10);
    paging.setPageSize(20);
    expect(paging.pageSize()).toBe(20);
  });

  it('shows empty state when no chests match filter', () => {
    fixture.componentInstance.selectedStatus.set('DEACTIVATED');
    mockChestsResource.value.set({
      content: [],
      page: { size: 6, totalElements: 0, totalPages: 0, number: 0 },
    });
    fixture.detectChanges();

    expect(host().textContent).toContain('No se encontraron cofres');
  });

  it('shows empty state when course has no chests', () => {
    mockChestsResource.value.set({
      content: [],
      page: { size: 6, totalElements: 0, totalPages: 0, number: 0 },
    });
    fixture.detectChanges();

    expect(host().textContent).toContain('No hay cofres creados');
    expect(host().textContent).toContain('Crear primer cofre');
  });
});

describe('ChestsManagePageComponent status actions (Taiga #14150)', () => {
  let fixture: ComponentFixture<ChestsManagePageComponent>;
  let resource: {
    value: ReturnType<typeof signal<ChestPageResponse | undefined>>;
    isLoading: ReturnType<typeof signal<boolean>>;
    error: ReturnType<typeof signal<unknown>>;
    hasValue: () => boolean;
    reload: ReturnType<typeof vi.fn>;
  };
  let calls: string[];
  let reply: Subject<unknown>;
  let toast: { success: ReturnType<typeof vi.fn>; error: ReturnType<typeof vi.fn> };
  const closed = signal(false);
  const readOnly = signal(false);

  const DEACTIVATED_CHEST = {
    ...MOCK_PAGE.content[0],
    chestId: 3,
    name: 'Cofre Dormido',
    status: 'DEACTIVATED' as const,
  };

  beforeEach(async () => {
    closed.set(false);
    readOnly.set(false);
    calls = [];
    reply = new Subject();
    resource = {
      value: signal<ChestPageResponse | undefined>({
        ...MOCK_PAGE,
        content: [...MOCK_PAGE.content, DEACTIVATED_CHEST],
        page: { ...MOCK_PAGE.page, totalElements: 3 },
      }),
      isLoading: signal(false),
      error: signal<unknown>(null),
      hasValue: (): boolean => resource.value() !== undefined,
      reload: vi.fn(),
    };
    const command =
      (name: string) =>
      (courseId: string, chestId: number): Observable<unknown> => {
        calls.push(`${name} ${courseId} ${chestId}`);
        return reply;
      };
    toast = { success: vi.fn(), error: vi.fn() };

    await TestBed.configureTestingModule({
      imports: [ChestsManagePageComponent],
      providers: [
        provideRouter([]),
        provideSpanishI18n(),
        {
          provide: ChestManageService,
          useValue: {
            chests: vi.fn(() => resource),
            publish: command('publish'),
            deactivate: command('deactivate'),
            delete: command('delete'),
          },
        },
        courseMarketContextDouble(closed, { readOnly }),
        { provide: PermissionsService, useValue: { can: vi.fn(() => true) } },
        { provide: ToastService, useValue: toast },
      ],
    }).compileComponents();

    fixture = TestBed.createComponent(ChestsManagePageComponent);
    fixture.componentRef.setInput('courseId', 'C1');
    fixture.detectChanges();
  });

  afterEach(() => TestBed.resetTestingModule());

  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const page = (): ChestsManagePageComponent => fixture.componentInstance;
  const cardOf = (name: string): HTMLElement => {
    const card = Array.from(host().querySelectorAll<HTMLElement>('app-chest-manage-card')).find(c =>
      c.textContent?.includes(name),
    );
    if (!card) throw new Error(`No card for ${name}`);
    return card;
  };
  const button = (name: string, label: string): HTMLButtonElement | undefined =>
    Array.from(cardOf(name).querySelectorAll<HTMLButtonElement>('button')).find(
      b => b.textContent?.trim() === label,
    );
  /** The command buttons of the cards; the icon-only "more" trigger (seeing, editing) is left out. */
  const commandButtons = (): HTMLButtonElement[] =>
    Array.from(host().querySelectorAll<HTMLButtonElement>('.chests-grid button')).filter(
      b => !!b.textContent?.trim(),
    );
  const conflict = (status: number, slug: string, code: string): HttpErrorResponse =>
    new HttpErrorResponse({
      status,
      error: { type: `https://tpi.utn.frc/errors/${slug}`, code, detail: 'Texto del backend' },
    });

  it('publishes a draft from its card after confirming, with a success toast (BDD 1)', () => {
    button('Cofre Maestro', 'Publicar')?.click();
    fixture.detectChanges();
    expect(page().publishModalOpen()).toBe(true);
    expect(calls).toEqual([]);

    page().confirmPublish();
    fixture.detectChanges();
    expect(page().celebration.active().has(2)).toBe(false);
    expect(calls).toEqual(['publish C1 2']);
    expect(page().publishModalOpen()).toBe(false);

    reply.next({});
    reply.complete();
    fixture.detectChanges();
    expect(page().celebration.active().has(2)).toBe(true);
    expect((fixture.nativeElement as HTMLElement).querySelector('[data-celebrate]')).not.toBeNull();
    expect(toast.success).toHaveBeenCalledWith('Publicaste «Cofre Maestro».');
    expect(resource.reload).toHaveBeenCalled();
  });

  it('sends nothing when the publish dialog is dismissed', () => {
    button('Cofre Maestro', 'Publicar')?.click();
    page().dismissDialog();
    fixture.detectChanges();
    expect(page().publishModalOpen()).toBe(false);
    expect(page().pendingChest()).toBeNull();
    expect(calls).toEqual([]);
  });

  it('asks before discarding a draft and calls DELETE', () => {
    const cards = fixture.debugElement.queryAll(By.directive(ChestManageCardComponent));
    const draftCard = cards
      .map(d => d.componentInstance as ChestManageCardComponent)
      .find(c => c.chest().name === 'Cofre Maestro')!;
    draftCard.pick({ id: 'discardDraft', label: 'Descartar borrador', danger: true });
    fixture.detectChanges();
    expect(page().discardModalOpen()).toBe(true);

    page().confirmDiscard();
    reply.next(undefined);
    reply.complete();
    expect(calls).toEqual(['delete C1 2']);
    expect(toast.success).toHaveBeenCalledWith('Descartaste el borrador «Cofre Maestro».');
  });

  it('asks for destructive confirmation before deactivating, and reactivates through publish (P7)', () => {
    const cards = fixture.debugElement.queryAll(By.directive(ChestManageCardComponent));
    const publishedCard = cards
      .map(d => d.componentInstance as ChestManageCardComponent)
      .find(c => c.chest().name === 'Cofre Novato')!;
    publishedCard.pick({ id: 'deactivate', label: 'Desactivar', danger: true });
    fixture.detectChanges();
    expect(page().deactivateModalOpen()).toBe(true);
    expect(calls).toEqual([]);

    page().confirmDeactivate();
    expect(page().deactivateModalOpen()).toBe(false);
    expect(calls).toEqual(['deactivate C1 1']);
    reply.next({});
    reply.complete();
    expect(toast.success).toHaveBeenCalledWith(
      'Desactivaste «Cofre Novato»: ya no se puede comprar.',
    );

    reply = new Subject();
    fixture.detectChanges();
    button('Cofre Dormido', 'Reactivar')?.click();
    expect(calls).toEqual(['deactivate C1 1', 'publish C1 3']);
    expect(page().celebration.active().has(3)).toBe(false);
    reply.next({});
    reply.complete();
    expect(page().celebration.active().has(3)).toBe(true);
  });

  it('disables every command of the list while one runs and shows its busy text', () => {
    button('Cofre Dormido', 'Reactivar')?.click();
    fixture.detectChanges();

    expect(button('Cofre Dormido', 'Reactivando…')).toBeTruthy();
    expect(commandButtons().every(b => b.disabled)).toBe(true);
    expect(button('Cofre Maestro', 'Publicar')).toBeTruthy();

    page().reactivate(DEACTIVATED_CHEST);
    expect(calls).toEqual(['publish C1 3']);

    reply.error(new HttpErrorResponse({ status: 500 }));
    fixture.detectChanges();
    expect(commandButtons().every(b => !b.disabled)).toBe(true);
    expect(button('Cofre Dormido', 'Reactivar')).toBeTruthy();
  });

  it('sends one request when Publicar is confirmed twice', () => {
    button('Cofre Maestro', 'Publicar')?.click();
    page().confirmPublish();
    page().confirmPublish();
    page().openPublishModal(MOCK_PAGE.content[1]);
    expect(calls).toEqual(['publish C1 2']);
    expect(page().publishModalOpen()).toBe(false);
  });

  it('toasts a state conflict in its own words and reads the list again', () => {
    button('Cofre Maestro', 'Publicar')?.click();
    page().confirmPublish();
    reply.error(conflict(409, 'chest-state-conflict', 'MARKET_CHEST_STATE_CONFLICT'));

    expect(toast.error).toHaveBeenCalledWith(
      'El estado actual del cofre no permite realizar esta acción.',
    );
    expect(resource.reload).toHaveBeenCalled();
  });

  it('explains a chest that cannot be drawn without the backend text', () => {
    button('Cofre Maestro', 'Publicar')?.click();
    page().confirmPublish();
    reply.error(conflict(400, 'chest-invalid-parameters', 'VALIDATION_ERROR'));

    const message = toast.error.mock.calls[0][0] as string;
    expect(message).toContain('al menos un premio');
    expect(message).not.toContain('Texto del backend');
    expect(resource.reload).not.toHaveBeenCalled();
  });

  it('keeps the list as it is on a server failure', () => {
    page().openDeactivateModal(MOCK_PAGE.content[0]);
    page().confirmDeactivate();
    reply.error(new HttpErrorResponse({ status: 503 }));
    expect(toast.error).toHaveBeenCalledWith(
      'No se pudo desactivar el cofre. Probá de nuevo en unos segundos.',
    );
    expect(resource.reload).not.toHaveBeenCalled();
  });

  it('only offers the detail on a closed course', () => {
    closed.set(true);
    fixture.detectChanges();
    expect(commandButtons()).toEqual([]);
    expect(host().textContent).not.toContain('Nuevo cofre');
    page().deactivate(MOCK_PAGE.content[0]);
    expect(calls).toEqual([]);
  });

  it('only offers the detail to a read-only professor', () => {
    readOnly.set(true);
    fixture.detectChanges();
    expect(commandButtons()).toEqual([]);
    page().openPublishModal(MOCK_PAGE.content[1]);
    expect(page().publishModalOpen()).toBe(false);
  });

  it('moves back to the last page when an action empties the current one', () => {
    page().page.set(1);
    resource.value.set({
      content: [],
      page: { size: 6, totalElements: 6, totalPages: 1, number: 1 },
    });
    fixture.detectChanges();
    expect(page().page()).toBe(0);
  });

  it('points createLink to /chests/new (#14152)', () => {
    expect(page().createLink()).toEqual(['/courses', 'C1', 'market', 'chests', 'new']);
    const createBtn = host().querySelector('a[genericButton][variant="primary"]');
    expect(createBtn).not.toBeNull();
    expect(createBtn?.textContent).toContain('Nuevo cofre');
  });

  it('renders the editor drawer with a return link to chests list and reloads on close', () => {
    const drawer = fixture.debugElement.query(By.directive(ManageEditorDrawerComponent));
    expect(drawer).not.toBeNull();
    const drawerComponent = drawer.componentInstance as ManageEditorDrawerComponent;
    expect(drawerComponent.closeLink()).toEqual(['/courses', 'C1', 'market', 'chests']);
    expect(drawerComponent.showKindChips()).toBe(false);

    page().onDrawerClosed();
    expect(resource.reload).toHaveBeenCalled();
  });
});

describe('ChestsManagePageComponent search (Taiga #14158)', () => {
  let fixture: ComponentFixture<ChestsManagePageComponent>;
  let resource: {
    value: ReturnType<typeof signal<ChestPageResponse | undefined>>;
    isLoading: ReturnType<typeof signal<boolean>>;
    error: ReturnType<typeof signal<unknown>>;
    hasValue: () => boolean;
    reload: ReturnType<typeof vi.fn>;
  };
  let query: ChestPageQuery;

  const EMPTY_PAGE: ChestPageResponse = {
    content: [],
    page: { size: 6, totalElements: 0, totalPages: 0, number: 0 },
  };

  beforeEach(async () => {
    vi.useFakeTimers();
    resource = {
      value: signal<ChestPageResponse | undefined>(MOCK_PAGE),
      isLoading: signal(false),
      error: signal<unknown>(null),
      hasValue: (): boolean => resource.value() !== undefined,
      reload: vi.fn(),
    };

    await TestBed.configureTestingModule({
      imports: [ChestsManagePageComponent],
      providers: [
        provideRouter([]),
        provideSpanishI18n(),
        {
          provide: ChestManageService,
          useValue: {
            chests: vi.fn((_courseId: () => string, pageQuery: ChestPageQuery) => {
              query = pageQuery;
              return resource;
            }),
          },
        },
        courseMarketContextDouble(signal(false)),
        { provide: PermissionsService, useValue: { can: vi.fn(() => true) } },
      ],
    }).compileComponents();

    fixture = TestBed.createComponent(ChestsManagePageComponent);
    fixture.componentRef.setInput('courseId', 'C1');
    fixture.detectChanges();
  });

  afterEach(() => {
    vi.useRealTimers();
    TestBed.resetTestingModule();
  });

  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const page = (): ChestsManagePageComponent => fixture.componentInstance;
  const input = (): HTMLInputElement => {
    const field = host().querySelector<HTMLInputElement>('generic-search-field input');
    if (!field) throw new Error('No search input');
    return field;
  };
  const type = (text: string): void => {
    input().value = text;
    input().dispatchEvent(new Event('input'));
    fixture.detectChanges();
  };
  const wait = (ms: number): void => {
    vi.advanceTimersByTime(ms);
    fixture.detectChanges();
  };
  const sent = (): string | undefined => query.search?.();
  const hint = (): string => host().querySelector('.search-hint')?.textContent?.trim() ?? '';

  it('sends the term to the server once the professor stops typing', () => {
    type('Prác');
    wait(200);
    type('Práctica');
    wait(299);
    expect(sent()).toBe('');

    wait(1);
    expect(sent()).toBe('Práctica');
  });

  it('sends the term without outer spaces, and only spaces as no search', () => {
    type('  Práctica  ');
    wait(300);
    expect(sent()).toBe('Práctica');

    type('   ');
    expect(sent()).toBe('');
  });

  it('applies the term at once on Enter and when it is cleared', () => {
    type('Cofre');
    input().dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', bubbles: true }));
    fixture.detectChanges();
    expect(sent()).toBe('Cofre');

    type('');
    expect(sent()).toBe('');
  });

  it('goes back to the first page with every new search', () => {
    page().page.set(2);
    expect(query.page?.()).toBe(2);

    type('Cofre');
    wait(300);
    expect(query.page?.()).toBe(0);
  });

  it('sends the first 100 characters of a longer term and says so under the field', () => {
    const long = 'a'.repeat(99) + 'bcdef';
    type(long);
    wait(300);

    expect(sent()).toBe(long.slice(0, 100));
    expect(hint()).toBe('Se buscan los primeros 100 caracteres.');

    type('a'.repeat(100));
    expect(hint()).toBe('');
  });

  it('keeps the list on screen while the next search loads', () => {
    type('Novato');
    wait(300);
    resource.value.set(undefined);
    resource.isLoading.set(true);
    fixture.detectChanges();

    expect(host().textContent).toContain('Cofre Novato');
    expect(host().querySelector('generic-skeleton')).toBeNull();
  });

  it('quotes the term in the empty state, and Limpiar filtros clears the search and the status', () => {
    page().selectedStatus.set('DRAFT');
    type('Inexistente');
    wait(300);
    resource.value.set(EMPTY_PAGE);
    fixture.detectChanges();

    expect(host().textContent).toContain('No hay cofres que coincidan con «Inexistente»');
    const clear = Array.from(host().querySelectorAll<HTMLButtonElement>('button')).find(
      b => b.textContent?.trim() === 'Limpiar filtros',
    );
    clear?.click();
    fixture.detectChanges();

    expect(page().searchQuery()).toBe('');
    expect(sent()).toBe('');
    expect(page().selectedStatus()).toBe('ALL');
    expect(input().value).toBe('');
  });

  it('moves focus to the search field when Limpiar filtros leaves with the empty state', () => {
    type('Inexistente');
    wait(300);
    resource.value.set(EMPTY_PAGE);
    fixture.detectChanges();
    const clear = Array.from(host().querySelectorAll<HTMLButtonElement>('button')).find(
      b => b.textContent?.trim() === 'Limpiar filtros',
    );
    clear?.focus();
    clear?.click();
    resource.value.set(MOCK_PAGE);
    fixture.detectChanges();
    TestBed.tick();

    expect(clear?.isConnected).toBe(false);
    expect(document.activeElement).toBe(input());
  });

  it('shortens a long term in the empty state', () => {
    type('x'.repeat(60));
    wait(300);
    resource.value.set(EMPTY_PAGE);
    fixture.detectChanges();

    expect(host().textContent).toContain(`«${'x'.repeat(40)}…»`);
  });

  it('keeps the generic filtered title when only the status filters', () => {
    page().selectedStatus.set('DEACTIVATED');
    resource.value.set(EMPTY_PAGE);
    fixture.detectChanges();

    expect(host().textContent).toContain('No se encontraron cofres');
  });

  it('does not count the search on the filters button and keeps it when the panel is cleared', () => {
    type('Cofre');
    wait(300);
    page().selectedStatus.set('DRAFT');
    fixture.detectChanges();
    const frame = fixture.debugElement.query(By.directive(ManageMarketFrameComponent))
      .componentInstance as ManageMarketFrameComponent;
    expect(frame.activeFilters()).toBe(1);

    frame.filtersCleared.emit();
    fixture.detectChanges();
    expect(page().selectedStatus()).toBe('ALL');
    expect(sent()).toBe('Cofre');
    expect(input().value).toBe('Cofre');
  });
});
