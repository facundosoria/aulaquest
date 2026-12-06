/**
 * Base API path for Sandbox services.
 * `HttpGenericService` prepends `environment.apiUrl` (`/api`).
 */
export const SANDBOX_API_PATH = '/sandbox';

/**
 * Wire representation of a card selector as returned by the Sandbox API.
 */
export interface CardSelectorWire {
  readonly field: string;
  readonly label: string;
  readonly format: string;
  readonly min: number;
  readonly max: number;
}

/**
 * Wire representation of a card type as returned by the Sandbox API.
 */
export interface CardTypeWire {
  readonly id: string;
  readonly label: string;
  readonly selectors: readonly CardSelectorWire[];
}

/**
 * Wire representation of execution limits as returned by the Sandbox API.
 */
export interface ProfileLimitsWire {
  readonly default_timeout_sec: number;
  readonly max_timeout_sec: number;
  /** Smallest timeout the profile can run its tests with; absent in older Sandbox versions. */
  readonly min_timeout_sec?: number;
  readonly timeout_options_sec: readonly number[];
  readonly default_memory_mb: number;
  readonly max_memory_mb: number;
  /** Smallest memory the profile can run its tests with; absent in older Sandbox versions. */
  readonly min_memory_mb?: number;
  readonly memory_options_mb: readonly number[];
}

/**
 * Wire representation of a single grading profile as returned by the Sandbox API.
 */
export interface GradingProfileWire {
  readonly id: string;
  readonly display_name: string;
  readonly image?: string;
  readonly desktop_toolchain_image: string | null;
  readonly card_types: readonly CardTypeWire[];
  readonly limits: ProfileLimitsWire;
}

/**
 * Wire payload envelope for grading profiles returned by the Sandbox API.
 */
export interface GradingProfilesWire {
  readonly profiles: readonly GradingProfileWire[];
}

/**
 * Domain representation of a card selector.
 */
export interface CardSelector {
  readonly field: string;
  readonly label: string;
  readonly format: string;
  readonly min: number;
  readonly max: number;
}

/**
 * Domain representation of a card type.
 */
export interface CardType {
  readonly id: string;
  readonly label: string;
  readonly selectors: readonly CardSelector[];
}

/**
 * Domain representation of execution limits for a grading profile.
 */
export interface ProfileLimits {
  readonly defaultTimeoutSec: number;
  readonly maxTimeoutSec: number;
  /** Profile minimum timeout; undefined when the Sandbox does not declare one. */
  readonly minTimeoutSec?: number;
  readonly timeoutOptionsSec: readonly number[];
  readonly defaultMemoryMb: number;
  readonly maxMemoryMb: number;
  /** Profile minimum memory; undefined when the Sandbox does not declare one. */
  readonly minMemoryMb?: number;
  readonly memoryOptionsMb: readonly number[];
}

/**
 * Domain representation of a grading profile.
 */
export interface GradingProfile {
  readonly id: string;
  readonly displayName: string;
  readonly desktopToolchainImage: string | null;
  readonly cardTypes: readonly CardType[];
  readonly limits: ProfileLimits;
}

/**
 * Maps wire grading profiles payload into domain models.
 * @param wire wire payload from Sandbox API
 * @returns mapped array of domain grading profiles
 */
export function mapGradingProfiles(wire: GradingProfilesWire): GradingProfile[] {
  return (wire?.profiles ?? []).map(profile => {
    if (!profile?.limits) {
      throw new Error('Missing execution limits in grading profile');
    }
    return {
      id: profile.id,
      displayName: profile.display_name,
      desktopToolchainImage: profile.desktop_toolchain_image ?? null,
      cardTypes: (profile.card_types ?? []).map(cardType => ({
        id: cardType.id,
        label: cardType.label,
        selectors: (cardType.selectors ?? []).map(selector => ({
          field: selector.field,
          label: selector.label,
          format: selector.format,
          min: selector.min,
          max: selector.max,
        })),
      })),
      limits: {
        defaultTimeoutSec: profile.limits.default_timeout_sec,
        maxTimeoutSec: profile.limits.max_timeout_sec,
        minTimeoutSec: profile.limits.min_timeout_sec,
        timeoutOptionsSec: [...(profile.limits.timeout_options_sec ?? [])],
        defaultMemoryMb: profile.limits.default_memory_mb,
        maxMemoryMb: profile.limits.max_memory_mb,
        minMemoryMb: profile.limits.min_memory_mb,
        memoryOptionsMb: [...(profile.limits.memory_options_mb ?? [])],
      },
    };
  });
}
