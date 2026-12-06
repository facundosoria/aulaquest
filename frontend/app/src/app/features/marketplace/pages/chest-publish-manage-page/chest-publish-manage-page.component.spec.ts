import { HttpErrorResponse } from '@angular/common/http';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { provideRouter, Router } from '@angular/router';
import { of, throwError } from 'rxjs';
import { vi } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { PermissionsService } from '../../../../core/services/permissions.service';
import { ToastService } from '../../../../core/services/toast.service';
import { courseMarketContextDouble } from '../../../../testing/course-market-context.testing';
import { CatalogManageService, ManageCatalogQuery } from '../../data-access/catalog-manage.service';
import { catalogPage } from '../../data-access/catalog-page.testing';
import { ChestManageService } from '../../data-access/chest-manage.service';
import { ChestEditorSubmit } from '../../data-access/chest-editor-session';
import { ChestResponse } from '../../data-access/chest.models';
import { ChestEditorComponent } from '../../ui/chest-editor/chest-editor.component';
import { ChestPublishManagePageComponent } from './chest-publish-manage-page.component';

const MOCK_CREATED: ChestResponse = {
  chestId: 99,
  courseId: 'C1',
  name: 'Nuevo Cofre',
  coinPrice: 150,
  status: 'DRAFT',
  showProbabilities: true,
  rarityWeights: { common: 60, rare: 25, epic: 12, legendary: 3 },
  prizes: [],
  warnings: [],
  createdAt: '',
  updatedAt: '',
  version: 1,
};

