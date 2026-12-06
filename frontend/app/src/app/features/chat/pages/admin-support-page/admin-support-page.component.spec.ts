import '@angular/compiler';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { BrowserTestingModule, platformBrowserTesting } from '@angular/platform-browser/testing';
import { Router, provideRouter } from '@angular/router';
import { of } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

try {
  TestBed.initTestEnvironment(BrowserTestingModule, platformBrowserTesting());
} catch {
  // Already initialized by test runner
}

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { DirectoryUser } from '../../data-access/admin-support.models';
import { AdminSupportService } from '../../data-access/admin-support.service';
import { AdminSupportPageComponent } from './admin-support-page.component';

const USERS: DirectoryUser[] = [
  {
    id: 'u-1',
    firstNames: 'Ana',
    lastNames: 'Pérez',
    fullName: 'Ana Pérez',
    email: 'usuario14@example.com',
    role: 'STUDENT',
  },
  {
    id: 'u-2',
    firstNames: 'Bruno',
    lastNames: 'Gómez',
    fullName: 'Bruno Gómez',
    email: 'usuario58@example.com',
    role: 'PROFESSOR',
  },
];

class MockAdminSupportService {
  readonly search = signal('');
  readonly usersValue = signal<DirectoryUser[]>(USERS);

  readonly users = this.usersValue.asReadonly();

  readonly directory = {
    value: signal<{ content: DirectoryUser[] } | undefined>({ content: USERS }),
    isLoading: signal(false),
    error: signal<unknown>(null),
    reload: vi.fn(),
  };

  readonly openSupportConversation = vi.fn(() => of({ id: 'conv-1' }));
}

describe('AdminSupportPageComponent', () => {
  let fixture: ComponentFixture<AdminSupportPageComponent>;
  let service: MockAdminSupportService;
  let router: Router;

  beforeEach(async () => {
    TestBed.resetTestingModule();
    service = new MockAdminSupportService();

    await TestBed.configureTestingModule({
      imports: [AdminSupportPageComponent],
      providers: [
        provideRouter([]),
        provideSpanishI18n(),
        { provide: AdminSupportService, useValue: service },
      ],
    }).compileComponents();

    router = TestBed.inject(Router);
    vi.spyOn(router, 'navigate').mockResolvedValue(true);
    fixture = TestBed.createComponent(AdminSupportPageComponent);
    fixture.detectChanges();
  });

  afterEach(() => {
    fixture?.destroy();
    TestBed.resetTestingModule();
    vi.restoreAllMocks();
  });

  it('delegates search changes to the service and resets the selection', () => {
    fixture.componentInstance.selectUser('u-1');
    fixture.componentInstance.onSearchChange('ana');

    expect(service.search()).toBe('ana');
    expect(fixture.componentInstance.selectedUserId()).toBeNull();
  });

  it('opens the support conversation and navigates to it', () => {
    fixture.componentInstance.selectUser('u-1');
    fixture.componentInstance.reason.set('verificar incidente');

    fixture.componentInstance.openSupport();

    expect(service.openSupportConversation).toHaveBeenCalledWith(
      {
        id: 'u-1',
        firstNames: 'Ana',
        lastNames: 'Pérez',
        fullName: 'Ana Pérez',
        email: 'usuario14@example.com',
        role: 'STUDENT',
      },
      'verificar incidente',
    );
    expect(router.navigate).toHaveBeenCalledWith(['/chat/direct', 'conv-1']);
  });

  it('does not open while there is no reason', () => {
    fixture.componentInstance.selectUser('u-1');
    fixture.componentInstance.openSupport();

    expect(service.openSupportConversation).not.toHaveBeenCalled();
  });
});
