import { describe, expect, it } from 'vitest';
import { runIdOfToolchain, toolchainContainerName } from './toolchain-names';

describe('toolchain container names', () => {
  it('names the container after the session and the run', () => {
    expect(toolchainContainerName('s1', 'r-ab12')).toBe('tpi-run-s1-r-ab12');
  });

  it('finds the run behind a toolchain container of the session', () => {
    expect(runIdOfToolchain('s1', toolchainContainerName('s1', 'r-ab12'))).toBe('r-ab12');
  });

  it('never credits a container of another session, nor anything that is not a toolchain', () => {
    expect(runIdOfToolchain('s1', 'tpi-run-s2-r-1')).toBeUndefined();
    expect(runIdOfToolchain('s1', 'tpi-ide-s1')).toBeUndefined();
    expect(runIdOfToolchain('s1', 'tpi-egress-s1')).toBeUndefined();
    expect(runIdOfToolchain('s1', 'tpi-run-s1-')).toBeUndefined();
    expect(runIdOfToolchain('s1', 'tpi-run-s1-bad name')).toBeUndefined();
  });
});
