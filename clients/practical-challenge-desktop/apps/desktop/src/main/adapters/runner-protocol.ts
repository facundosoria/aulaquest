import { createHmac, timingSafeEqual } from 'node:crypto';
import type { AssistantCompletion, AssistantStreamEvent, TutorConversationState } from '@tpi/core';
import type { AssistantChatsResult } from '../assistant-chats-controller';
import type { RobotSkinsResult } from '../robot-skins-controller';

/**
 * Wire protocol between the app (host) and the bridge process that runs inside the IDE container
 * (`images/ide/runner/tpi-bridge.mjs`), spoken over the stdio of `docker exec -i`. It is
 * newline-delimited JSON: one JSON object per line, UTF-8, at most `MAX_FRAME_BYTES` per line.
 * The same framing is used between `tpi-run` and the bridge on the unix socket, but there the
 * frames are the plain `ClientFrame`/`ServerFrame` objects. See `images/ide/runner/README.md`.
 *
 * Bridge to app frames are signed: `mac` = HMAC-SHA256 (hex) over `JSON.stringify` of the frame
 * without `mac`, keyed with the per-session secret that the app handed to the bridge in `hello`.
 * `n` increases by one per signed frame, so a frame cannot be replayed or reordered.
 */
export const PROTOCOL_VERSION = 1;
export const MAX_FRAME_BYTES = 512 * 1024;

/**
 * Limits of the AI assistant frames (contract 3.6). A complete answer (phase 2) must fit one frame
 * with room for the envelope; a streamed step (phase 3) is relayed in frames of at most
 * `AI_MAX_DELTA_BYTES` and stops once `AI_MAX_STEP_BYTES` were relayed, so a runaway answer cannot
 * flood the IDE.
 */
export const AI_MAX_RESPONSE_BYTES = MAX_FRAME_BYTES - 8 * 1024;
export const AI_MAX_DELTA_BYTES = 32 * 1024;
export const AI_MAX_STEP_BYTES = 2 * 1024 * 1024;

/** App to bridge. */
export type HostFrame =
  | { readonly t: 'hello'; readonly v: number; readonly secret: string }
  /** Relays `frame` to the client connection `conn`. */
  | { readonly t: 'to'; readonly conn: number; readonly frame: ServerFrame }
  | { readonly t: 'close'; readonly conn: number }
  | { readonly t: 'shutdown' };

/** What the bridge reports to the app (before `n` and `mac` are added). */
export type BridgeFrame =
  | { readonly t: 'ready' }
  /** A client connection asked for something; `request` is passed through untouched. */
  | { readonly t: 'req'; readonly conn: number; readonly op: 'run'; readonly request: unknown }
  | { readonly t: 'req'; readonly conn: number; readonly op: 'tutor'; readonly request: unknown }
  /** The AI assistant (`{ t: 'ai', request }` from the IDE client); additive, validated by the app. */
  | { readonly t: 'req'; readonly conn: number; readonly op: 'ai'; readonly request: unknown }
  /** The saved assistant chats (`{ t: 'chats', request }`); the app picks the attempt. */
  | { readonly t: 'req'; readonly conn: number; readonly op: 'chats'; readonly request: unknown }
  /** The robot skins (`{ t: 'robot-skins', request }`); the app talks to Practical with the session token. */
  | {
      readonly t: 'req';
      readonly conn: number;
      readonly op: 'robot-skins';
      readonly request: unknown;
    }
  | { readonly t: 'req'; readonly conn: number; readonly op: 'attach'; readonly runId: unknown }
  | { readonly t: 'cancel'; readonly conn: number }
  | { readonly t: 'gone'; readonly conn: number };

export type SignedBridgeFrame = BridgeFrame & { readonly n: number; readonly mac: string };

