import { HttpClient, HttpContext, HttpResourceRef } from '@angular/common/http';
import {
  Injectable,
  Injector,
  computed,
  effect,
  inject,
  runInInjectionContext,
  signal,
  untracked,
} from '@angular/core';

import { HttpGenericService } from '../../../http/http-generic.service';
import { SKIP_ERROR_TOAST } from '../../../interceptors/auth.interceptor';
import { ApiResponse } from '../../../models/api-response.model';
import {
  STUDENT_PET_ENDPOINT,
  normalizeStudentPetResponse,
  type StudentPetResponse,
} from '../../../roadmap/student-pet.contract';
import { TokenStoreService } from '../../../services/token-store.service';
import type { HelpMascot, HelpMascotSource } from '../help-hint.models';
import { petSpec, type PetVariant } from './help-mascot.catalog';

/**
 * `localStorage` key where the Harbor dock keeps the equipped avatar (and its pet). It is the same
 * key as `MODULAR_CONFIG_KEY` of `features/harbor/data-access/avatar-config`: it is repeated here
 * because `core` does not import from a feature, and a spec fails as soon as the two differ.
 */
export const LOCAL_PET_STORAGE_KEY = 'modular_character_config';

/** Adapts the shared Roadmap pet contract to the mascot renderer's lowercase model. */
export function helpMascotFromStudentPet(
  dto: StudentPetResponse | null | undefined,
): HelpMascot | null {
  const pet = normalizeStudentPetResponse(dto);
  if (!pet) return null;

  const kind = pet.id.toLowerCase();
  const spec = petSpec(kind, pet.color);
  if (!spec) return null;

  return spec.variant ? { kind, variant: spec.variant } : { kind };
}

/** What the dock left in storage: the raw text (to notice a change) and the pet it names. */
interface LocalPet {
  readonly signature: string;
  /** `undefined` when nothing is stored, `null` when the stored pet is "none" or unknown. */
  readonly pet: HelpMascot | null | undefined;
}

/** Pets the dock no longer offers: they read as "none", like in the Harbor config. */
const LEGACY_PETS: readonly string[] = ['frog', 'dragonfly', 'salamander', 'dog', 'bull'];

/** True for a saved variant that reads `B`: any other value (or none) is the first variant. */
function isVariantB(value: unknown): boolean {
  return typeof value === 'string' && value.trim().toUpperCase() === 'B';
}

function readLocalPet(): LocalPet {
  let raw: string | null = null;
  try {
    raw = localStorage.getItem(LOCAL_PET_STORAGE_KEY);
  } catch {
    // Storage blocked: it reads as absent.
  }
  if (!raw) return { signature: '', pet: undefined };

  let config: { pet?: unknown; chickenVariant?: unknown; robotVariant?: unknown } | null;
  try {
    config = JSON.parse(raw) as typeof config;
  } catch {
    // Corrupt storage reads as absent.
    return { signature: '', pet: undefined };
  }
  if (!config || typeof config !== 'object') return { signature: '', pet: undefined };

  // The same reading as the Harbor config: no pet saved is its default drone, and an old pet is none.
  const saved = typeof config.pet === 'string' ? config.pet.trim().toLowerCase() : '';
  const rawPet = LEGACY_PETS.includes(saved) ? 'none' : saved || 'drone';
  if (rawPet === 'none') return { signature: raw, pet: null };

  let variant: PetVariant | undefined;
  if (rawPet === 'chicken') {
    variant = isVariantB(config.chickenVariant) ? 'B' : 'A';
  } else if (rawPet === 'robot') {
    variant = isVariantB(config.robotVariant) ? 'B' : 'A';
  }

  const spec = petSpec(rawPet, variant);
  if (!spec) return { signature: raw, pet: null };
  return {
    signature: raw,
    pet: spec.variant ? { kind: rawPet, variant: spec.variant } : { kind: rawPet },
  };
}

/**
 * Reads the pet equipped in the local avatar configuration (`localStorage`), if present.
 * - Returns `undefined` if no local configuration is stored.
 * - Returns `null` if the config has no pet, has `'none'`, or points to an unknown pet.
 * - Returns `{ kind, variant? }` if the pet belongs to the 20-pet catalog.
 */
export function readLocalStudentPet(): HelpMascot | null | undefined {
  return readLocalPet().pet;
}

