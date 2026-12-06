/** Camel-case application models; the existing case interceptor owns the snake-case wire. */
export interface EphemeralNote {
  readonly id: string;
  readonly authorId: string;
  readonly text: string;
  readonly createdAt: string;
  readonly expiresAt: string;
}

export interface NotesFeed {
  readonly notes: readonly EphemeralNote[];
  readonly visibilityPartial: boolean;
  readonly serverTime: string;
  readonly authors?: readonly NotePerson[];
  readonly nextCursor?: string | null;
}

/** A confirmed mutation remains authoritative over reads that started before it. */
export interface NotesSnapshot {
  readonly notes: readonly EphemeralNote[];
  readonly ownRevision: number;
}

export interface NotePerson {
  readonly userId: string;
  readonly name: string;
  readonly role: string;
}

export interface NoteIdentity {
  readonly id: string;
  readonly firstName: string;
  readonly lastName: string;
  readonly avatarUrl?: string | null;
}

export interface NoteTile {
  readonly authorId: string;
  readonly name: string;
  readonly avatarUrl?: string;
  readonly own: boolean;
  readonly note: EphemeralNote | null;
}
