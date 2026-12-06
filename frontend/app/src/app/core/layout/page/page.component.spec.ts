import { Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Params, UrlTree, provideRouter } from '@angular/router';
import { describe, expect, it } from 'vitest';

import { provideSpanishI18n } from '../../i18n/i18n-testing';
import { BreadcrumbService, PageCrumb } from '../breadcrumb/breadcrumb.service';
import { PageComponent } from './page.component';

@Component({
  imports: [PageComponent],
  template: `
    <app-page
      [title]="title()"
      [subtitle]="subtitle()"
      [backLink]="backLink()"
      [backLabel]="backLabel()"
      [backQueryParams]="backQueryParams()"
      [focusTitle]="focusTitle()"
      [titleLevel]="titleLevel()"
      [backHidden]="backHidden()"
      [titleInContent]="titleInContent()"
      [viewport]="viewport()"
      [backWaiting]="backWaiting()"
      [titleHidden]="titleHidden()"
    >
      <div actions><button type="button" class="test-action">Crear</button></div>
      <span titleAside class="test-beside">i</span>
      <p class="test-body">Contenido principal</p>
    </app-page>
  `,
})
class TestHostComponent {
  readonly title = signal('Página de prueba');
  readonly subtitle = signal<string | undefined>(undefined);
  readonly backLink = signal<string | readonly unknown[] | UrlTree | undefined>(undefined);
  readonly backLabel = signal<string | undefined>(undefined);
  readonly backQueryParams = signal<Params | null>(null);
  readonly focusTitle = signal(false);
  readonly titleLevel = signal<1 | 2>(1);
  readonly backHidden = signal(false);
  readonly titleInContent = signal(false);
  readonly viewport = signal(false);
  readonly backWaiting = signal(false);
  readonly titleHidden = signal(false);
}

