import { HttpContext } from '@angular/common/http';
import { Injectable, computed, effect, inject, signal, untracked } from '@angular/core';

import { Observable, tap } from 'rxjs';

import { AuthService } from '../../../core/auth/auth.service';
import { HttpGenericService } from '../../../core/http/http-generic.service';
import { SKIP_ERROR_TOAST } from '../../../core/interceptors/auth.interceptor';
import { TokenStoreService } from '../../../core/services/token-store.service';
import {
  isNoteUuid,
  liveNotes,
  normalizeNoteText,
  noteCandidates,
  NOTES_PEER_LIMIT,
  notesProblemKey,
  reconcileNotes,
} from './notes.logic';
import { EphemeralNote, NotePerson, NotesFeed, NotesSnapshot } from './notes.models';

interface NotesContext {
  readonly enabled: boolean;
  readonly cohortId: string | null;
  readonly peerIds: readonly string[];
  readonly adminRole: string | null;
}

const ENDPOINT = '/users/notes';
const PAGE_SIZE = 10;
const WINDOWS_PER_ACTION = 2;

/** Panel-scoped lifecycle. No global profile cache, polling or event transport. */
@Injectable()
export class NotesSessionService {
  private readonly http = inject(HttpGenericService);
  private readonly auth = inject(AuthService);
  private readonly tokens = inject(TokenStoreService);
  private readonly context = signal<NotesContext>({
    enabled: false,
    cohortId: null,
    peerIds: [],
    adminRole: null,
  });
  private readonly request = signal<{
    offset: number;
    ownerId: string;
    after: string | null;
  } | null>(null);
  private readonly cursor = signal(0);
  private readonly serverCursor = signal<string | null>(null);
  private readonly serverExhausted = signal(false);
  private readonly authorState = signal<readonly NotePerson[]>([]);
  private readonly buffer = signal<readonly EphemeralNote[]>([]);
  private readonly loadingState = signal(false);
  private readonly ownKnownState = signal(false);
  private windowsLeft = 0;
  private replacePeers = false;
  private readonly snapshot = signal<NotesSnapshot>({ notes: [], ownRevision: 0 });
  private readonly now = signal(Date.now());
  private clockOffset = 0;
  private readRevision = 0;
  private actorId: string | null = null;
  private actorRole: string | null = null;
  private lastAppliedFeed: NotesFeed | undefined;
  private readonly partialState = signal(false);

  readonly feed = this.http.resource<NotesFeed>(() => {
    const request = this.request();
    const context = this.context();
    const ownerId = request?.ownerId;
    if (!request || !context.enabled || !isNoteUuid(ownerId)) return undefined;
    const peers = context.peerIds.slice(request.offset, request.offset + NOTES_PEER_LIMIT);
    let params: Record<string, string> | undefined;
    if (context.adminRole) {
      params = { author_role: context.adminRole };
      if (request.after) params['after'] = request.after;
    } else if (context.cohortId && peers.length) {
      params = { cohort_id: context.cohortId, peer_ids: peers.join(',') };
    }
    this.readRevision = untracked(() => this.snapshot().ownRevision);
    return {
      url: ENDPOINT,
      params,
      context: new HttpContext().set(SKIP_ERROR_TOAST, true),
    };
  });

  readonly notes = computed(() => liveNotes(this.snapshot().notes, this.now()));
  readonly ownNoteKnown = this.ownKnownState.asReadonly();
  readonly visibilityPartial = this.partialState.asReadonly();
  readonly authors = this.authorState.asReadonly();
  readonly loading = this.loadingState.asReadonly();
  private readonly candidatesRemaining = computed(() =>
    this.context().adminRole
      ? !this.serverExhausted()
      : this.cursor() < this.context().peerIds.length,
  );
  readonly hasMore = computed(
    () =>
      this.context().enabled &&
      (liveNotes(this.buffer(), this.now()).length > 0 || this.candidatesRemaining()),
  );
  readonly readError = computed(() =>
    this.feed.error() ? notesProblemKey(this.feed.error()) : null,
  );