/** Bridge to `tpi-run` (relayed by the app). */
export type ServerFrame =
  | { readonly t: 'tutor-state'; readonly state: TutorConversationState }
  | {
      readonly t: 'accepted';
      readonly runId: string;
      readonly alias: string;
      readonly kind: string;
    }
  | { readonly t: 'out'; readonly stream: 'stdout' | 'stderr'; readonly data: string }
  | {
      readonly t: 'done';
      readonly runId: string;
      readonly exitCode: number | null;
      readonly terminatedBy: string;
      readonly durationMs: number;
      readonly message?: string;
    }
  /** Phase 2: the whole answer of an AI assistant step, in one frame. */
  | { readonly t: 'ai-response'; readonly response: AssistantCompletion }
  /** Phase 3: one event of the step, in the order the platform sent them. */
  | { readonly t: 'ai-delta'; readonly event: AssistantStreamEvent }
  /** Phase 3: the stream finished normally (after the `end` event). */
  | { readonly t: 'ai-end' }
  /** The answer of a `chats` request: the list of the attempt, or one conversation. */
  | { readonly t: 'chats-state'; readonly result: AssistantChatsResult }
  /** The answer of a `robot-skins` request: the equipped and owned skins, or the one just equipped. */
  | { readonly t: 'robot-skins-state'; readonly result: RobotSkinsResult }
  | {
      readonly t: 'error';
      readonly code: string;
      readonly message: string;
      /** HTTP-like status for `ai-*` errors, so the IDE client can word them. */
      readonly status?: number;
      readonly retryAfterSec?: number;
    };

const macOf = (secret: string, payload: string): Buffer =>
  createHmac('sha256', secret).update(payload).digest();

/** Signs a bridge frame the way the bridge does (used by tests and fakes). */
export function signBridgeFrame(secret: string, n: number, frame: BridgeFrame): SignedBridgeFrame {
  const body = { ...frame, n };
  const mac = macOf(secret, JSON.stringify(body)).toString('hex');
  return { ...body, mac };
}

/** Checks the MAC and the sequence number. Constant-time MAC comparison. */
export function verifyBridgeFrame(
  secret: string,
  value: unknown,
  expectedN: number,
): SignedBridgeFrame | undefined {
  if (value === null || typeof value !== 'object' || Array.isArray(value)) return undefined;
  const { mac, ...body } = value as Record<string, unknown>;
  if (typeof mac !== 'string' || !/^[0-9a-f]{64}$/.test(mac) || body['n'] !== expectedN) {
    return undefined;
  }
  const expected = macOf(secret, JSON.stringify(body));
  const given = Buffer.from(mac, 'hex');
  if (given.length !== expected.length || !timingSafeEqual(given, expected)) return undefined;
  return value as SignedBridgeFrame;
}

/** The sequence number carried by a frame-shaped value, when it has one. */
export function frameSequence(value: unknown): number | undefined {
  if (value === null || typeof value !== 'object' || Array.isArray(value)) return undefined;
  const n = (value as Record<string, unknown>)['n'];
  return typeof n === 'number' && Number.isInteger(n) ? n : undefined;
}

export interface LineSplitter {
  /** Feeds text; calls `onLine` for each complete line (without the newline). */
  push(text: string): void;
}

/**
 * Splits a text stream into lines. A line longer than `MAX_FRAME_BYTES` is discarded (`onOverflow`)
 * instead of being buffered without bound.
 */
export function createLineSplitter(
  onLine: (line: string) => void,
  onOverflow: () => void = () => undefined,
): LineSplitter {
  let pending = '';
  let overflowing = false;
  return {
    push(text) {
      let rest = text;
      for (;;) {
        const newline = rest.indexOf('\n');
        if (newline === -1) {
          if (!overflowing) {
            pending += rest;
            if (pending.length > MAX_FRAME_BYTES) {
              pending = '';
              overflowing = true;
              onOverflow();
            }
          }
          return;
        }
        const head = rest.slice(0, newline);
        rest = rest.slice(newline + 1);
        if (overflowing) {
          overflowing = false;
        } else {
          const line = pending + head;
          pending = '';
          if (line.length > MAX_FRAME_BYTES) onOverflow();
          else if (line.trim() !== '') onLine(line);
        }
      }
    },
  };
}
