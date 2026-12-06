export type AppFocusType = 'APP_FOCUS_GAINED' | 'APP_FOCUS_LOST';

/** Capture input for an app focus transition; the agent adds chain metadata. */
export interface AppFocusCapture {
  readonly type: AppFocusType;
  readonly source: 'APP';
  readonly payload: {
    readonly observedAt: string;
    /** When the open loss started: present on the recovery that closes it. */
    readonly lostAt?: string;
    /** Time the app stayed unfocused: present on the recovery that closes it. */
    readonly durationMs?: number;
  };
}

export interface FocusTrackerOptions {
  readonly now?: () => Date;
}

export interface FocusTracker {
  /**
   * Records the aggregate focus of the app's own windows. Returns the capture for a real
   * transition, or undefined when the state did not change (a window-to-window step inside the
   * app is not a loss). Every transition is reported, however short: there is no threshold.
   */
  transition(focused: boolean): AppFocusCapture | undefined;
}

export function createFocusTracker(options: FocusTrackerOptions = {}): FocusTracker {
  const now = options.now ?? (() => new Date());
  let lostAt: string | undefined;

  return {
    transition(focused: boolean): AppFocusCapture | undefined {
      const at = now();
      const observedAt = at.toISOString();
      if (focused) {
        if (lostAt === undefined) return undefined;
        const durationMs = Math.max(0, at.getTime() - Date.parse(lostAt));
        const capture: AppFocusCapture = {
          type: 'APP_FOCUS_GAINED',
          source: 'APP',
          payload: { observedAt, lostAt, durationMs },
        };
        lostAt = undefined;
        return capture;
      }
      if (lostAt !== undefined) return undefined;
      lostAt = observedAt;
      return { type: 'APP_FOCUS_LOST', source: 'APP', payload: { observedAt } };
    },
  };
}
