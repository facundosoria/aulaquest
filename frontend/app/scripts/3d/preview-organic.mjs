import { createJapanPreviewServer } from './preview-japan.mjs';

// The local edge exposes this development viewer at /world-pilot/ on its usual public port.
const port = Number(process.env.WORLD_PILOT_PORT ?? 5191);
await createJapanPreviewServer(port, 'node_modules/.cache/organic-pilot', '/world-pilot/');
process.stdout.write(`Organic pilot upstream ready on port ${port}\n`);