  constructor() {
    effect(() => {
      if (this.synchronizeActor()) untracked(() => this.restart());
    });
    effect(() => {
      if (this.feed.isLoading()) return;
      if (this.feed.error()) {
        this.loadingState.set(false);
        return;
      }
      const value = this.feed.value();
      const ownerId = this.auth.currentUser()?.id;
      if (!value || value === this.lastAppliedFeed || !ownerId || !this.context().enabled) return;
      untracked(() => {
        this.lastAppliedFeed = value;
        this.ownKnownState.set(true);
        const serverTime = Date.parse(value.serverTime);
        if (Number.isFinite(serverTime)) this.clockOffset = serverTime - Date.now();
        this.touch();
        const offset = this.request()?.offset ?? 0;
        const context = this.context();
        const identities = context.adminRole
          ? (value.authors ?? []).filter(
              person =>
                isNoteUuid(person.userId) &&
                ['ADMIN', 'GESTOR', 'PROFESSOR', 'STUDENT'].includes(person.role) &&
                (context.adminRole === 'ALL' || person.role === context.adminRole),
            )
          : [];
        const peers = context.adminRole
          ? identities.map(person => person.userId)
          : context.peerIds.slice(offset, offset + NOTES_PEER_LIMIT);
        const accepted = liveNotes(value.notes, this.now());
        if (context.adminRole) {
          this.authorState.update(current => [
            ...current.filter(person => !identities.some(next => next.userId === person.userId)),
            ...identities,
          ]);
          const next = value.nextCursor;
          const validNext = isNoteUuid(next) && next !== this.request()?.after;
          this.serverCursor.set(validNext ? next : null);
          this.serverExhausted.set(!validNext);
        }
        this.snapshot.update(current => {
          const own = reconcileNotes(
            current,
            accepted.filter(note => note.authorId === ownerId),
            this.readRevision,
            ownerId,
          );
          return {
            ...own,
            notes: [...own.notes, ...current.notes.filter(note => note.authorId !== ownerId)],
          };
        });
        const seen = new Set([
          ...(!this.replacePeers ? this.snapshot().notes : []).map(note => note.authorId),
          ...this.buffer().map(note => note.authorId),
        ]);
        this.buffer.update(buffer => [
          ...buffer,
          ...accepted.filter(note => {
            if (
              note.authorId === ownerId ||
              !peers.includes(note.authorId) ||
              seen.has(note.authorId)
            )
              return false;
            seen.add(note.authorId);
            return true;
          }),
        ]);
        this.cursor.set(offset + peers.length);
        this.partialState.update(partial => partial || value.visibilityPartial);
        this.windowsLeft--;
        if (
          this.buffer().length < PAGE_SIZE &&
          this.candidatesRemaining() &&
          this.windowsLeft > 0
        ) {
          this.readWindow();
        } else {
          this.reveal();
        }
      });
    });
  }

  configure(
    enabled: boolean,
    cohortId: string | null,
    people: readonly NotePerson[],
    roleFilter = 'ALL',
  ): void {
    const actorChanged = this.synchronizeActor();
    this.touch();
    const owner = this.auth.currentUser();
    const role = this.tokens.roles()[0];
    const academic = role === 'STUDENT' || role === 'PROFESSOR';
    const selected = academic && isNoteUuid(cohortId) ? cohortId : null;
    const next = {
      enabled,
      cohortId: selected,
      peerIds:
        selected && owner
          ? noteCandidates(
              people.filter(person => roleFilter === 'ALL' || person.role === roleFilter),
              owner.id,
            )
          : [],
      adminRole: role === 'ADMIN' ? roleFilter : null,
    };
    const previous = this.context();
    const scopeChanged =
      previous.cohortId !== next.cohortId ||
      previous.peerIds.join(',') !== next.peerIds.join(',') ||
      previous.adminRole !== next.adminRole;
    if (scopeChanged) {
      this.snapshot.update(current => ({
        ...current,
        notes: current.notes.filter(note => note.authorId === owner?.id),
      }));
      this.partialState.set(false);
      this.authorState.set([]);
    }
    if (actorChanged || scopeChanged || previous.enabled !== next.enabled) {
      this.context.set(next);
      this.restart();
    }
  }

