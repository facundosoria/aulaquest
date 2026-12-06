import { ComponentFixture, TestBed } from '@angular/core/testing';
import { BrowserTestingModule, platformBrowserTesting } from '@angular/platform-browser/testing';
import { beforeEach, describe, expect, it, vi } from 'vitest';

try {
  TestBed.initTestEnvironment(BrowserTestingModule, platformBrowserTesting());
} catch {
  // Already initialized
}

import { provideFakeI18n } from '../../../../core/i18n/i18n-testing';
import { CommunityForumActionsComponent } from './community-forum-actions.component';

describe('CommunityForumActionsComponent', () => {
  let fixture: ComponentFixture<CommunityForumActionsComponent>;
  let component: CommunityForumActionsComponent;

  const dictionary: Record<string, string> = {
    'community.forums.actions.create': 'Nuevo foro',
    'community.forums.actions.readOnlyHint':
      'La comunidad está archivada: no se pueden editar foros.',
    'community.forums.actions.limitHint': 'Llegaste al máximo de {{ max }} foros.',
  };

  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const createButton = (): HTMLButtonElement | null =>
    host().querySelector<HTMLButtonElement>('button[data-action="create"]');

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [CommunityForumActionsComponent],
      providers: [provideFakeI18n(dictionary)],
    }).compileComponents();

    fixture = TestBed.createComponent(CommunityForumActionsComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('canManage', true);
    fixture.componentRef.setInput('readOnly', false);
    fixture.detectChanges();
  });

  describe('permission', () => {
    it('renders nothing of the management UI when the caller cannot manage forums', () => {
      fixture.componentRef.setInput('canManage', false);
      fixture.detectChanges();

      expect(createButton()).toBeNull();
      expect(host().textContent?.trim()).toBe('');
    });

    it('hides the explanation too when the caller cannot manage, even if read-only', () => {
      fixture.componentRef.setInput('canManage', false);
      fixture.componentRef.setInput('readOnly', true);
      fixture.detectChanges();

      expect(host().textContent?.trim()).toBe('');
    });
  });

  describe('create button', () => {
    it('shows "Nuevo foro" as a kit button and emits createRequested', () => {
      const spy = vi.fn();
      component.createRequested.subscribe(spy);

      expect(createButton()?.textContent?.trim()).toBe('Nuevo foro');
      expect(createButton()?.classList.contains('tpi-btn-primary')).toBe(true);
      createButton()?.click();

      expect(spy).toHaveBeenCalledTimes(1);
    });

    it('renders no menu: the menus that act on one forum live in the selector rows', () => {
      expect(host().querySelector('generic-dropdown')).toBeNull();
      expect(host().querySelector('[role="menu"], [aria-haspopup]')).toBeNull();
    });
  });

  describe('read-only community', () => {
    beforeEach(() => {
      fixture.componentRef.setInput('readOnly', true);
      fixture.detectChanges();
    });

    it('keeps the button on screen but disabled', () => {
      expect(createButton()?.getAttribute('aria-disabled')).toBe('true');
    });

    it('explains why, with text tied to the disabled button through aria-describedby', () => {
      const hint = host().querySelector('[data-role="read-only-hint"]');

      expect(hint?.textContent?.trim()).toBe(
        'La comunidad está archivada: no se pueden editar foros.',
      );
      expect(hint?.id).toBeTruthy();
      expect(createButton()?.getAttribute('aria-describedby')).toBe(hint?.id);
    });

    it('does not emit createRequested when the button is activated', () => {
      const spy = vi.fn();
      component.createRequested.subscribe(spy);

      createButton()?.click();

      expect(spy).not.toHaveBeenCalled();
    });

    it('keeps the disabled button focusable so the explanation is reachable', () => {
      expect(createButton()?.disabled).toBe(false);
    });

    it('drops the description reference once the community is writable again', () => {
      fixture.componentRef.setInput('readOnly', false);
      fixture.detectChanges();

      expect(host().querySelector('[data-role="read-only-hint"]')).toBeNull();
      expect(createButton()?.getAttribute('aria-disabled')).toBeNull();
      expect(createButton()?.hasAttribute('aria-describedby')).toBe(false);
    });
  });

  describe('forum limit', () => {
    beforeEach(() => {
      fixture.componentRef.setInput('limitReached', true);
      fixture.detectChanges();
    });

    it('keeps the button on screen but disabled, tied to the hint', () => {
      const hint = host().querySelector('[data-role="limit-hint"]');

      expect(createButton()?.getAttribute('aria-disabled')).toBe('true');
      expect(createButton()?.disabled).toBe(false);
      expect(hint?.textContent?.trim()).toBe('Llegaste al máximo de 50 foros.');
      expect(createButton()?.getAttribute('aria-describedby')).toBe(hint?.id);
    });

    it('does not emit createRequested', () => {
      const spy = vi.fn();
      component.createRequested.subscribe(spy);

      createButton()?.click();

      expect(spy).not.toHaveBeenCalled();
    });

    it('shows the read-only explanation instead when the community is also read-only', () => {
      fixture.componentRef.setInput('readOnly', true);
      fixture.detectChanges();

      expect(host().querySelector('[data-role="read-only-hint"]')).not.toBeNull();
      expect(host().querySelector('[data-role="limit-hint"]')).toBeNull();
      expect(createButton()?.getAttribute('aria-disabled')).toBe('true');
    });

    it('enables the button and drops the hint once there is room again', () => {
      fixture.componentRef.setInput('limitReached', false);
      fixture.detectChanges();

      expect(host().querySelector('[data-role="limit-hint"]')).toBeNull();
      expect(createButton()?.getAttribute('aria-disabled')).toBeNull();
      const spy = vi.fn();
      component.createRequested.subscribe(spy);
      createButton()?.click();
      expect(spy).toHaveBeenCalledTimes(1);
    });
  });
});
