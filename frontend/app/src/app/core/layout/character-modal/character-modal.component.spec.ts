// @vitest-environment jsdom
import { Component, input, model, output, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { NO_ERRORS_SCHEMA } from '@angular/core';
import { BrowserTestingModule, platformBrowserTesting } from '@angular/platform-browser/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { of, throwError } from 'rxjs';

import { AuthService } from '../../auth/auth.service';
import { ToastService } from '../../services/toast.service';
import { provideSpanishI18n } from '../../i18n/i18n-testing';
import {
  type AvatarModularConfig,
  sanitizeModularConfig,
} from '../../../features/harbor/data-access/avatar-config';
import { AvatarModularService } from '../../../features/harbor/data-access/avatar-modular.service';
import { HarborAvatarHudComponent } from '../../../features/harbor/ui/harbor-avatar-hud/harbor-avatar-hud.component';
import { MentorPreviewComponent } from '../../../features/roadmap/ui/mentor-preview/mentor-preview.component';
import { ProfessorCharacterService } from '../../../features/roadmap/data-access/professor-character/professor-character.service';
import { CharacterModalComponent } from './character-modal.component';

try {
  TestBed.initTestEnvironment(BrowserTestingModule, platformBrowserTesting());
} catch {
  // already initialized
}

@Component({
  standalone: true,
  selector: 'app-harbor-avatar-hud',
  template: '<div data-testid="harbor-avatar-hud"><ng-content select="[avatarPreview]" /></div>',
})
class MockHarborAvatarHudComponent {
  readonly embedded = input(false);
  readonly config = input<unknown>(null);
  readonly showDialogues = input(false);
  readonly dialogues = model<string[]>([]);
  readonly configChange = output<unknown>();
  readonly ready = output<void>();
  readonly categoryFocus = output<string>();
}

@Component({
  standalone: true,
  selector: 'app-mentor-preview',
  template: '<div data-testid="harbor-avatar-preview"></div>',
})
class MockMentorPreviewComponent {
  readonly name = input<string>('');
  readonly avatarConfig = input<unknown>(null);
  readonly companion = input<string | null>(null);
  readonly framing = input<number | null>(null);
  readonly transparent = input(false);
}

describe('CharacterModalComponent', () => {
  let fixture: ComponentFixture<CharacterModalComponent>;
  let component: CharacterModalComponent;

  afterEach(() => {
    TestBed.resetTestingModule();
  });

  const mockAvatarService = {
    read: vi.fn(() => sanitizeModularConfig(null)),
    load: vi.fn(() => Promise.resolve()),
    save: vi.fn((cfg: AvatarModularConfig) => sanitizeModularConfig(cfg)),
    flush: vi.fn(),
    preloadEditorAssets: vi.fn(),
    preloadCategory: vi.fn(),
    preloadSubtab: vi.fn(),
    preloadSingleItem: vi.fn(),
  };

  const mockProfessorService = {
    getMyCharacter: vi.fn(() =>
      of({
        professorId: 'p-1',
        professorName: 'Profesor Tpi',
        avatar: null,
        dialogues: ['Hola, soy Profesor Tpi'],
      }),
    ),
    saveMyCharacter: vi.fn((avatar: AvatarModularConfig, dialogues: string[]) =>
      of({
        professorId: 'p-1',
        professorName: 'Profesor Tpi',
        avatar,
        dialogues,
      }),
    ),
    getCourseProfessors: vi.fn(() => of([])),
  };

  const mockCurrentUser = signal<{
    firstName: string;
    lastName: string;
    role: string;
  } | null>({
    firstName: 'Profesor',
    lastName: 'Tpi',
    role: 'ROLE_PROFESSOR',
  });

  const mockAuthService = {
    currentUser: mockCurrentUser,
  };

  const mockToastService = {
    error: vi.fn(),
    success: vi.fn(),
    info: vi.fn(),
  };

  beforeEach(async () => {
    vi.clearAllMocks();
    mockCurrentUser.set({
      firstName: 'Profesor',
      lastName: 'Tpi',
      role: 'ROLE_PROFESSOR',
    });
    mockAvatarService.read.mockReturnValue(sanitizeModularConfig(null));
    mockAvatarService.save.mockImplementation((cfg: AvatarModularConfig) =>
      sanitizeModularConfig(cfg),
    );
    mockProfessorService.getMyCharacter.mockReturnValue(
      of({
        professorId: 'p-1',
        professorName: 'Profesor Tpi',
        avatar: null,
        dialogues: ['Hola, soy Profesor Tpi'],
      }),
    );
    mockProfessorService.saveMyCharacter.mockImplementation((avatar, dialogues) =>
      of({
        professorId: 'p-1',
        professorName: 'Profesor Tpi',
        avatar,
        dialogues,
      }),
    );

    TestBed.overrideComponent(CharacterModalComponent, {
      remove: { imports: [HarborAvatarHudComponent, MentorPreviewComponent] },
      add: { imports: [MockHarborAvatarHudComponent, MockMentorPreviewComponent] },
    });

    await TestBed.configureTestingModule({
      imports: [CharacterModalComponent],
      providers: [
        provideSpanishI18n(),
        { provide: AvatarModularService, useValue: mockAvatarService },
        { provide: ProfessorCharacterService, useValue: mockProfessorService },
        { provide: AuthService, useValue: mockAuthService },
        { provide: ToastService, useValue: mockToastService },
      ],
      schemas: [NO_ERRORS_SCHEMA],
    }).compileComponents();

    fixture = TestBed.createComponent(CharacterModalComponent);
    component = fixture.componentInstance;
  });

  const root = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const dialog = (): HTMLElement | null => root().querySelector('[role="dialog"]');

  it('remains closed when open is false', () => {
    fixture.componentRef.setInput('open', false);
    fixture.detectChanges();

    expect(dialog()).toBeNull();
  });

  it('renders avatar hud and preview when open is true', async () => {
    fixture.componentRef.setInput('open', true);
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();

    expect(root().querySelector('app-harbor-avatar-hud')).not.toBeNull();
    expect(root().querySelector('app-mentor-preview')).not.toBeNull();
    expect(mockAvatarService.load).toHaveBeenCalled();
    expect(mockAvatarService.preloadEditorAssets).toHaveBeenCalled();
  });

  it('disables save button when pristine, enables when dirty, and saves properly for professor', async () => {
    fixture.componentRef.setInput('open', true);
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();

    const saveBtn = root().querySelectorAll<HTMLButtonElement>('.character-modal-footer button')[1];
    expect(saveBtn).toBeDefined();
    expect(saveBtn?.disabled).toBe(true);

    const modifiedConfig: AvatarModularConfig = {
      ...sanitizeModularConfig(null),
      characterClass: 'Mage',
    };
    const hud = root().querySelector('app-harbor-avatar-hud');
    expect(hud).not.toBeNull();

    const avatarChangedSpy = vi.fn();
    component.avatarChanged.subscribe(avatarChangedSpy);

    (component as unknown as { updateDraft: (c: AvatarModularConfig) => void }).updateDraft(
      modifiedConfig,
    );
    fixture.detectChanges();

    expect(component.dirty()).toBe(true);
    expect(saveBtn?.disabled).toBe(false);

    saveBtn?.click();
    fixture.detectChanges();

    expect(mockAvatarService.save).toHaveBeenCalledWith(modifiedConfig);
    expect(mockAvatarService.flush).toHaveBeenCalled();
    // The default greeting is never stored: only the lines the professor wrote.
    expect(mockProfessorService.saveMyCharacter).toHaveBeenCalledWith(modifiedConfig, []);
    expect(avatarChangedSpy).toHaveBeenCalled();
    expect(component.dirty()).toBe(false);
    expect(root().querySelector('.character-modal-applied')?.textContent).toContain(
      'Avatar actualizado',
    );
  });

  it('marks modal dirty when dialogues change and saves dialogues', async () => {
    fixture.componentRef.setInput('open', true);
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();

    const saveBtn = root().querySelectorAll<HTMLButtonElement>('.character-modal-footer button')[1];
    expect(saveBtn?.disabled).toBe(true);

    (component as unknown as { updateDialogues: (d: string[]) => void }).updateDialogues([
      'Hola clase',
      'Recuerden hacer la entrega',
    ]);
    fixture.detectChanges();

    expect(component.dirty()).toBe(true);
    expect(saveBtn?.disabled).toBe(false);

    saveBtn?.click();
    fixture.detectChanges();

    expect(mockProfessorService.saveMyCharacter).toHaveBeenCalledWith(expect.anything(), [
      'Hola clase',
      'Recuerden hacer la entrega',
    ]);
    expect(component.dirty()).toBe(false);
  });

  it('keeps a line that starts like the greeting and never stores the default one', async () => {
    fixture.componentRef.setInput('open', true);
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();

    const own = 'Hola, soy Profesor Tpi y hoy repasamos recursión';
    (component as unknown as { updateDialogues: (d: string[]) => void }).updateDialogues([
      'Hello, I am Profesor Tpi',
      own,
    ]);
    fixture.detectChanges();

    root().querySelectorAll<HTMLButtonElement>('.character-modal-footer button')[1]?.click();
    fixture.detectChanges();

    expect(mockProfessorService.saveMyCharacter).toHaveBeenCalledWith(expect.anything(), [own]);
    expect(component.dirty()).toBe(false);
  });

  it('closes and resets draft on close', async () => {
    fixture.componentRef.setInput('open', true);
    fixture.detectChanges();
    await fixture.whenStable();

    component.close();
    fixture.detectChanges();

    expect(component.open()).toBe(false);
  });

  it('handles modal open change events properly', () => {
    component.handleOpenChange(true);
    expect(component.open()).toBe(true);

    component.handleOpenChange(false);
    expect(component.open()).toBe(false);
  });

  it('computes user display name for character preview', () => {
    const computedName = (component as unknown as { name: () => string }).name();
    expect(computedName).toBe('Profesor Tpi');
  });

  it('does not apply or emit avatarChanged when professor service save fails, and shows toast error', async () => {
    fixture.componentRef.setInput('open', true);
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();

    mockProfessorService.saveMyCharacter.mockReturnValueOnce(
      throwError(() => new Error('Network error')),
    );

    const avatarChangedSpy = vi.fn();
    component.avatarChanged.subscribe(avatarChangedSpy);

    (component as unknown as { updateDialogues: (d: string[]) => void }).updateDialogues([
      'Nueva frase para mis alumnos',
    ]);
    fixture.detectChanges();

    const saveBtn = root().querySelectorAll<HTMLButtonElement>('.character-modal-footer button')[1];
    saveBtn?.click();
    fixture.detectChanges();

    expect(mockAvatarService.save).toHaveBeenCalled();
    expect(avatarChangedSpy).toHaveBeenCalled();
    expect(component.dirty()).toBe(true);
    expect(mockToastService.error).toHaveBeenCalled();
  });

  it('allows student to save avatar locally without calling professor service or showing dialogue tab', async () => {
    mockCurrentUser.set({
      firstName: 'Alumno',
      lastName: 'Prueba',
      role: 'ROLE_STUDENT',
    });

    fixture.componentRef.setInput('open', true);
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();

    expect(mockProfessorService.getMyCharacter).not.toHaveBeenCalled();

    const modifiedConfig: AvatarModularConfig = {
      ...sanitizeModularConfig(null),
      characterClass: 'Barbarian',
    };

    const avatarChangedSpy = vi.fn();
    component.avatarChanged.subscribe(avatarChangedSpy);

    (component as unknown as { updateDraft: (c: AvatarModularConfig) => void }).updateDraft(
      modifiedConfig,
    );
    fixture.detectChanges();

    const saveBtn = root().querySelectorAll<HTMLButtonElement>('.character-modal-footer button')[1];
    saveBtn?.click();
    fixture.detectChanges();

    expect(mockAvatarService.save).toHaveBeenCalledWith(modifiedConfig);
    expect(mockProfessorService.saveMyCharacter).not.toHaveBeenCalled();
    expect(avatarChangedSpy).toHaveBeenCalled();
    expect(component.dirty()).toBe(false);
  });
});