  private synchronizeActor(): boolean {
    const owner = this.auth.currentUser();
    const ownerId = owner?.id ?? null;
    const role = this.tokens.roles()[0] ?? null;
    if (ownerId === this.actorId && role === this.actorRole) return false;
    this.actorId = ownerId;
    this.actorRole = role;
    // A new actor must be configured before any previous actor's scope can be read.
    this.context.set({ enabled: false, cohortId: null, peerIds: [], adminRole: null });
    this.snapshot.set({ notes: [], ownRevision: 0 });
    this.ownKnownState.set(false);
    this.authorState.set([]);
    this.partialState.set(false);
    this.clockOffset = 0;
    return true;
  }

  /** Reopening and explicit retry use a fresh request, not a timer. */
  refresh(): void {
    this.touch();
    if (this.loading() || !this.context().enabled) return;
    if (this.readError()) {
      this.windowsLeft = WINDOWS_PER_ACTION;
      this.loadingState.set(true);
      this.readWindow();
    } else {
      this.restart();
    }
  }

  /** Explicit interaction is bounded even when the roster contains no active notes. */
  loadMore(): void {
    this.touch();
    if (this.loading() || this.readError() || !this.hasMore()) return;
    this.windowsLeft = WINDOWS_PER_ACTION;
    this.buffer.update(buffer => liveNotes(buffer, this.now()));
    if (this.buffer().length >= PAGE_SIZE || !this.candidatesRemaining()) {
      this.reveal();
    } else {
      this.loadingState.set(true);
      this.readWindow();
    }
  }

  private restart(): void {
    // Explicitly abort the previous read: an idle resource alone only discards its result.
    this.feed.set(undefined);
    this.request.set(null);
    this.cursor.set(0);
    this.serverCursor.set(null);
    this.serverExhausted.set(false);
    this.buffer.set([]);
    this.windowsLeft = WINDOWS_PER_ACTION;
    this.replacePeers = true;
    const enabled = this.context().enabled && isNoteUuid(this.auth.currentUser()?.id);
    this.loadingState.set(enabled);
    if (enabled) this.readWindow();
  }

  private readWindow(): void {
    const ownerId = this.auth.currentUser()?.id;
    if (isNoteUuid(ownerId))
      this.request.set({
        offset: this.cursor(),
        ownerId,
        after: this.serverCursor(),
      });
  }

  private reveal(): void {
    const ownerId = this.auth.currentUser()?.id;
    const buffer = liveNotes(this.buffer(), this.now());
    this.snapshot.update(current => ({
      ...current,
      notes: [
        ...current.notes.filter(note => !this.replacePeers || note.authorId === ownerId),
        ...buffer.slice(0, PAGE_SIZE),
      ],
    }));
    this.buffer.set(buffer.slice(PAGE_SIZE));
    this.replacePeers = false;
    this.loadingState.set(false);
  }

  touch(): void {
    this.now.set(Date.now() + this.clockOffset);
  }

  publish(text: string): Observable<EphemeralNote> {
    const ownerId = this.auth.currentUser()?.id;
    return this.http
      .put<EphemeralNote>(
        `${ENDPOINT}/me`,
        { text: normalizeNoteText(text) },
        { context: new HttpContext().set(SKIP_ERROR_TOAST, true) },
      )
      .pipe(
        tap(note => {
          if (ownerId !== this.auth.currentUser()?.id) return;
          this.touch();
          this.ownKnownState.set(true);
          this.snapshot.update(current => ({
            notes: [note, ...current.notes.filter(item => item.authorId !== ownerId)],
            ownRevision: current.ownRevision + 1,
          }));
        }),
      );
  }

  remove(noteId: string): Observable<void> {
    const ownerId = this.auth.currentUser()?.id;
    return this.http
      .delete<void>(`${ENDPOINT}/me/${encodeURIComponent(noteId)}`, {
        context: new HttpContext().set(SKIP_ERROR_TOAST, true),
      })
      .pipe(
        tap(() => {
          if (ownerId !== this.auth.currentUser()?.id) return;
          this.touch();
          this.ownKnownState.set(true);
          this.snapshot.update(current => ({
            notes: current.notes.filter(note => note.authorId !== ownerId || note.id !== noteId),
            ownRevision: current.ownRevision + 1,
          }));
        }),
      );
  }
}
