import { createDevIdeImageSource } from './dev-ide-image';
import { runCommand } from './exec';

/**
 * The development egress proxy and editor gateway images for the integration suites that start the
 * IDE runtime. The runtime rebuilds these tags on every start (`rebuild`), and a Docker rebuild gives
 * the image a new id: the digests the other suites captured would then point at nothing. The suite
 * rebuilds them once per run in its global setup, so these sources only use what is already built.
 */
export const egressProxyDevImage = createDevIdeImageSource({
  run: runCommand,
  contextDir: 'images/egress-proxy',
  tag: 'tpi-egress-proxy:dev',
  label: 'egress proxy',
  buildCommand: 'npm run egress:build',
  buildIfMissing: true,
});

export const editorGatewayDevImage = createDevIdeImageSource({
  run: runCommand,
  contextDir: 'images/editor-gateway',
  tag: 'tpi-editor-gateway:dev',
  label: 'editor gateway',
  buildCommand: 'npm run editor-gateway:build',
  buildIfMissing: true,
});
