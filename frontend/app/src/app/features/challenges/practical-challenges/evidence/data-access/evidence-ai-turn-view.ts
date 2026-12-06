import type { AiToolCall, AiTurn } from './evidence-ai-usage';

/** How a tool call is told to the professor. */
export type AiToolKind = 'READ' | 'LIST' | 'EDIT' | 'COMMAND' | 'OTHER';

const TOOL_KINDS: readonly string[] = ['READ', 'LIST', 'EDIT', 'COMMAND', 'OTHER'];

/** Tool names of the agent whose kind the wire does not say (the turns recorded before it did). */
const KIND_BY_TOOL_NAME: Readonly<Record<string, AiToolKind>> = {
  read_file: 'READ',
  list_dir: 'LIST',
  apply_patch: 'EDIT',
  run_in_terminal: 'COMMAND',
};

/** One tool call as a line of the conversation. */
export interface AiToolRow {
  readonly id: string;
  readonly kind: AiToolKind;
  readonly toolName?: string;
  /** The file, folder or command the tool worked on. */
  readonly subject?: string;
  readonly linesAdded?: number;
  readonly linesRemoved?: number;
  readonly denied: boolean;
  /** ACCEPTED, REJECTED or MODIFIED, as the wire sent it. */
  readonly resolution?: string;
  readonly classification?: string;
  /** The `PTY_COMMAND` event with the command and its output. */
  readonly outputEventId?: string;
}

/** One message of the conversation: the student's `me`, the agent's `them`. */
export interface AiConversationMessage {
  readonly text: string;
  readonly from: 'me' | 'them';
}

/** A run of messages, or a run of tool calls, in the order they happened. */
export type AiConversationBlock =
  | { readonly type: 'chat'; readonly id: string; readonly messages: AiConversationMessage[] }
  | { readonly type: 'tools'; readonly id: string; readonly rows: readonly AiToolRow[] };

/** The file the student had open when asking. */
export interface AiConversationContext {
  readonly file: string;
  readonly line?: number;
  /** Other files that went with it. */
  readonly neighbours: number;
}

/** What the professor reads of one turn. */
export interface AiConversation {
  readonly context?: AiConversationContext;
  readonly blocks: readonly AiConversationBlock[];
}

const text = (value: string | null | undefined): string | undefined => {
  const trimmed = value?.trim();
  return trimmed === undefined || trimmed === '' ? undefined : trimmed;
};

const positive = (value: number | null | undefined): number | undefined =>
  typeof value === 'number' && Number.isFinite(value) && value > 0 ? value : undefined;

/** The last segment of a path, so the chip names the file and not the folders. */
export const fileName = (path: string): string => path.split(/[\\/]/).filter(Boolean).pop() ?? path;

/**
 * The kind of a tool call: the one the wire says, or the one its name and data imply for a turn
 * recorded before the wire said it.
 * @param call the tool call
 * @returns the kind
 */
export function toolKindOf(call: AiToolCall): AiToolKind {
  if (call.kind && TOOL_KINDS.includes(call.kind)) return call.kind as AiToolKind;
  const byName = call.toolName ? KIND_BY_TOOL_NAME[call.toolName] : undefined;
  if (byName) return byName;
  if (call.command) return 'COMMAND';
  if (positive(call.linesAdded) || positive(call.linesRemoved)) return 'EDIT';
  return 'OTHER';
}

/** One tool call as a row; what the call did not carry is not in the row. */
function toolRow(call: AiToolCall, stepId: string, index: number): AiToolRow {
  const kind = toolKindOf(call);
  return {
    id: `${stepId}:${call.toolCallId ?? index}`,
    kind,
    toolName: text(call.toolName),
    subject: kind === 'COMMAND' ? (text(call.command) ?? text(call.path)) : text(call.path),
    linesAdded: positive(call.linesAdded),
    linesRemoved: positive(call.linesRemoved),
    denied: call.allowed === false,
    resolution: text(call.resolution) ?? text(call.studentDecision),
    classification: text(call.classification),
    outputEventId: text(call.outputEventId),
  };
}

/** Appends a message to the last chat block, or opens a new one when a tool run came in between. */
function pushMessage(
  blocks: AiConversationBlock[],
  message: AiConversationMessage,
  id: string,
): void {
  const last = blocks.at(-1);
  if (last?.type === 'chat') {
    last.messages.push(message);
  } else {
    blocks.push({ type: 'chat', id, messages: [message] });
  }
}

/**
 * Orders one turn as the conversation the student had: the question, then each step with what the
 * agent said and the tools it used, then the answer. The answer is not told twice when the last
 * step said the same. A turn from before the new wire has no texts: only its tool rows remain.
 * @param turn the turn read
 * @returns the blocks to render
 */
export function buildAiConversation(turn: AiTurn): AiConversation {
  const blocks: AiConversationBlock[] = [];
  const question = text(turn.question);
  const answer = text(turn.answer);
  if (question) pushMessage(blocks, { text: question, from: 'me' }, 'question');
  for (const step of turn.steps ?? []) {
    const said = text(step.text);
    if (said && said !== answer)
      pushMessage(blocks, { text: said, from: 'them' }, `say:${step.stepId}`);
    const rows = (step.toolCalls ?? []).map((call, index) => toolRow(call, step.stepId, index));
    if (rows.length > 0) blocks.push({ type: 'tools', id: `tools:${step.stepId}`, rows });
  }
  if (answer) pushMessage(blocks, { text: answer, from: 'them' }, 'answer');
  const file = text(turn.editorContext?.activePath);
  return {
    blocks,
    context: file
      ? {
          file: fileName(file),
          line: positive(turn.editorContext?.line),
          neighbours: turn.editorContext?.neighbourFiles?.length ?? 0,
        }
      : undefined,
  };
}
