import { vi } from 'vitest';
import { BackendAccountState } from '../../../accounting/data-access/accounting-http/backend-accounting.dto';
import { provideMarketHeaderTesting } from '../../../../testing/market-header.testing';
import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';

import { HttpErrorResponse, HttpResourceRef } from '@angular/common/http';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { provideRouter, RouterLink } from '@angular/router';

import { GenericCallout } from '@2026-p4-fe/ui';

import {
  ApiError,
  ProblemDetails,
  problemTypeSlug,
} from '../../../../core/models/problem-details.model';
import { StorefrontOffer } from '../../data-access/offer-detail.models';
import { OfferDetailService } from '../../data-access/offer-detail.service';
import { OfferDetailPageComponent } from './offer-detail-page.component';
import { CourseMarketContextService } from '../../data-access/course-market-context.service';

const contextStub: Pick<CourseMarketContextService, 'courseName' | 'canSeeOwnInventory'> = {
  courseName: () => signal<string | null>('Programación IV'),
  canSeeOwnInventory: signal(true),
};

const OFFER: StorefrontOffer = {
  id: 7,
  courseId: 'COURSE_PROG4_2026',
  templateId: 'tpl-shield-base',
  itemType: 'SHIELD',
  name: 'Escudo Rúnico de Laboratorio',
  description: 'Te protege cuando un desafío te sale mal.',
  coinPrice: 350,
  totalStock: 10,
  availableStock: 8,
  limitedStock: true,
  active: true,
  configuration: { charges: 2, applicableChallenges: 'ALL' },
};

/** Stub of the offer resource. Like the real one, `value()` throws while in error state. */
class OfferDetailServiceStub {
  readonly offer = signal<StorefrontOffer | undefined>(undefined);
  readonly isLoading = signal(false);
  readonly error = signal<unknown>(undefined);
  reloadCalls = 0;
  offerIdFn: (() => string | undefined) | undefined;

  detail(offerId: () => string | undefined): HttpResourceRef<StorefrontOffer | undefined> {
    this.offerIdFn = offerId;
    return {
      value: () => {
        if (this.error() !== undefined) {
          throw new Error('Cannot read the value of a resource in error state.');
        }
        return this.offer();
      },
      isLoading: this.isLoading,
      error: this.error,
      reload: () => {
        this.reloadCalls++;
        return true;
      },
    } as unknown as HttpResourceRef<StorefrontOffer | undefined>;
  }
}

