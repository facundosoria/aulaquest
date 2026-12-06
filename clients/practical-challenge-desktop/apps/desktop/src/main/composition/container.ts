import { createIdeRuntime } from '../runtime';

/** The frozen Docker composition used by development and container builds. */
export const createContainerRuntime = createIdeRuntime;
