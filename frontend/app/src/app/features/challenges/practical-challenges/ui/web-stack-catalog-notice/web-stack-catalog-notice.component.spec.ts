import { ComponentFixture, TestBed } from '@angular/core/testing';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';

import { WebStackCatalogNoticeComponent } from './web-stack-catalog-notice.component';

describe('WebStackCatalogNoticeComponent', () => {
  let fixture: ComponentFixture<WebStackCatalogNoticeComponent>;
  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const text = (): string => host().textContent ?? '';

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [WebStackCatalogNoticeComponent],
      providers: [provideSpanishI18n()],
    });
    fixture = TestBed.createComponent(WebStackCatalogNoticeComponent);
    fixture.componentRef.setInput('count', 1);
  });

  it('shows the loading state and no retry', () => {
    fixture.componentRef.setInput('state', 'loading');
    fixture.detectChanges();

    expect(host().querySelector('generic-spinner')).not.toBeNull();
    expect(host().querySelector('generic-button')).toBeNull();
  });

  it('shows the failure with a retry the professor can press', () => {
    const retries: unknown[] = [];
    fixture.componentInstance.retry.subscribe(() => retries.push(1));
    fixture.componentRef.setInput('state', 'error');
    fixture.detectChanges();

    expect(text()).toContain('No se pudieron cargar los stacks del backend');
    host().querySelector<HTMLButtonElement>('generic-button button')?.click();
    expect(retries.length).toBe(1);
  });

  it('tells an empty catalog from a failed read, with no retry, once it is ready', () => {
    fixture.componentRef.setInput('count', 0);
    fixture.componentRef.setInput('state', 'ready');
    fixture.detectChanges();

    expect(text()).toContain('La plataforma no ofrece stacks del backend');
    expect(host().querySelector('generic-button')).toBeNull();
  });

  it('says nothing while the catalog is not asked for or while it lists stacks', () => {
    fixture.componentRef.setInput('state', 'idle');
    fixture.detectChanges();
    expect(host().querySelector('generic-callout')).toBeNull();
    expect(host().querySelector('generic-spinner')).toBeNull();

    fixture.componentRef.setInput('state', 'ready');
    fixture.detectChanges();
    expect(host().querySelector('generic-callout')).toBeNull();
    expect(text()).not.toContain('webStackSelector.');
  });
});
