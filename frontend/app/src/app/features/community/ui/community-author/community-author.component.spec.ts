import { ComponentFixture, TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it } from 'vitest';

import { I18nPort } from '../../../../core/i18n';
import { provideSwitchableI18n } from '../../../../core/i18n/i18n-testing';
import { CommunityAuthorComponent } from './community-author.component';

const UUID = 'd249ab58-85b9-4a91-9727-411cdd934abc';

describe('CommunityAuthorComponent', () => {
  let fixture: ComponentFixture<CommunityAuthorComponent>;
  let host: HTMLElement;

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [CommunityAuthorComponent],
      providers: [provideSwitchableI18n()],
    });
    fixture = TestBed.createComponent(CommunityAuthorComponent);
    host = fixture.nativeElement as HTMLElement;
  });

  it('keeps a long display name complete and safely escaped without adding an avatar by default', () => {
    const name = `María ${'Fernández '.repeat(30)}<script>alert(1)</script>`;
    fixture.componentRef.setInput('name', name);
    fixture.detectChanges();

    expect(host.querySelector('generic-text')?.textContent?.trim()).toBe(name.trim());
    expect(host.querySelector('script')).toBeNull();
    expect(host.querySelector('generic-avatar')).toBeNull();
  });

  it.each([undefined, null, '', '  ', UUID, `  ${UUID.toUpperCase()}  `])(
    'uses the translated fallback for author %j and reacts to language changes',
    async name => {
      fixture.componentRef.setInput('name', name);
      fixture.detectChanges();
      expect(host.querySelector('generic-text')?.textContent?.trim()).toBe('Autor desconocido');
      expect(host.textContent?.toLowerCase()).not.toContain(UUID);

      await TestBed.inject(I18nPort).setLang('en');
      fixture.detectChanges();
      expect(host.querySelector('generic-text')?.textContent?.trim()).toBe('Unknown author');
    },
  );

  it('trims a real name and refreshes a previously unknown author when a public name arrives', () => {
    fixture.detectChanges();
    expect(host.querySelector('generic-text')?.textContent?.trim()).toBe('Autor desconocido');

    fixture.componentRef.setInput('name', '  Lucía López  ');
    fixture.detectChanges();
    expect(host.querySelector('generic-text')?.textContent?.trim()).toBe('Lucía López');
  });

  it('preserves the optional avatar as decoration beside the visible author name', () => {
    fixture.componentRef.setInput('name', 'Lucía López');
    fixture.componentRef.setInput('showAvatar', true);
    fixture.componentRef.setInput('avatarUrl', '/avatars/lucia.png');
    fixture.detectChanges();

    expect(host.querySelector('generic-avatar img')?.getAttribute('src')).toBe(
      '/avatars/lucia.png',
    );
    expect(host.querySelector('generic-avatar')?.getAttribute('aria-hidden')).toBe('true');
    expect(host.querySelector('generic-text')?.textContent?.trim()).toBe('Lucía López');
  });

  it('shows the initials when the person has no avatar', () => {
    fixture.componentRef.setInput('name', 'Lucia Lopez');
    fixture.componentRef.setInput('showAvatar', true);
    fixture.componentRef.setInput('avatarUrl', null);
    fixture.detectChanges();

    expect(host.querySelector('generic-avatar img')).toBeNull();
    expect(host.querySelector('generic-avatar .tpi-initials')?.textContent?.trim()).toBe('LL');
  });

  it('falls back to the initials when the avatar image fails and retries a new address', () => {
    fixture.componentRef.setInput('name', 'Lucia Lopez');
    fixture.componentRef.setInput('showAvatar', true);
    fixture.componentRef.setInput('avatarUrl', '/avatars/broken.png');
    fixture.detectChanges();

    host.querySelector('generic-avatar img')!.dispatchEvent(new Event('error'));
    fixture.detectChanges();
    expect(host.querySelector('generic-avatar img')).toBeNull();
    expect(host.querySelector('generic-avatar .tpi-initials')).toBeTruthy();

    fixture.componentRef.setInput('avatarUrl', '/avatars/fixed.png');
    fixture.detectChanges();
    expect(host.querySelector('generic-avatar img')?.getAttribute('src')).toBe(
      '/avatars/fixed.png',
    );
  });
});