describe('OfferDetailPageComponent', () => {
  let fixture: ComponentFixture<OfferDetailPageComponent>;
  let host: HTMLElement;
  let service: OfferDetailServiceStub;
  const accountState = signal<BackendAccountState | undefined>(undefined);

  beforeEach(async () => {
    service = new OfferDetailServiceStub();
    await TestBed.configureTestingModule({
      imports: [OfferDetailPageComponent],
      providers: [
        provideMarketHeaderTesting(signal(undefined), vi.fn(), {
          value: accountState,
          isLoading: signal(false),
          error: signal(undefined),
        }),
        provideSpanishI18n(),
        provideRouter([]),
        { provide: OfferDetailService, useValue: service },
        { provide: CourseMarketContextService, useValue: contextStub },
      ],
    }).compileComponents();

    fixture = TestBed.createComponent(OfferDetailPageComponent);
    fixture.componentRef.setInput('offerId', '7');
    host = fixture.nativeElement as HTMLElement;
    fixture.detectChanges();
  });

  function render(): void {
    fixture.detectChanges();
  }

  function httpError(status: number): HttpErrorResponse {
    return new HttpErrorResponse({ status });
  }

  /** Builds the ApiError that authInterceptor throws for a tpi-market problem+json response. */
  function apiError(slug: string, status: number): ApiError {
    const problem: ProblemDetails = {
      type: `https://tpi.utn.frc/errors/${slug}`,
      title: 'Error',
      status,
      detail: 'detail',
      instance: '/api/market/offers/7',
      requestId: 'request-1',
    };
    return new ApiError(problem, problemTypeSlug(problem));
  }

  function findButton(text: string): HTMLButtonElement | undefined {
    return Array.from(host.querySelectorAll('button')).find(button =>
      button.textContent?.trim().startsWith(text),
    );
  }

  function alertText(): string {
    return host.querySelector('[role="alert"]')?.textContent?.replace(/\s+/g, ' ').trim() ?? '';
  }

  /** Tone of the callout inside the alert, read from the class the UI Kit puts on it. */
  function calloutTone(): string | undefined {
    const callout = fixture.debugElement.query(By.directive(GenericCallout));
    return (callout?.componentInstance as GenericCallout | undefined)?.tone();
  }

  function emptyState(): HTMLElement | null {
    return host.querySelector('generic-empty-state');
  }

  it('shows no hub header without a course', () => {
    expect(host.querySelector('app-course-market-header')).toBeNull();
  });

  it('shows the hub header of the course the offer belongs to', () => {
    fixture.componentRef.setInput('courseId', OFFER.courseId);
    fixture.detectChanges();

    expect(host.querySelector('app-course-market-header')?.textContent).toContain(
      'Programación IV',
    );
  });

  it('treats an offer from another course as unavailable', () => {
    fixture.componentRef.setInput('courseId', 'COURSE_OTHER');
    service.offer.set(OFFER);
    render();

    expect(emptyState()).not.toBeNull();
    expect(emptyState()?.textContent).toContain('Oferta no disponible');
    expect(host.querySelector('app-offer-detail')).toBeNull();
  });

  it('asks the service for the offer of the route parameter', () => {
    expect(service.offerIdFn?.()).toBe('7');

    fixture.componentRef.setInput('offerId', '9');

    expect(service.offerIdFn?.()).toBe('9');
  });

  it('uses the trade item route parameter when offerId is absent', () => {
    fixture.componentRef.setInput('offerId', undefined);
    fixture.componentRef.setInput('tradeItemId', '123');

    expect(service.offerIdFn?.()).toBe('123');
  });

  it('shows a skeleton while the offer is loading', () => {
    service.isLoading.set(true);
    render();

    expect(host.querySelector('generic-skeleton')).not.toBeNull();
    expect(host.querySelector('[role="status"]')?.textContent?.trim()).toBe('Cargando la oferta…');
    const status = host.querySelector('[role="status"]');
    expect(status?.closest('[aria-busy="true"], [aria-hidden="true"]')).toBeNull();
    expect(host.querySelector('app-offer-detail')).toBeNull();
    expect(host.querySelector('[role="alert"]')).toBeNull();
  });

  it('announces the loading state once, without an extra live region', () => {
    service.isLoading.set(true);
    render();

    expect(host.querySelectorAll('[role="status"]').length).toBe(1);
    expect(host.querySelector('[aria-live]')).toBeNull();
  });

  it('draws the offer detail once the offer is loaded', () => {
    service.offer.set(OFFER);
    render();

    expect(host.querySelector('app-offer-detail')).not.toBeNull();
    expect(host.querySelector('h1')?.textContent?.trim()).toBe('Escudo Rúnico de Laboratorio');
    expect(host.querySelector('generic-spinner')).toBeNull();
    expect(host.querySelector('[role="alert"]')).toBeNull();
  });

  it('keeps showing the offer while it is being reloaded', () => {
    service.offer.set(OFFER);
    service.isLoading.set(true);
    render();

    expect(host.querySelector('app-offer-detail')).not.toBeNull();
  });

  it('shows an empty state with a link back to vitrina on 404 item-not-found', () => {
    fixture.componentRef.setInput('courseId', 'COURSE_PROG4_2026');
    service.error.set(apiError('item-not-found', 404));
    render();

    expect(emptyState()).not.toBeNull();
    expect(emptyState()?.textContent).toContain('Oferta no disponible');
    expect(emptyState()?.textContent).toContain(
      'Esta oferta no existe o ya no se encuentra disponible.',
    );
    const backBtn = host.querySelector('generic-empty-state a');
    expect(backBtn?.textContent).toContain('Volver a la vitrina');

    const emptyStateDe = fixture.debugElement.query(By.css('generic-empty-state'));
    const routerLink = emptyStateDe?.query(By.directive(RouterLink))?.injector.get(RouterLink);
    expect(routerLink?.urlTree?.toString()).toBe('/courses/COURSE_PROG4_2026/market/catalog');

    expect(host.querySelector('app-offer-detail')).toBeNull();
  });

  it('shows an empty state on 404 offer-not-available and links to /marketplace when courseId is absent', () => {
    fixture.componentRef.setInput('courseId', undefined);
    service.error.set(apiError('offer-not-available', 404));
    render();

    expect(emptyState()).not.toBeNull();
    expect(emptyState()?.textContent).toContain('Oferta no disponible');

    const emptyStateDe = fixture.debugElement.query(By.css('generic-empty-state'));
    const routerLink = emptyStateDe?.query(By.directive(RouterLink))?.injector.get(RouterLink);
    expect(routerLink?.urlTree?.toString()).toBe('/marketplace');

    expect(host.querySelector('app-offer-detail')).toBeNull();
    expect(findButton('Reintentar')).toBeUndefined();
  });

  it('tells the student that there is no access to the offer on a 403', () => {
    service.error.set(apiError('student-not-enrolled', 403));
    render();

    expect(alertText()).toContain('No tenés acceso a esta oferta.');
    expect(host.querySelector('app-offer-detail')).toBeNull();
    expect(findButton('Reintentar')).toBeUndefined();
  });

  it('uses danger tone callout for forbidden and unexpected errors', () => {
    service.error.set(apiError('student-not-enrolled', 403));
    render();
    expect(calloutTone()).toBe('danger');

    service.error.set(apiError('unexpected-error', 500));
    render();
    expect(calloutTone()).toBe('danger');
  });

  it('also reads the status of a response that is not problem+json', () => {
    service.error.set(httpError(404));
    render();

    expect(emptyState()).not.toBeNull();
    expect(emptyState()?.textContent).toContain('Oferta no disponible');
  });

  it('reads the status from the cause when the error comes wrapped', () => {
    service.error.set(
      Object.assign(new Error('wrapped'), { cause: apiError('offer-not-available', 404) }),
    );
    render();

    expect(emptyState()).not.toBeNull();
    expect(emptyState()?.textContent).toContain('Oferta no disponible');
  });

  it('shows a generic error with a retry button on any other failure', () => {
    service.error.set(httpError(500));
    render();

    expect(alertText()).toContain('No pudimos cargar la oferta.');
    expect(host.querySelector('app-offer-detail')).toBeNull();

    findButton('Reintentar')?.click();

    expect(service.reloadCalls).toBe(1);
  });

  it('shows the generic error when the failure has no HTTP status', () => {
    service.error.set(new Error('Network down'));
    render();

    expect(alertText()).toContain('No pudimos cargar la oferta.');
    expect(findButton('Reintentar')).toBeDefined();
  });

  it('shows the error instead of the stale offer when a reload fails', () => {
    service.offer.set(OFFER);
    service.error.set(httpError(500));
    render();

    expect(host.querySelector('app-offer-detail')).toBeNull();
    expect(alertText()).toContain('No pudimos cargar la oferta.');
  });

  it('does not leave a static title attribute on any element, which browsers show as a tooltip', () => {
    service.error.set(httpError(500));
    render();

    expect(host.querySelectorAll('[title]').length).toBe(0);
  });
  describe('life purchase limits (issue #180)', () => {
    const LIFE_STOREFRONT_OFFER: StorefrontOffer = {
      ...OFFER,
      id: 99,
      itemType: 'LIFE',
      configuration: { charges: 1, applicableChallenges: 'ALL', livesGranted: 2 },
    };

    it('passes maxLivesReached true to app-offer-detail when at capacity', () => {
      service.offer.set(LIFE_STOREFRONT_OFFER);
      accountState.set({
        availableBalance: 500,
        totalBalance: 500,
        reservedBalance: 0,
        currentLives: 5,
        maxLives: 5,
        reservedLives: 0,
        totalLivesLost: 0,
        isActive: true,
      });
      fixture.componentRef.setInput('courseId', LIFE_STOREFRONT_OFFER.courseId);
      render();

      const detailEl = host.querySelector('app-offer-detail');
      expect(detailEl).not.toBeNull();
      expect(host.querySelector('generic-callout[tone="warning"]')).not.toBeNull();
    });

    it('warns when the offer grants more lives than are left to the maximum', () => {
      service.offer.set(LIFE_STOREFRONT_OFFER);
      accountState.set({
        availableBalance: 500,
        totalBalance: 500,
        reservedBalance: 0,
        currentLives: 4,
        maxLives: 5,
        reservedLives: 0,
        totalLivesLost: 0,
        isActive: true,
      });
      fixture.componentRef.setInput('courseId', LIFE_STOREFRONT_OFFER.courseId);
      render();

      const detailEl = host.querySelector('app-offer-detail');
      expect(detailEl).not.toBeNull();
      expect(host.querySelector('generic-callout[tone="warning"]')?.textContent).toContain(
        'no podés comprarla',
      );
    });

    it('does not show any callout when account is unavailable or error', () => {
      service.offer.set(LIFE_STOREFRONT_OFFER);
      accountState.set(undefined);
      render();

      expect(host.querySelector('generic-callout[tone="warning"]')).toBeNull();
      expect(host.querySelector('generic-callout[tone="info"]')).toBeNull();
    });
  });

  it('treats a non-numeric offerId as unavailable without asking the backend (R18)', () => {
    fixture.componentRef.setInput('offerId', 'abc');
    render();

    expect(service.offerIdFn?.()).toBeUndefined();
    expect(emptyState()).not.toBeNull();
    expect(emptyState()?.textContent).toContain('Oferta no disponible');
  });
});
