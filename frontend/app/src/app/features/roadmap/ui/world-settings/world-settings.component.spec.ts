// @vitest-environment jsdom
import '@angular/compiler';
import { Component, input, output, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { BrowserTestingModule, platformBrowserTesting } from '@angular/platform-browser/testing';
import { afterEach, describe, expect, it } from 'vitest';
import { I18nPort } from '../../../../core/i18n';
import { FakeI18nPort } from '../../../../core/i18n/i18n-testing';
import { WorldAudioPreferences } from '../../../../core/services/world-audio-preferences.service';
import { WorldSettingsComponent } from './world-settings.component';
import { AuthService } from '../../../../core/auth/auth.service';
import { PermissionsService } from '../../../../core/services/permissions.service';
import { beforeEach } from 'vitest';
import { MenuEquipmentComponent } from './menu-equipment.component';
import { MenuProfileComponent } from './menu-profile.component';

@Component({ selector: 'app-menu-profile', template: '<span>{{ draft() }}</span>' })
class RetainedProfileStub {
  readonly externalActions = input(false);
  readonly level = input<unknown>(null);
  readonly dirty = signal(false);
  save(): void {
    this.dirty.set(false);
  }
  readonly courseId = input('');
  readonly xpTotal = input<number | null>(null);
  readonly active = input(true);
  readonly avatarChanged = output<void>();
  readonly draft = signal('initial');
}

@Component({ selector: 'app-menu-equipment', template: '<p>Equipment</p>' })
class EquipmentPanelStub {
  readonly courseId = input('');
}

try {
  TestBed.initTestEnvironment(BrowserTestingModule, platformBrowserTesting());
} catch {
  /* Shared test environment. */
}

describe('WorldSettingsComponent', () => {
  const role = signal('student');
  beforeEach(() => {
    role.set('student');
    TestBed.configureTestingModule({
      providers: [
        { provide: AuthService, useValue: { roles: role } },
        {
          provide: PermissionsService,
          useValue: {
            can: (cap: string): boolean => cap === 'viewOwnInventory' && role() === 'student',
          },
        },
      ],
    });
  });
  it.each(['teacher', 'gestor', 'admin'])(
    'does not offer or instantiate student-only panels for %s',
    value => {
      role.set(value);
      TestBed.configureTestingModule({
        providers: [{ provide: I18nPort, useClass: FakeI18nPort }],
      });
      const fixture = TestBed.createComponent(WorldSettingsComponent);
      fixture.componentInstance.open.set(true);
      fixture.detectChanges();
      const root = fixture.nativeElement as HTMLElement;
      expect(root.querySelectorAll('nav button')).toHaveLength(1);
      expect(root.querySelector('nav')?.textContent).not.toContain('worldMenu.wellbeing');
      expect(root.querySelector('nav')?.textContent).not.toContain('worldMenu.equipment');
      expect(root.querySelector('nav')?.textContent).not.toContain('worldMenu.ranking');
      expect(root.querySelector('nav')?.textContent).not.toContain('worldMenu.profile');
      const state = fixture.componentInstance as unknown as { selectSection(id: string): void };
      state.selectSection('wellbeing');
      state.selectSection('inventory');
      fixture.detectChanges();
      expect(root.querySelector('app-menu-wellbeing')).toBeNull();
      expect(root.querySelector('app-menu-equipment')).toBeNull();
    },
  );
  it('removes a retained equipment panel when the session is no longer a student', () => {
    TestBed.configureTestingModule({ providers: [{ provide: I18nPort, useClass: FakeI18nPort }] });
    TestBed.overrideComponent(WorldSettingsComponent, {
      remove: { imports: [MenuEquipmentComponent] },
      add: { imports: [EquipmentPanelStub] },
    });
    const fixture = TestBed.createComponent(WorldSettingsComponent);
    fixture.componentInstance.open.set(true);
    fixture.detectChanges();
    const root = fixture.nativeElement as HTMLElement;
    [...root.querySelectorAll<HTMLButtonElement>('nav button')]
      .find(button => button.textContent?.includes('worldMenu.equipment'))!
      .click();
    fixture.detectChanges();
    expect(root.querySelector('app-menu-equipment')).not.toBeNull();
    role.set('teacher');
    fixture.detectChanges();
    expect(root.querySelector('app-menu-equipment')).toBeNull();
    expect(root.querySelector('nav')?.textContent).not.toContain('worldMenu.wellbeing');
    expect(root.querySelector('nav')?.textContent).not.toContain('worldMenu.equipment');
    expect(root.querySelector('nav')?.textContent).not.toContain('worldMenu.ranking');
    expect(root.querySelector('nav')?.textContent).not.toContain('worldMenu.profile');
    expect(root.querySelectorAll('nav button')).toHaveLength(1);
    expect(root.querySelectorAll('input[type=range]')).toHaveLength(2);
  });

  it('loads a section on first visit and keeps its edits and dialog instance when switching sections', async () => {
    TestBed.configureTestingModule({ providers: [{ provide: I18nPort, useClass: FakeI18nPort }] });
    TestBed.overrideComponent(WorldSettingsComponent, {
      remove: { imports: [MenuProfileComponent] },
      add: { imports: [RetainedProfileStub] },
    });
    await TestBed.compileComponents();
    const fixture = TestBed.createComponent(WorldSettingsComponent);
    fixture.componentInstance.open.set(true);
    fixture.detectChanges();
    const root = fixture.nativeElement as HTMLElement;
    const dialog = root.querySelector('[role=dialog]');
    expect(fixture.debugElement.query(By.directive(RetainedProfileStub))).toBeNull();
    const choose = (label: string): void => {
      [...root.querySelectorAll<HTMLButtonElement>('nav button')]
        .find(button => button.textContent?.includes(label))
        ?.click();
      fixture.detectChanges();
    };
    choose('worldMenu.profile');
    const profile = fixture.debugElement.query(By.directive(RetainedProfileStub))
      .componentInstance as RetainedProfileStub;
    profile.draft.set('pending appearance');
    choose('worldSettings.title');
    choose('worldMenu.profile');
    expect(fixture.debugElement.query(By.directive(RetainedProfileStub)).componentInstance).toBe(
      profile,
    );
    expect(root.textContent).toContain('pending appearance');
    expect(root.querySelector('[role=dialog]')).toBe(dialog);
  });

  it('still closes with Escape from a focused slider without showing an ESC explanation', async () => {
    TestBed.configureTestingModule({ providers: [{ provide: I18nPort, useClass: FakeI18nPort }] });
    TestBed.overrideComponent(WorldSettingsComponent, {
      set: { styleUrl: undefined, styleUrls: [], styles: [] },
    });
    await TestBed.compileComponents();
    const fixture = TestBed.createComponent(WorldSettingsComponent);
    fixture.componentInstance.open.set(true);
    fixture.detectChanges();
    const root = fixture.nativeElement as HTMLElement;
    const slider = root.querySelector<HTMLInputElement>('input[type=range]')!;
    slider.focus();
    slider.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
    fixture.detectChanges();
    expect(fixture.componentInstance.open()).toBe(false);
    expect(root.querySelector('[role=dialog]')).toBeNull();
  });
  it('keeps the menu compact without repeated headings, descriptions or an ESC badge', async () => {
    TestBed.configureTestingModule({ providers: [{ provide: I18nPort, useClass: FakeI18nPort }] });
    TestBed.overrideComponent(WorldSettingsComponent, {
      set: { styleUrl: undefined, styleUrls: [], styles: [] },
    });
    await TestBed.compileComponents();
    const fixture = TestBed.createComponent(WorldSettingsComponent);
    fixture.componentInstance.open.set(true);
    fixture.detectChanges();
    const root = fixture.nativeElement as HTMLElement;
    expect(root.querySelector('.tpi-modal-head p')).toBeNull();
    expect(root.querySelectorAll('.world-settings-content h3')).toHaveLength(2);
    expect(root.querySelector('kbd')).toBeNull();
    expect(root.textContent).not.toContain('worldSettings.musicHint');
    expect(root.textContent).not.toContain('worldSettings.soundEffectsHint');
    expect(root.querySelector('nav')?.textContent).toContain('worldMenu.wellbeing');
    expect(root.querySelector('nav')?.textContent).not.toContain('worldMenu.ranking');
    expect(root.querySelector('nav')?.textContent).toContain('worldMenu.profile');
    expect(root.querySelector('nav')?.textContent).toContain('worldMenu.equipment');
  });
  afterEach(() => {
    TestBed.resetTestingModule();
    localStorage.clear();
  });

  it('opens on unified options and applies volume changes immediately', async () => {
    TestBed.configureTestingModule({ providers: [{ provide: I18nPort, useClass: FakeI18nPort }] });
    TestBed.overrideComponent(WorldSettingsComponent, {
      set: { styleUrl: undefined, styleUrls: [], styles: [] },
    });
    await TestBed.compileComponents();
    const fixture = TestBed.createComponent(WorldSettingsComponent);
    fixture.componentInstance.open.set(true);
    fixture.detectChanges();
    const root = fixture.nativeElement as HTMLElement;
    const sliders = root.querySelectorAll<HTMLInputElement>('input[type=range]');
    expect(sliders.length).toBe(2);
    expect(root.querySelector('generic-segmented')).not.toBeNull();
    expect(root.querySelector('generic-switch')).not.toBeNull();
    expect(root.querySelectorAll('nav button')).toHaveLength(4);
    expect(root.querySelector('.world-menu-subnav')).toBeNull();
    const cameraChanges: string[] = [];
    fixture.componentInstance.cameraChange.subscribe(value => cameraChanges.push(value));
    root.querySelector<HTMLButtonElement>('generic-segmented button')?.click();
    expect(cameraChanges).toEqual(['first']);
    const effectChanges: boolean[] = [];
    fixture.componentInstance.effectsChange.subscribe(value => effectChanges.push(value));
    const toggle = root.querySelector<HTMLInputElement>('input[role=switch]')!;
    toggle.checked = false;
    toggle.dispatchEvent(new Event('change', { bubbles: true }));
    expect(effectChanges).toEqual([false]);
    expect(sliders[1].value).toBe('50');
    sliders[0].value = '72';
    sliders[0].dispatchEvent(new Event('input', { bubbles: true }));
    expect(TestBed.inject(WorldAudioPreferences).music()).toBe(72);
  });

  it('shows only the options section when optionsOnly is enabled', async () => {
    TestBed.configureTestingModule({ providers: [{ provide: I18nPort, useClass: FakeI18nPort }] });
    TestBed.overrideComponent(WorldSettingsComponent, {
      set: { styleUrl: undefined, styleUrls: [], styles: [] },
    });
    await TestBed.compileComponents();
    const fixture = TestBed.createComponent(WorldSettingsComponent);
    fixture.componentRef.setInput('optionsOnly', true);
    fixture.componentRef.setInput('overview', true);
    fixture.componentInstance.open.set(true);
    fixture.detectChanges();
    const root = fixture.nativeElement as HTMLElement;
    const navButtons = root.querySelectorAll('nav button');
    expect(navButtons).toHaveLength(1);
    expect(navButtons[0]?.textContent).toContain('worldSettings.title');
    expect(root.querySelectorAll('input[type=range]')).toHaveLength(2);
    expect(root.querySelector('generic-segmented')).not.toBeNull();
    expect(root.querySelector('generic-switch')).not.toBeNull();
  });
});