/**
 * Gives the help the pet of the authenticated student, from `GET /api/roadmap/students/me/pet`.
 *
 * - Only a student has a mascot: a professor or an admin never gets one, whatever a student left
 *   saved in the same browser.
 * - Roadmap is asked once per user, as soon as the first help of the page is drawn, and its answer is
 *   the truth: also when it says "no pet", the pet another student left in `localStorage` is not shown.
 *   While it has not answered, or when it cannot be reached, there is no mascot: what is saved in
 *   the browser may belong to another student.
 * - The pet saved by the Harbor dock only counts when it changes after that answer (the student
 *   picked another one in the dock, in this session).
 *
 * The question is an `HttpGenericService.resource()` created on the first help of a student, so it
 * does not exist (and nothing is asked) for a professor or in a page without help. Root service
 * injections are optional: the specs of many screens replace the session or the HTTP services with
 * partial doubles, and a mascot, which is decoration, must never break a screen. Those specs need
 * nothing extra. The session is read from `TokenStoreService` only: `AuthService` is not created here.
 */
@Injectable({ providedIn: 'root' })
export class HelpMascotSourceService implements HelpMascotSource {
  private readonly injector = inject(Injector);
  private readonly httpClient = inject(HttpClient, { optional: true });
  private readonly http = this.httpClient ? inject(HttpGenericService, { optional: true }) : null;
  private readonly tokenStore = this.httpClient
    ? inject(TokenStoreService, { optional: true })
    : null;

  /** The question to Roadmap; `null` until a student's first help is drawn (or if it cannot be asked). */
  private readonly answer = signal<HttpResourceRef<
    ApiResponse<StudentPetResponse> | undefined
  > | null>(null);
  /** The pet a student picked in the dock after Roadmap answered, for that user. */
  private readonly dock = signal<{ userKey: string; pet: HelpMascot | null } | null>(null);
  /** The pet of the dock when there is nobody to ask. */
  private readonly dockOnly = signal<HelpMascot | null>(null);
  /** What the dock had saved when Roadmap answered (or the last time the help looked). */
  private seenLocal = '';

  readonly mascot = computed<HelpMascot | null>(() => {
    if (!this.isStudent()) return null;
    const dock = this.dock();
    if (dock?.userKey === this.currentUserKey()) return dock.pet;
    const answer = this.answer();
    if (!answer) return this.dockOnly();
    switch (answer.status()) {
      case 'resolved':
        return helpMascotFromStudentPet(answer.value()?.data);
      case 'error':
        // Roadmap cannot be reached: what the browser keeps may be another student's pet.
        return null;
      default:
        // Not answered yet, or asking again for another user: no mascot meanwhile.
        return null;
    }
  });

  /**
   * Prepares the student's pet:
   * 1. Asks Roadmap once per user (the first time a student's help calls this).
   * 2. Afterwards, follows a pet the student picks in the Harbor dock (`localStorage`).
   */
  load(): void {
    if (!this.isStudent()) return;
    const local = readLocalPet();

    const answer = this.answer() ?? this.startAsking();
    if (!answer) {
      // Nobody to ask: the pet of the dock is all there is.
      this.dockOnly.set(local.pet ?? null);
      return;
    }

    const status = answer.status();
    if ((status === 'resolved' || status === 'error') && local.signature !== this.seenLocal) {
      this.seenLocal = local.signature;
      if (local.pet !== undefined)
        this.dock.set({ userKey: this.currentUserKey(), pet: local.pet });
    }
  }

  private startAsking(): HttpResourceRef<ApiResponse<StudentPetResponse> | undefined> | null {
    const http = this.http;
    if (!http || typeof http.resource !== 'function') return null;
    const answer = runInInjectionContext(this.injector, () => {
      const pet = http.resource<ApiResponse<StudentPetResponse>>(() => {
        if (!this.isStudent()) return undefined;
        // Another user is another question.
        this.currentUserKey();
        return {
          url: STUDENT_PET_ENDPOINT,
          context: new HttpContext().set(SKIP_ERROR_TOAST, true),
        };
      });
      // What the dock had saved at the moment Roadmap answered: a later change is the student's.
      effect(() => {
        const status = pet.status();
        if (status === 'resolved' || status === 'error') {
          untracked(() => (this.seenLocal = readLocalPet().signature));
        }
      });
      return pet;
    });
    this.answer.set(answer);
    return answer;
  }

  private isStudent(): boolean {
    const roles = readSignal(this.tokenStore?.roles);
    return Array.isArray(roles) && roles.includes('STUDENT');
  }

  private currentUserKey(): string {
    const tokenUserId = readSignal(this.tokenStore?.userId);
    return typeof tokenUserId === 'string' ? tokenUserId : 'student';
  }
}

/**
 * Reads a signal of a session service, or `undefined` when it is not there.
 *
 * Every screen with a help asks for the mascot as soon as it is shown, and the specs of many
 * screens replace the session services with partial doubles (no `roles`, no `userId`). The mascot
 * is decorative: it must never break a screen, so a missing signal just means no mascot.
 */
function readSignal(source: unknown): unknown {
  return typeof source === 'function' ? (source as () => unknown)() : undefined;
}
