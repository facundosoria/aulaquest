import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { Observable, of, throwError } from 'rxjs';
import { describe, expect, it, vi } from 'vitest';
import { HttpErrorResponse } from '@angular/common/http';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { AuthService } from '../../../../core/auth/auth.service';
import { HttpGenericService } from '../../../../core/http';
import { TokenStoreService } from '../../../../core/services/token-store.service';
import { AdminUser } from '../../../admin/data-access/admin-users.model';
import { AdminUsersService } from '../../../admin/data-access/admin-users.service';
import { CoursesService } from '../../../courses/data-access/courses.service';
import { ChatService } from '../../data-access/chat.service';
import { ChatDeskComponent } from './chat-desk.component';

describe('ChatDeskComponent', () => {
  let fixture: ComponentFixture<ChatDeskComponent>;

  it('hides previously loaded administrators when a directory refresh fails', async () => {
    const admin: AdminUser = {
      id: 'admin-1',
      firstNames: 'Ada',
      lastNames: 'Admin',
      email: 'ada@example.test',
      role: 'ADMIN',
      accountStatus: 'ACTIVE',
    };
    const listUsers = vi.fn<(options?: { quiet?: boolean }) => Observable<AdminUser[]>>();
    listUsers
      .mockReturnValueOnce(of([admin]))
      .mockReturnValueOnce(throwError(() => new Error('Directory unavailable')));

    await TestBed.configureTestingModule({
      imports: [ChatDeskComponent],
      providers: [
        provideSpanishI18n(),
        provideRouter([]),
        {
          provide: AuthService,
          useValue: { currentUser: signal({ id: 'current-user' }) },
        },
        {
          provide: TokenStoreService,
          useValue: {
            roles: signal(['ADMIN']),
            userId: signal('current-user'),
          },
        },
        {
          provide: CoursesService,
          useValue: { getMyCohorts: () => of([]) },
        },
        {
          provide: AdminUsersService,
          useValue: { listUsers },
        },
        {
          provide: ChatService,
          useValue: {
            access: () => ({ value: signal(undefined) }),
            openConversation: () => of({ id: 'conversation-1' }),
          },
        },
        {
          provide: HttpGenericService,
          useValue: { get: () => of({ content: [] }) },
        },
      ],
    }).compileComponents();

    fixture = TestBed.createComponent(ChatDeskComponent);
    fixture.detectChanges();

    expect((fixture.nativeElement as HTMLElement).textContent).toContain('Ada Admin · Admin');

    fixture.componentInstance.reload();
    fixture.detectChanges();

    const content = (fixture.nativeElement as HTMLElement).textContent ?? '';
    expect(content).toContain('No pudimos cargar Administración');
    expect(content).not.toContain('Ada Admin · Admin');
    expect(listUsers).toHaveBeenCalledTimes(2);
  });

  it('treats a 403 Forbidden as an empty directory, not an error callout', async () => {
    const listUsers = vi.fn<(options?: { quiet?: boolean }) => Observable<AdminUser[]>>();
    listUsers.mockReturnValueOnce(
      throwError(() => new HttpErrorResponse({ status: 403, statusText: 'Forbidden' })),
    );

    await TestBed.configureTestingModule({
      imports: [ChatDeskComponent],
      providers: [
        provideSpanishI18n(),
        provideRouter([]),
        {
          provide: AuthService,
          useValue: { currentUser: signal({ id: 'current-user' }) },
        },
        {
          provide: TokenStoreService,
          useValue: {
            roles: signal(['ADMIN']),
            userId: signal('current-user'),
          },
        },
        {
          provide: CoursesService,
          useValue: { getMyCohorts: () => of([]) },
        },
        {
          provide: AdminUsersService,
          useValue: { listUsers },
        },
        {
          provide: ChatService,
          useValue: {
            access: () => ({ value: signal(undefined) }),
            openConversation: () => of({ id: 'conversation-1' }),
          },
        },
        {
          provide: HttpGenericService,
          useValue: { get: () => of({ content: [] }) },
        },
      ],
    }).compileComponents();

    fixture = TestBed.createComponent(ChatDeskComponent);
    fixture.detectChanges();

    const content = (fixture.nativeElement as HTMLElement).textContent ?? '';
    // No error callout: the 403 is treated as an empty directory
    expect(content).not.toContain('No pudimos cargar Administración');
    // Empty state: "no admins"
    expect(content).toContain('No hay administradores para abrir un chat.');
  });
});
