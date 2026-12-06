import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { of } from 'rxjs';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import { NotificationMuteService } from './notification-mute.service';
import { NotificationPreferencesService } from './services/notification-preferences.service';

describe('NotificationMuteService', () => {
  let service: NotificationMuteService;
  let categoriesSignal: ReturnType<typeof signal<Record<string, boolean>>>;
  let mockPreferences: {
    categories: ReturnType<typeof signal<Record<string, boolean>>>;
    setCategoryEnabled: ReturnType<typeof vi.fn>;
    updatePreferences: ReturnType<typeof vi.fn>;
  };

  beforeEach(() => {
    TestBed.resetTestingModule();
    categoriesSignal = signal<Record<string, boolean>>({
      MENSAJES: true,
      DESAFIOS: true,
      NOTAS: true,
      SUBASTAS: true,
      COMUNIDAD: true,
      SISTEMA: true,
    });

    mockPreferences = {
      categories: categoriesSignal,
      setCategoryEnabled: vi.fn(),
      updatePreferences: vi.fn(() => of({})),
    };

    TestBed.configureTestingModule({
      providers: [
        NotificationMuteService,
        { provide: NotificationPreferencesService, useValue: mockPreferences },
      ],
    });

    service = TestBed.inject(NotificationMuteService);
  });

  it('reports not muted when all categories are enabled', () => {
    expect(service.isMuted('CHALLENGES')).toBe(false);
    expect(service.isMuted('GRADES')).toBe(false);
    expect(service.isMuted('ALERTS')).toBe(false);
    expect(service.isMuted('CHAT')).toBe(false);
  });

  it('mutes both GRADES and ALERTS when NOTAS is disabled', () => {
    categoriesSignal.set({
      MENSAJES: true,
      DESAFIOS: true,
      NOTAS: false,
      SUBASTAS: true,
      SISTEMA: true,
    });
    TestBed.flushEffects();

    expect(service.isMuted('GRADES')).toBe(true);
    expect(service.isMuted('ALERTS')).toBe(true);
    expect(service.isMuted('CHALLENGES')).toBe(false);
  });

  it('toggles category mute on and off via preferences', () => {
    service.toggle('CHALLENGES');

    expect(mockPreferences.setCategoryEnabled).toHaveBeenCalledWith('DESAFIOS', false);
    expect(mockPreferences.updatePreferences).toHaveBeenCalledWith({
      categories: { DESAFIOS: false },
    });
  });

  it('mutes the COMMUNITY tab when COMUNIDAD is off, not when SISTEMA is (issue #379)', () => {
    categoriesSignal.set({ ...categoriesSignal(), SISTEMA: false, COMUNIDAD: true });
    TestBed.flushEffects();

    expect(service.isMuted('SYSTEM')).toBe(true);
    expect(service.isMuted('COMMUNITY')).toBe(false);

    categoriesSignal.set({ ...categoriesSignal(), SISTEMA: true, COMUNIDAD: false });
    TestBed.flushEffects();

    expect(service.isMuted('COMMUNITY')).toBe(true);
    expect(service.isMuted('SYSTEM')).toBe(false);
  });

  it('saves COMUNIDAD when the COMMUNITY tab is toggled', () => {
    service.toggle('COMMUNITY');

    expect(mockPreferences.setCategoryEnabled).toHaveBeenCalledWith('COMUNIDAD', false);
    expect(mockPreferences.updatePreferences).toHaveBeenCalledWith({
      categories: { COMUNIDAD: false },
    });
  });

  it('resets in-memory muted state', () => {
    categoriesSignal.set({
      MENSAJES: false,
      DESAFIOS: false,
      NOTAS: false,
      SUBASTAS: false,
      SISTEMA: false,
    });
    TestBed.flushEffects();

    expect(service.muted().size).toBeGreaterThan(0);
    service.reset();
    expect(service.muted().size).toBe(0);
  });
});
