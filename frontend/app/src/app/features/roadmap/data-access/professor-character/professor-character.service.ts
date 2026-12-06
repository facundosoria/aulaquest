import { inject, Injectable } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { Observable, of } from 'rxjs';
import { catchError, map, tap } from 'rxjs/operators';
import { environment } from '../../../../../environments/environment';
import type { ApiResponse } from '../../../../core/models';
import type { AvatarModularConfig } from '../../../harbor/data-access/avatar-config';
import { AuthService } from '../../../../core/auth/auth.service';
import { skipErrorToast } from '../../../../core/http/http-context-tokens';

import type { ProfessorCharacter } from '../../domain/npc/professor-character.model';
export type { ProfessorCharacter };

interface BackendProfessorCharacter {
  professor_id?: string;
  professorId?: string;
  professor_name?: string;
  professorName?: string;
  avatar: AvatarModularConfig | null;
  dialogues: string[];
}

const PROF_LOCAL_STORAGE_PREFIX = 'tpi.professor_character';

@Injectable({ providedIn: 'root' })
export class ProfessorCharacterService {
  private readonly http = inject(HttpClient);
  private readonly auth = inject(AuthService);
  private readonly basePath = `${environment.apiUrl}/roadmap`;

  getMyCharacter(): Observable<ProfessorCharacter> {
    return this.http
      .get<ApiResponse<BackendProfessorCharacter> | BackendProfessorCharacter>(
        `${this.basePath}/professors/me/character`,
        { context: skipErrorToast() },
      )
      .pipe(
        map(res => this.adapt(res, true)),
        tap(char => this.saveToLocal(char)),
        catchError(() => of(this.loadFromLocal())),
      );
  }

  saveMyCharacter(
    avatar: AvatarModularConfig,
    dialogues: string[],
  ): Observable<ProfessorCharacter> {
    return this.http
      .put<ApiResponse<BackendProfessorCharacter> | BackendProfessorCharacter>(
        `${this.basePath}/professors/me/character`,
        {
          avatar,
          dialogues,
        },
        { context: skipErrorToast() },
      )
      .pipe(
        map(res => this.adapt(res)),
        tap(char => this.saveToLocal(char)),
      );
  }

  getCourseProfessors(courseCohortId: string): Observable<ProfessorCharacter[]> {
    return this.http
      .get<ApiResponse<BackendProfessorCharacter[]> | BackendProfessorCharacter[]>(
        `${this.basePath}/cohorts/${courseCohortId}/professors/characters`,
        { context: skipErrorToast() },
      )
      .pipe(
        map(res => {
          const rawList = Array.isArray(res)
            ? res
            : res &&
                typeof res === 'object' &&
                'data' in res &&
                Array.isArray((res as { data: unknown }).data)
              ? (res as { data: unknown[] }).data
              : [];
          const list = rawList.map(item => this.adapt(item, false));
          const myId = this.auth.currentUser()?.id;
          return myId ? list.filter(p => p.professorId !== myId) : list;
        }),
        catchError(() => of([])),
      );
  }

  private storageKey(): string {
    const user = this.auth.currentUser();
    return user?.id
      ? `${PROF_LOCAL_STORAGE_PREFIX}.${user.id}`
      : `${PROF_LOCAL_STORAGE_PREFIX}.anonymous`;
  }

  private resolveProfessorName(candidateName?: string | null): string {
    if (candidateName?.trim()) {
      return candidateName.trim();
    }
    const user = this.auth.currentUser();
    const parts = [user?.firstName, user?.lastName].filter(Boolean).join(' ').trim();
    return parts;
  }

  private buildLocal(avatar: AvatarModularConfig | null, dialogues: string[]): ProfessorCharacter {
    const user = this.auth.currentUser();
    const name = this.resolveProfessorName();
    return {
      professorId: user?.id ?? 'prof-local',
      professorName: name,
      avatar,
      dialogues: dialogues.filter(Boolean),
    };
  }

  private loadFromLocal(): ProfessorCharacter {
    try {
      const raw = localStorage.getItem(this.storageKey());
      if (raw) {
        const parsed = JSON.parse(raw) as Partial<ProfessorCharacter>;
        const user = this.auth.currentUser();
        const name = this.resolveProfessorName(parsed.professorName);
        return {
          professorId: parsed.professorId ?? user?.id ?? 'prof-local',
          professorName: name,
          avatar: parsed.avatar ?? null,
          dialogues: Array.isArray(parsed.dialogues) ? parsed.dialogues : [],
        };
      }
    } catch {
      // ignore
    }

    return this.buildLocal(null, []);
  }

  private saveToLocal(char: ProfessorCharacter): void {
    try {
      localStorage.setItem(this.storageKey(), JSON.stringify(char));
    } catch {
      // ignore
    }
  }

  private adapt(raw: unknown, isMyCharacter = false): ProfessorCharacter {
    const rawObj = raw && typeof raw === 'object' ? (raw as Record<string, unknown>) : null;
    const item =
      rawObj && 'data' in rawObj && rawObj['data']
        ? (rawObj['data'] as BackendProfessorCharacter)
        : (raw as BackendProfessorCharacter);
    const user = this.auth.currentUser();
    const rawName = item?.professorName ?? item?.professor_name;
    const rawId = item?.professorId ?? item?.professor_id;
    const name = isMyCharacter ? this.resolveProfessorName(rawName) : (rawName?.trim() ?? '');

    return {
      professorId: rawId ?? (isMyCharacter ? (user?.id ?? 'prof-local') : ''),
      professorName: name,
      avatar: item?.avatar ?? null,
      dialogues: Array.isArray(item?.dialogues) ? item.dialogues.filter(Boolean) : [],
    };
  }
}
