/** Why a node cannot override its AI settings. */
export type NodeAiBlockReason = 'locked' | 'ai-disabled' | 'not-calibrated';

/** Whether a node may set its own AI settings, and the reason when it may not. */
export interface NodeAiEligibility {
  readonly allowed: boolean;
  readonly reason: NodeAiBlockReason | null;
}

/** Course facts the AI override depends on. */
export interface NodeAiContext {
  /** Calibration of the course AI; `APPROVED` is the only state that lets AI run. */
  readonly calibrationStatus?: 'PENDING' | 'APPROVED' | 'REJECTED' | null;
  /** Whether the platform AI is on for the course. */
  readonly aiEnabled?: boolean | null;
  /** The backend froze the node AI once a student started an attempt. */
  readonly aiLocked?: boolean | null;
}

/**
 * Whether a node can override the AI settings of its challenge.
 *
 * The backend keeps `ai_enabled` off until the calibration is approved, so an AI that was asked for
 * but is not calibrated reads as `not-calibrated`, not as a plain «off». A frozen node comes first, then the course AI.
 * @param context course facts and node state
 * @returns whether the override is allowed and, when it is not, the reason
 */
export function nodeAiOverrideState(context: NodeAiContext): NodeAiEligibility {
  if (context.aiLocked === true) return { allowed: false, reason: 'locked' };
  if (context.aiEnabled !== true) {
    const asked = context.calibrationStatus != null && context.calibrationStatus !== 'APPROVED';
    return { allowed: false, reason: asked ? 'not-calibrated' : 'ai-disabled' };
  }
  return { allowed: true, reason: null };
}