describe('ChestPublishManagePageComponent', () => {
  let fixture: ComponentFixture<ChestPublishManagePageComponent>;
  let chestService: { create: ReturnType<typeof vi.fn>; publish: ReturnType<typeof vi.fn> };
  let toast: { show: ReturnType<typeof vi.fn> };
  let router: Router;
  let offersError: ReturnType<typeof signal<unknown>>;
  let reloadOffers: ReturnType<typeof vi.fn>;
  let offersLoading: ReturnType<typeof signal<boolean>>;
  let catalogManage: { catalogPageResource: ReturnType<typeof vi.fn> };

  async function setup(): Promise<void> {
    chestService = {
      create: vi.fn(() => of(MOCK_CREATED)),
      publish: vi.fn(() => of({ ...MOCK_CREATED, status: 'PUBLISHED' })),
    };

    offersError = signal<unknown>(undefined);
    reloadOffers = vi.fn();
    offersLoading = signal(false);
    const page = signal(
      catalogPage([
        { id: 1, name: 'Escudo', coinPrice: 50, itemType: 'SHIELD', active: true },
        { id: 2, name: 'Vida', coinPrice: 150, itemType: 'LIFE', active: true },
      ]),
    );
    catalogManage = {
      catalogPageResource: vi.fn(() => ({
        value: page,
        hasValue: (): boolean => !offersError() && !offersLoading(),
        isLoading: offersLoading,
        error: offersError,
        reload: reloadOffers,
      })),
    };

    const permissions = {
      can: vi.fn(() => true),
    };

    toast = {
      show: vi.fn(),
    };

    await TestBed.configureTestingModule({
      imports: [ChestPublishManagePageComponent],
      providers: [
        provideRouter([]),
        provideSpanishI18n(),
        { provide: ChestManageService, useValue: chestService },
        { provide: CatalogManageService, useValue: catalogManage },
        courseMarketContextDouble(signal(false), {
          name: signal('Curso de Prueba'),
        }),
        { provide: PermissionsService, useValue: permissions },
        { provide: ToastService, useValue: toast },
      ],
    }).compileComponents();

    router = TestBed.inject(Router);
    vi.spyOn(router, 'navigate').mockResolvedValue(true);

    fixture = TestBed.createComponent(ChestPublishManagePageComponent);
    fixture.componentRef.setInput('courseId', 'C1');
    fixture.detectChanges();
  }

  beforeEach(() => setup());

  afterEach(() => TestBed.resetTestingModule());

  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const editorOf = (): ChestEditorComponent =>
    fixture.debugElement.query(By.directive(ChestEditorComponent))
      .componentInstance as ChestEditorComponent;

  it('renders the page title and the step editor', () => {
    expect(host().textContent).toContain('Crear cofre');
    expect(host().querySelector('app-chest-editor')).not.toBeNull();
  });

  it('asks the server only for one page of the offers that can be a prize', () => {
    expect(catalogManage.catalogPageResource).toHaveBeenCalledTimes(1);
    const [query] = catalogManage.catalogPageResource.mock.calls[0] as [ManageCatalogQuery];
    expect(query.courseId()).toBe('C1');
    expect(query.purpose?.()).toBe('CHEST_PRIZE');
    expect(query.size?.()).toBe(6);
    expect(query.page?.()).toBe(0);
  });

  it('opens the editor while the offers load: the prizes step waits, not the page', () => {
    offersLoading.set(true);
    fixture.detectChanges();

    expect(host().querySelector('app-chest-editor')).not.toBeNull();
    expect(editorOf().prizePicker()?.loading()).toBe(true);
  });

  it('hands a failure of the offers to the editor, which offers the retry', () => {
    offersError.set(new Error('502'));
    fixture.detectChanges();

    expect(host().querySelector('app-chest-editor')).not.toBeNull();
    editorOf().prizePicker()?.reload();
    expect(reloadOffers).toHaveBeenCalled();
  });

  it('shows the forbidden state when the offers answer 403', () => {
    offersError.set(new HttpErrorResponse({ status: 403 }));
    fixture.detectChanges();

    expect(host().querySelector('app-manage-forbidden-state')).not.toBeNull();
  });

  describe('with the step editor (#14156)', () => {
    const editor = (): ChestEditorComponent =>
      fixture.debugElement.query(By.directive(ChestEditorComponent))
        .componentInstance as ChestEditorComponent;
    const event = (action: ChestEditorSubmit['action'], dirty = true): ChestEditorSubmit => ({
      action,
      request: { name: 'Nuevo Cofre', coinPrice: 150, prizes: [] },
      dirty,
      prizeNames: [],
    });

    it('saves a draft, toasts and goes back to the list', () => {
      editor().submitted.emit(event('saveDraft'));

      expect(chestService.create).toHaveBeenCalledTimes(1);
      expect(chestService.publish).not.toHaveBeenCalled();
      expect(toast.show).toHaveBeenCalledWith('success', 'Guardaste «Nuevo Cofre» como borrador.');
      const target = vi.mocked(router.navigate).mock.calls.at(-1)?.[0] as unknown[];
      expect(target.at(-1)).toBe('chests');
    });

    it('navigates to custom returnTo when provided', () => {
      fixture.componentRef.setInput('returnTo', '');
      fixture.detectChanges();
      fixture.componentInstance.goBack();
      const target = vi.mocked(router.navigate).mock.calls.at(-1)?.[0] as unknown[];
      expect(target.at(-1)).toBe('market');
    });

    it('publishes a new chest in two calls', () => {
      editor().submitted.emit(event('publish'));

      expect(chestService.create).toHaveBeenCalledTimes(1);
      expect(chestService.publish).toHaveBeenCalledWith('C1', 99);
      expect(toast.show).toHaveBeenCalledWith('success', 'Publicaste «Nuevo Cofre».');
    });

    it('keeps the saved draft when publishing fails, and the retry does not create another', () => {
      chestService.publish.mockReturnValueOnce(
        throwError(() => new HttpErrorResponse({ status: 0 })),
      );
      editor().submitted.emit(event('publish'));
      fixture.detectChanges();

      expect(host().textContent).toContain('No pudimos publicar el cofre');
      expect(host().textContent).toContain('Los cambios sí quedaron guardados.');
      expect(editor().initialChest()?.chestId).toBe(99);
      expect(editor().isDirty()).toBe(false);
      expect(router.navigate).not.toHaveBeenCalled();

      editor().submitted.emit(event('publish', editor().isDirty()));

      expect(chestService.create).toHaveBeenCalledTimes(1);
      expect(chestService.publish).toHaveBeenCalledTimes(2);
      expect(router.navigate).toHaveBeenCalled();
    });
  });

  describe('unsaved changes (R10)', () => {
    it('leaves without asking while untouched and asks when dirty', () => {
      const page = fixture.componentInstance;
      expect(page.canLeave('/courses/C1/market/chests')).toBe(true);
      expect(host().querySelector('generic-confirm-modal')).toBeNull();

      editorOf().patch({ name: 'Cofre a medias' });
      fixture.detectChanges();

      expect(page.canLeave('/courses/C1/market/chests')).toBe(false);
      fixture.detectChanges();
      expect(host().querySelector('generic-confirm-modal')).not.toBeNull();
      expect(host().textContent).toContain('Tenés cambios sin guardar');

      page.leave.stay();
      fixture.detectChanges();
      expect(host().querySelector('generic-confirm-modal')).toBeNull();
    });
  });
});
