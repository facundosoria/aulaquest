export interface TutorMessage {
  readonly role: 'user' | 'assistant';
  readonly content: string;
}

/** One piece of course material the student can restrict the tutor to. */
export interface TutorMaterial {
  readonly id: string;
  readonly name: string;
}

export interface TutorRequest {
  readonly sessionId: string;
  readonly clientRequestId: string;
  readonly message: string;
  /**
   * Material the student chose when the question was sent (1 to 100 ids). Absent means the whole
   * allowed scope. Kept on the request so a retry sends exactly the same selection.
   */
  readonly documentIds?: readonly string[];
}

export interface TutorResponse {
  readonly state: 'completed' | 'blocked' | 'unavailable';
  readonly message: string;
  readonly conversationId: string;
}

export interface TutorConversationOpening {
  readonly conversationId?: string | undefined;
  /** Present only when the platform created the conversation on this call. */
  readonly welcomeMessage?: string | undefined;
}

/** Internal model, not an HTTP contract. The adapter maps the agreed platform wire separately. */
export interface AiTutorPort {
  /** Complete response (IDE-011); identity and pedagogical rules are resolved server-side. */
  ask(request: TutorRequest): Promise<TutorResponse>;
  /**
   * Idempotently opens the platform conversation for a session. Callers treat any failure as
   * non-fatal: the chat works without a welcome message.
   */
  openConversation(sessionId: string): Promise<TutorConversationOpening>;
  /**
   * Lists the material the student can pick for this session: the unit of the attempt and the
   * previous ones, already limited by the platform. Callers treat any failure as non-fatal: the
   * chat works without a selector.
   */
  listMaterials(sessionId: string): Promise<readonly TutorMaterial[]>;
}
