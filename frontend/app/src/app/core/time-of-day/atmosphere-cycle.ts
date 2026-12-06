export type AtmosphereMode = 'day' | 'sunset' | 'night';

export interface AtmosphereBlend {
  from: AtmosphereMode;
  to: AtmosphereMode;
  progress: number;
}

const smoothstep = (value: number): number => value * value * (3 - 2 * value);

const setBlend = (
  result: AtmosphereBlend,
  from: AtmosphereMode,
  to: AtmosphereMode,
  progress = 0,
): AtmosphereBlend => {
  result.from = from;
  result.to = to;
  result.progress = progress;
  return result;
};

/** Returns the local-time lighting blend, easing between presets in the final hour of each phase. */
export function atmosphereBlendAt(
  localTime: Date,
  reducedMotion = false,
  result: AtmosphereBlend = { from: 'day', to: 'day', progress: 0 },
): AtmosphereBlend {
  const minute = localTime.getHours() * 60 + localTime.getMinutes() + localTime.getSeconds() / 60;

  if (reducedMotion) {
    if (minute >= 420 && minute < 1080) return setBlend(result, 'day', 'day');
    if (minute >= 1080 && minute < 1260) return setBlend(result, 'sunset', 'sunset');
    return setBlend(result, 'night', 'night');
  }

  if (minute >= 360 && minute < 420) {
    return setBlend(result, 'night', 'day', smoothstep((minute - 360) / 60));
  }
  if (minute >= 1020 && minute < 1080) {
    return setBlend(result, 'day', 'sunset', smoothstep((minute - 1020) / 60));
  }
  if (minute >= 1200 && minute < 1260) {
    return setBlend(result, 'sunset', 'night', smoothstep((minute - 1200) / 60));
  }
  if (minute >= 420 && minute < 1020) return setBlend(result, 'day', 'day');
  if (minute >= 1080 && minute < 1200) return setBlend(result, 'sunset', 'sunset');
  return setBlend(result, 'night', 'night');
}
