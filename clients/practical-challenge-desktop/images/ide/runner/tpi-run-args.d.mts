// Types of `tpi-run-args.mjs`, for the unit test that imports it (the image runs the plain JS).
export function defaultCommand(alias: string, args: readonly string[]): string[] | undefined;
export function withFrontendHost(alias: string, command: readonly string[]): string[];
export function inferKind(alias: string, command: readonly string[]): 'BUILD' | 'RUN' | 'TEST';
export function canonicalAlias(alias: string): string;
export function explicitCommand(alias: string, command: readonly string[]): string[];
export function noDefaultCommandMessage(alias: string): string;
export function withMavenRunDefaults(alias: string, command: readonly string[]): string[];
export function shapingAlias(
  typedAlias: string,
  from: { explicit: boolean; agent: boolean },
  command: readonly string[],
): string;