describe('PageComponent', () => {
  let fixture: ComponentFixture<TestHostComponent>;
  let host: TestHostComponent;
  let element: HTMLElement;
  const parentCrumb = signal<PageCrumb | null>(null);

  beforeEach(() => {
    TestBed.resetTestingModule();
    parentCrumb.set(null);

    TestBed.configureTestingModule({
      imports: [TestHostComponent],
      providers: [
        provideRouter([]),
        provideSpanishI18n(),
        {
          provide: BreadcrumbService,
          useValue: {
            parent: parentCrumb,
          },
        },
      ],
    });

    fixture = TestBed.createComponent(TestHostComponent);
    host = fixture.componentInstance;
    element = fixture.nativeElement as HTMLElement;
  });

  it('opts into a viewport with the title supplied by projected content', () => {
    host.titleInContent.set(true);
    host.viewport.set(true);
    fixture.detectChanges();

    expect(element.querySelector('app-page')?.classList.contains('viewport')).toBe(true);
    expect(element.querySelector('generic-title')).toBeNull();
    expect(element.querySelector('section')?.getAttribute('aria-label')).toBe('Página de prueba');
  });

  it('renders exactly one h1 with the title text and matching aria-labelledby on the section', () => {
    host.title.set('Mis Cursos');
    fixture.detectChanges();

    const titles = element.querySelectorAll('generic-title');
    expect(titles).toHaveLength(1);
    expect(titles[0].textContent?.trim()).toBe('Mis Cursos');

    const heading = element.querySelector('generic-title [role="heading"]');
    expect(heading?.getAttribute('aria-level')).toBe('1');
    expect(element.querySelectorAll('[aria-level="1"]')).toHaveLength(1);

    const section = element.querySelector('section.page');
    expect(section).not.toBeNull();
    expect(section?.getAttribute('aria-labelledby')).toBe(titles[0].getAttribute('id'));
  });

  it('leaves the back link out only when the page asks for it', () => {
    host.backLink.set('/courses');
    fixture.detectChanges();

    expect(element.querySelector('app-back-link')).not.toBeNull();

    host.backHidden.set(true);
    fixture.detectChanges();

    expect(element.querySelector('app-back-link')).toBeNull();
    // The title keeps its place and level.
    expect(
      element.querySelector('generic-title [role="heading"]')?.getAttribute('aria-level'),
    ).toBe('1');
  });

  it('renders the title as an h2 and no h1 when the level is lowered', () => {
    host.titleLevel.set(2);
    fixture.detectChanges();

    const heading = element.querySelector('generic-title [role="heading"]');
    expect(heading?.getAttribute('aria-level')).toBe('2');
    expect(element.querySelectorAll('h1, [aria-level="1"]')).toHaveLength(0);
  });

  it('shows no back link on a section home', () => {
    parentCrumb.set(null);
    fixture.detectChanges();

    expect(element.querySelector('app-back-link')).toBeNull();
    expect(element.querySelector('a.back')).toBeNull();
  });

  it('links back to the parent crumb with its label and accessible name', () => {
    parentCrumb.set({ label: 'Usuarios', path: '/admin/users' });
    fixture.detectChanges();

    const link = element.querySelector<HTMLAnchorElement>('app-back-link a.back');
    expect(link).not.toBeNull();
    expect(link?.getAttribute('href')).toBe('/admin/users');
    expect(link?.textContent).toContain('Usuarios');
    expect(link?.getAttribute('aria-label')).toBe('Volver a Usuarios');
  });

  it('explicit backLink keeps its query and does not borrow the parent name when backLabel is omitted', () => {
    parentCrumb.set({ label: 'Consumo IA', path: '/admin/ai-consumption' });
    host.backLink.set(['/admin', 'ai-consumption']);
    host.backQueryParams.set({ period: '7d', tab: 'costs' });
    fixture.detectChanges();

    const link = element.querySelector<HTMLAnchorElement>('app-back-link a.back');
    expect(link).not.toBeNull();
    expect(link?.getAttribute('href')).toBe('/admin/ai-consumption?period=7d&tab=costs');
    expect(link?.textContent).toContain('Volver');
    expect(link?.textContent).not.toContain('Consumo IA');
    expect(link?.hasAttribute('aria-label')).toBe(false);
  });

  it('explicit backLink uses custom backLabel when provided', () => {
    parentCrumb.set({ label: 'Consumo IA', path: '/admin/ai-consumption' });
    host.backLink.set(['/admin', 'custom-dest']);
    host.backLabel.set('Panel anterior');
    fixture.detectChanges();

    const link = element.querySelector<HTMLAnchorElement>('app-back-link a.back');
    expect(link).not.toBeNull();
    expect(link?.getAttribute('href')).toBe('/admin/custom-dest');
    expect(link?.textContent).toContain('Panel anterior');
    expect(link?.getAttribute('aria-label')).toBe('Volver a Panel anterior');
  });

  it('does not double-prefix aria-label when backLabel already begins with "Volver"', () => {
    host.backLink.set(['/courses', 'c-1', 'market', 'chests']);
    host.backLabel.set('Volver a los cofres');
    fixture.detectChanges();

    const link = element.querySelector<HTMLAnchorElement>('app-back-link a.back');
    expect(link).not.toBeNull();
    expect(link?.textContent).toContain('Volver a los cofres');
    expect(link?.hasAttribute('aria-label')).toBe(false);
  });

  it('renders subtitle when provided, and omits it when undefined', () => {
    fixture.detectChanges();
    expect(element.querySelector('generic-subtitle')).toBeNull();

    host.subtitle.set('Subtítulo explicativo');
    fixture.detectChanges();

    const subtitleEl = element.querySelector('generic-subtitle');
    expect(subtitleEl).not.toBeNull();
    expect(subtitleEl?.textContent?.trim()).toBe('Subtítulo explicativo');
  });

  it('puts what is marked titleAside on the same line as the title, right after it', () => {
    fixture.detectChanges();
    const line = element.querySelector('.title-line');
    const title = element.querySelector('generic-title');

    expect(line?.contains(title)).toBe(true);
    expect(title?.nextElementSibling?.classList.contains('test-beside')).toBe(true);
  });

  it('projects actions and default body content into the page', () => {
    fixture.detectChanges();

    const actionBtn = element.querySelector('.actions .test-action');
    expect(actionBtn).not.toBeNull();
    expect(actionBtn?.textContent?.trim()).toBe('Crear');

    const body = element.querySelector('p.test-body');
    expect(body).not.toBeNull();
    expect(body?.textContent?.trim()).toBe('Contenido principal');
  });

  it('leaves the focus where it is unless the screen asks for the title', async () => {
    fixture.detectChanges();
    await fixture.whenStable();

    expect(element.contains(document.activeElement)).toBe(false);
  });

  it('moves the focus to the title when the screen asks for it', async () => {
    host.focusTitle.set(true);
    fixture.detectChanges();
    await fixture.whenStable();

    const title = element.querySelector('generic-title');
    expect(title?.getAttribute('tabindex')).toBe('-1');
    expect(document.activeElement).toBe(title);
  });

  it('keeps the title only for screen readers when titleHidden is set', () => {
    host.titleHidden.set(true);
    fixture.detectChanges();

    const title = element.querySelector('generic-title');
    expect(title).not.toBeNull();
    expect(title?.classList.contains('tpi-sr-only')).toBe(true);
    // Heading remains accessible to assistive technology.
    expect(title?.textContent?.trim()).toBe('Página de prueba');
    expect(title?.querySelector('[role="heading"]')).not.toBeNull();
  });

  it('keeps the back link inert and hidden when backWaiting is set', () => {
    host.backLink.set('/courses');
    host.backWaiting.set(true);
    fixture.detectChanges();

    const link = element.querySelector('app-back-link');
    expect(link).not.toBeNull();
    expect(link?.classList.contains('waiting')).toBe(true);
    expect(link?.hasAttribute('inert')).toBe(true);

    host.backWaiting.set(false);
    fixture.detectChanges();
    expect(link?.classList.contains('waiting')).toBe(false);
    expect(link?.hasAttribute('inert')).toBe(false);
  });
});
