import { z } from 'zod';
import { parsePinnedImage } from './digest';
import { err, ok, type Result } from './result';

/** Substrings that mark an env key as a probable secret (CON-400: `env` MUST NOT contain secrets). */
const SECRET_KEY_PATTERN =
  /secret|passw(?:or)?d|token|api[-_]?key|private[-_]?key|credential|auth/i;
const HOSTNAME_PATTERN =
  /^(?=.{1,253}$)[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?(?:\.[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?)*$/i;
/** A dotted quad is syntactically a valid hostname but an IP literal: never an allowlist entry. */
const IPV4_PATTERN = /^\d{1,3}(?:\.\d{1,3}){3}$/;

const pinnedImage = z.string().superRefine((image, ctx) => {
  const parsed = parsePinnedImage(image);
  if (!parsed.ok) {
    ctx.addIssue({ code: 'custom', message: parsed.error });
  }
});

const positiveInt = z.number().int().positive();
const port = z.number().int().min(1).max(65535);

const toolchainSchema = z.object({
  alias: z.string().min(1),
  image: pinnedImage,
  workdir: z.string().startsWith('/'),
  kinds: z.array(z.enum(['BUILD', 'RUN', 'TEST'])).min(1),
  limits: z.object({
    cpus: z.number().positive(),
    memoryMb: positiveInt,
    timeoutSec: positiveInt,
    pids: positiveInt,
  }),
});

/**
 * An image a runner of the Desktop pulls by digest. `sql` is the local SQL runner of an SQL attempt; the
 * image is not a toolchain and is never executed by the toolchain executor.
 */
const runnerImageSchema = z
  .object({
    name: z.string().min(1),
    image: pinnedImage,
  })
  .strict();

const serviceSchema = z.object({
  alias: z.string().min(1),
  image: pinnedImage,
  env: z
    .record(z.string(), z.string())
    .default({})
    .superRefine((env, ctx) => {
      for (const key of Object.keys(env)) {
        if (SECRET_KEY_PATTERN.test(key)) {
          ctx.addIssue({
            code: 'custom',
            path: [key],
            message: `env key "${key}" looks like a secret; secrets must not be declared in a stack`,
          });
        }
      }
    }),
  ports: z.array(port).default([]),
  health: z.object({ cmd: z.string().min(1), timeoutSec: positiveInt }).optional(),
  limits: z.object({ cpus: z.number().positive(), memoryMb: positiveInt }),
});

const portMappingSchema = z.object({
  name: z.string().min(1),
  containerPort: port,
  hostPort: port,
  protocol: z.enum(['tcp', 'udp']).default('tcp'),
  /**
   * Alias of the toolchain whose server (the student's dev server) the port serves. Optional and
   * additive: without it the port belongs to the service that declares its container port.
   */
  toolchain: z.string().min(1).optional(),
});

/** Egress is either fully closed or restricted to an allowlist; free egress is not a value (CON-400). */
const networkSchema = z
  .object({
    egress: z.enum(['NONE', 'ALLOWLIST']).default('ALLOWLIST'),
    hosts: z
      .array(
        z
          .string()
          .regex(HOSTNAME_PATTERN, 'invalid hostname (no scheme, port or wildcard)')
          .refine(
            (host) => !IPV4_PATTERN.test(host),
            'IP literals are not allowed: use a hostname',
          ),
      )
      .default([]),
  })
  .default({ egress: 'ALLOWLIST', hosts: [] });

interface CrossCheckInput {
  readonly toolchains: readonly { readonly alias: string }[];
  readonly services: readonly { readonly alias: string; readonly ports: readonly number[] }[];
  readonly ports: readonly {
    readonly name: string;
    readonly containerPort: number;
    readonly toolchain?: string | undefined;
  }[];
}

/** Alias uniqueness and port ownership: the rules v1 and v2 share. */
function checkStack(stack: CrossCheckInput, ctx: z.RefinementCtx): void {
  for (const group of ['toolchains', 'services'] as const) {
    const seen = new Set<string>();
    stack[group].forEach((entry, index) => {
      // Case-insensitive: a DNS alias answers to "DB" and "db" alike.
      const key = entry.alias.toLowerCase();
      if (seen.has(key)) {
        ctx.addIssue({
          code: 'custom',
          path: [group, index, 'alias'],
          message: `duplicate alias "${entry.alias}"`,
        });
      }
      seen.add(key);
    });
  }

  const toolchainAliases = new Set(stack.toolchains.map((entry) => entry.alias.toLowerCase()));
  stack.ports.forEach((mapping, index) => {
    if (mapping.toolchain === undefined) return;
    if (!toolchainAliases.has(mapping.toolchain.toLowerCase())) {
      ctx.addIssue({
        code: 'custom',
        path: ['ports', index, 'toolchain'],
        message: `port "${mapping.name}" targets toolchain "${mapping.toolchain}", which is not declared in toolchains`,
      });
    }
    const owner = stack.services.find((entry) => entry.ports.includes(mapping.containerPort));
    if (owner !== undefined) {
      ctx.addIssue({
        code: 'custom',
        path: ['ports', index, 'toolchain'],
        message: `port "${mapping.name}" (container port ${mapping.containerPort}) is declared by service "${owner.alias}" and targets toolchain "${mapping.toolchain}": a port targets a service or a toolchain, never both`,
      });
    }
  });
}

/** CON-400 `stack` schema, version 1. Lenient as it always was: unknown keys are dropped. */
export const stackSchema = z
  .object({
    schemaVersion: z.literal(1),
    toolchains: z.array(toolchainSchema).default([]),
    /**
     * Images a runner of the Desktop pulls for a local exercise (today only the SQL runner). They are
     * additive: absent means no local runner image, which older builds and older backends keep doing.
     */
    runnerImages: z.array(runnerImageSchema).default([]),
    services: z.array(serviceSchema).default([]),
    ports: z.array(portMappingSchema).default([]),
    network: networkSchema,
  })
  .superRefine((stack, ctx) => {
    checkStack(stack, ctx);
    const seen = new Set<string>();
    stack.runnerImages.forEach((runner, index) => {
      const key = runner.name.toLowerCase();
      if (seen.has(key)) {
        ctx.addIssue({
          code: 'custom',
          path: ['runnerImages', index, 'name'],
          message: `duplicate runner image name "${runner.name}"`,
        });
      }
      seen.add(key);
    });
  });

/** Runner profiles Desktop knows how to run. A profile outside this list is rejected, never guessed. */
export const RUNNER_PROFILES = ['maven', 'node', 'dotnet'] as const;
export type RunnerProfile = (typeof RUNNER_PROFILES)[number];

/**
 * The persisted role of a component: what it is (`function`) and how it runs (`mode`). Desktop
 * executes this role; it never infers it from an extension, an alias or an order.
 */
const componentSchema = z
  .object({
    function: z.enum(['BACKEND', 'FRONTEND']),
    mode: z.enum(['HTTP_SERVICE', 'CONSOLE', 'BROWSER_DEV_SERVER']),
  })
  .strict()
  .refine(
    ({ function: role, mode }) =>
      role === 'FRONTEND' ? mode === 'BROWSER_DEV_SERVER' : mode !== 'BROWSER_DEV_SERVER',
    {
      message:
        'function and mode do not pair (BACKEND: HTTP_SERVICE or CONSOLE; FRONTEND: BROWSER_DEV_SERVER)',
    },
  );

/** Every component lives in a folder of its own under the one workspace volume. */
const COMPONENT_WORKDIR = /^\/workspace\/[A-Za-z0-9._-]+(?:\/[A-Za-z0-9._-]+)*$/;

/**
 * How Desktop decides a server component is ready: one TCP connect or one HTTP GET (2xx) on its
 * published loopback port, repeated until `timeoutSec`. Nothing else is expressible: no command.
 */
const readinessSchema = z
  .object({
    kind: z.enum(['TCP', 'HTTP']),
    path: z
      .string()
      .max(200)
      .regex(/^\/[A-Za-z0-9._~/-]*$/, 'a readiness path starts with "/" and has no query or host')
      .optional(),
    timeoutSec: positiveInt.max(300),
  })
  .strict()
  .refine(({ kind, path: probePath }) => (kind === 'HTTP') === (probePath !== undefined), {
    message: 'an HTTP readiness needs a path and a TCP readiness cannot have one',
  });

/**
 * The kinds of `depends_on` Practical persists in the composition: `START_AFTER` (the dependent starts
 * after the target is ready) and `HTTP_API` (the dependent calls the HTTP API of an `HTTP_SERVICE`
 * target through its dev server proxy, mounted at `proxy_prefix`).
 */
export const DEPENDENCY_KINDS = ['START_AFTER', 'HTTP_API'] as const;
export type DependencyKind = (typeof DEPENDENCY_KINDS)[number];

/** The `proxy_prefix` grammar of Practical's composition validator: one lowercase path segment. */
const PROXY_PREFIX = /^\/[a-z][a-z0-9-]{0,30}$/;

/**
 * A component this one depends on. Without `kind` it is the earlier Desktop form, which keeps its
 * meaning: start after that server is ready. Nothing else is expressible.
 */
const dependencySchema = z
  .object({
    componentId: z.string().min(1),
    kind: z.enum(DEPENDENCY_KINDS).optional(),
    proxyPrefix: z
      .string()
      .regex(PROXY_PREFIX, 'a proxy_prefix is "/" and one lowercase segment (at most 31 chars)')
      .optional(),
  })
  .strict()
  .refine(({ kind, proxyPrefix }) => (kind === 'HTTP_API') === (proxyPrefix !== undefined), {
    message: 'an HTTP_API dependency needs a proxy_prefix; any other dependency cannot have one',
    path: ['proxyPrefix'],
  });

const componentTaskSchema = z
  .object({
    kind: z.enum(['BUILD', 'RUN', 'TEST']),
    command: z.array(z.string().min(1).max(4096)).min(1).max(64),
  })
  .strict();

/** A name a student reads: trimmed, one line, short. Never an identifier, never markup. */
function isDisplayName(value: string): boolean {
  let count = 0;
  for (const character of value) {
    const code = character.codePointAt(0) ?? 0;
    if (code <= 0x1f || code === 0x7f || character === '<' || character === '>') return false;
    count += 1;
  }
  return count >= 1 && count <= 60;
}

/** A lowercase technology or framework token (`java`, `spring-boot`, `aspnet-core`). */
const TECHNOLOGY_TOKEN = /^[a-z][a-z0-9.+-]{0,39}$/;

/**
 * How a component describes its HTTP API, all optional: the route of its OpenAPI document and the path
 * its endpoints hang from. Desktop falls back to probing known routes when absent.
 */
const componentApiSchema = z
  .object({
    openapiPath: z
      .string()
      .max(200)
      .regex(/^\/[A-Za-z0-9._~/-]*$/, 'an openapi_path starts with "/" and has no query or host')
      .optional(),
    basePath: z
      .string()
      .max(200)
      .regex(/^\/[A-Za-z0-9._~/-]*$/, 'a base_path starts with "/" and has no query or host')
      .optional(),
  })
  .strict();

const toolchainSchemaV2 = toolchainSchema
  .extend({
    workdir: z
      .string()
      .regex(COMPONENT_WORKDIR, 'a component workdir is a folder under /workspace')
      .refine((path) => !path.split('/').some((segment) => segment === '.' || segment === '..'), {
        message: 'a component workdir cannot contain "." or ".." segments',
      }),
    runnerProfile: z.enum(RUNNER_PROFILES),
    component: componentSchema,
    readiness: readinessSchema.optional(),
    dependsOn: z.array(dependencySchema).max(8).optional(),
    /**
     * The route the preview window opens inside the component's origin (`/swagger-ui/index.html`).
     * Declared by the component, so a backend can be previewed at its own page and not only at `/`.
     */
    previewPath: z
      .string()
      .regex(/^\/\S*$/, 'a preview_path starts with "/" and has no spaces')
      .optional(),
    /** `AUTO`: the file never picks the host port; the engine allocates a free one. */
    hostPublication: z.literal('AUTO').optional(),
    /** Persisted task definitions supplied by the authoritative composition. */
    tasks: z.array(componentTaskSchema).max(16).optional(),
    /** Shorthand persisted RUN command accepted by composition authors. */
    command: z.array(z.string().min(1).max(4096)).min(1).max(64).optional(),
    /**
     * Optional, additive descriptors of the component. Practical may send them or not: Desktop shows
     * the component by its alias and runner profile when they are absent, and runs it the same.
     */
    displayName: z
      .string()
      .refine(isDisplayName, 'a display_name is one line of at most 60 characters')
      .optional(),
    technologyId: z
      .string()
      .regex(TECHNOLOGY_TOKEN, 'a technology_id is a lowercase token')
      .optional(),
    framework: z.string().regex(TECHNOLOGY_TOKEN, 'a framework is a lowercase token').optional(),
    api: componentApiSchema.optional(),
  })
  .strict();

/** `hostPort` may be absent only when its component asks for `AUTO`: the stack check enforces it. */
const portMappingSchemaV2 = portMappingSchema
  .extend({ hostPort: port.optional(), preview: z.boolean().optional() })
  .strict();

const SERVER_MODES: readonly string[] = ['HTTP_SERVICE', 'BROWSER_DEV_SERVER'];

interface DependencyNode {
  readonly alias: string;
  readonly dependsOn?: readonly { readonly componentId: string }[] | undefined;
}

/** The first alias (lowercase) found on a dependency cycle, or `undefined` when the graph is acyclic. */
function cycleMember(nodes: readonly DependencyNode[]): string | undefined {
  const edges = new Map(
    nodes.map((node) => [
      node.alias.toLowerCase(),
      (node.dependsOn ?? []).map((dependency) => dependency.componentId.toLowerCase()),
    ]),
  );
  const done = new Set<string>();
  const visiting = new Set<string>();
  const visit = (alias: string): string | undefined => {
    if (done.has(alias)) return undefined;
    if (visiting.has(alias)) return alias;
    visiting.add(alias);
    for (const next of edges.get(alias) ?? []) {
      if (!edges.has(next)) continue;
      const found = visit(next);
      if (found !== undefined) return found;
    }
    visiting.delete(alias);
    done.add(alias);
    return undefined;
  };
  for (const alias of edges.keys()) {
    const found = visit(alias);
    if (found !== undefined) return found;
  }
  return undefined;
}

/**
 * CON-400 `stack` schema, version 2 (composition). Strict: a field Desktop cannot execute yet
 * (a command, an image, a shell) is a validation error, never silently dropped. `readiness`,
 * `depends_on`, `preview_path` and `host_publication` are the only orchestration fields it accepts.
 */
export const stackSchemaV2 = z
  .object({
    schemaVersion: z.literal(2),
    toolchains: z.array(toolchainSchemaV2).default([]),
    services: z.array(serviceSchema.strict()).default([]),
    ports: z.array(portMappingSchemaV2).default([]),
    network: networkSchema,
  })
  .strict()
  .superRefine((stack, ctx) => {
    checkStack(stack, ctx);

    stack.toolchains.forEach((toolchain, index) => {
      const serves = stack.ports.some(
        (mapping) => mapping.toolchain?.toLowerCase() === toolchain.alias.toLowerCase(),
      );
      const server = SERVER_MODES.includes(toolchain.component.mode);
      for (const field of ['readiness', 'hostPublication'] as const) {
        if (!server && toolchain[field] !== undefined) {
          ctx.addIssue({
            code: 'custom',
            path: ['toolchains', index, field],
            message: `component "${toolchain.alias}" runs as CONSOLE: only a server has ${field === 'readiness' ? 'a readiness' : 'a host publication'}`,
          });
        }
      }
      if (!server && toolchain.previewPath !== undefined) {
        ctx.addIssue({
          code: 'custom',
          path: ['toolchains', index, 'previewPath'],
          message: `component "${toolchain.alias}" runs as CONSOLE: only a server opens a preview route`,
        });
      }
      // Practical's rules: unique per target and kind (no kind means START_AFTER), and a
      // proxy_prefix unique within the component.
      const seenDependencies = new Set<string>();
      const seenPrefixes = new Set<string>();
      (toolchain.dependsOn ?? []).forEach((dependency, order) => {
        const key = dependency.componentId.toLowerCase();
        const path = ['toolchains', index, 'dependsOn', order, 'componentId'];
        const target = stack.toolchains.find((other) => other.alias.toLowerCase() === key);
        if (key === toolchain.alias.toLowerCase()) {
          ctx.addIssue({ code: 'custom', path, message: 'a component cannot depend on itself' });
        } else if (target === undefined) {
          ctx.addIssue({
            code: 'custom',
            path,
            message: `component "${dependency.componentId}" is not declared in toolchains`,
          });
        } else if (dependency.kind === 'HTTP_API' && target.component.mode !== 'HTTP_SERVICE') {
          ctx.addIssue({
            code: 'custom',
            path,
            message: `component "${target.alias}" runs as ${target.component.mode}: an HTTP_API dependency needs an HTTP_SERVICE`,
          });
        } else if (dependency.kind === undefined && !SERVER_MODES.includes(target.component.mode)) {
          ctx.addIssue({
            code: 'custom',
            path,
            message: `component "${target.alias}" runs as CONSOLE: only a server can be depended on`,
          });
        }
        const pair = `${key}/${dependency.kind ?? 'START_AFTER'}`;
        if (seenDependencies.has(pair)) {
          ctx.addIssue({
            code: 'custom',
            path,
            message: `duplicate dependency "${dependency.componentId}" (${dependency.kind ?? 'START_AFTER'})`,
          });
        }
        seenDependencies.add(pair);
        if (dependency.proxyPrefix !== undefined) {
          if (seenPrefixes.has(dependency.proxyPrefix)) {
            ctx.addIssue({
              code: 'custom',
              path: ['toolchains', index, 'dependsOn', order, 'proxyPrefix'],
              message: `duplicate proxy_prefix "${dependency.proxyPrefix}"`,
            });
          }
          seenPrefixes.add(dependency.proxyPrefix);
        }
      });
      if (server !== serves) {
        ctx.addIssue({
          code: 'custom',
          path: ['toolchains', index, 'component', 'mode'],
          message: server
            ? `component "${toolchain.alias}" runs as ${toolchain.component.mode} and needs a port that targets it`
            : `component "${toolchain.alias}" runs as CONSOLE and cannot have a port that targets it`,
        });
      }
      stack.toolchains.slice(0, index).forEach((other) => {
        const a = toolchain.workdir;
        const b = other.workdir;
        if (a === b || a.startsWith(`${b}/`) || b.startsWith(`${a}/`)) {
          ctx.addIssue({
            code: 'custom',
            path: ['toolchains', index, 'workdir'],
            message: `workdir "${a}" overlaps the one of "${other.alias}": component folders are neither equal nor nested`,
          });
        }
      });
    });

    const cyclic = cycleMember(stack.toolchains);
    if (cyclic !== undefined) {
      ctx.addIssue({
        code: 'custom',
        path: ['toolchains'],
        message: `depends_on forms a cycle through "${cyclic}"`,
      });
    }

    stack.ports.forEach((mapping, index) => {
      const owner = stack.toolchains.find(
        (toolchain) => toolchain.alias.toLowerCase() === mapping.toolchain?.toLowerCase(),
      );
      const auto = owner?.hostPublication === 'AUTO';
      if (auto && mapping.hostPort !== undefined) {
        ctx.addIssue({
          code: 'custom',
          path: ['ports', index, 'hostPort'],
          message: `port "${mapping.name}" belongs to a component with host_publication AUTO: omit host_port, Desktop allocates it`,
        });
      } else if (!auto && mapping.hostPort === undefined) {
        ctx.addIssue({
          code: 'custom',
          path: ['ports', index, 'hostPort'],
          message: `port "${mapping.name}" needs a host_port (only host_publication AUTO omits it)`,
        });
      }
    });

    // Every server component may flag the port its own preview opens, so a composition with several
    // backends previews each of them; one component still previews a single port.
    const previewOwners = new Set<string>();
    stack.ports
      .flatMap((mapping, index) => (mapping.preview === true ? [{ mapping, index }] : []))
      .forEach(({ mapping, index }) => {
        const owner = stack.toolchains.find(
          (toolchain) => toolchain.alias.toLowerCase() === mapping.toolchain?.toLowerCase(),
        );
        const ownerKey = owner?.alias.toLowerCase();
        if (ownerKey !== undefined && previewOwners.has(ownerKey)) {
          ctx.addIssue({
            code: 'custom',
            path: ['ports', index, 'preview'],
            message: `component "${ownerKey}" already has a preview port: a component previews one port`,
          });
          return;
        }
        if (ownerKey !== undefined) previewOwners.add(ownerKey);
        if (owner === undefined || !SERVER_MODES.includes(owner.component.mode)) {
          ctx.addIssue({
            code: 'custom',
            path: ['ports', index, 'preview'],
            message: `preview port "${mapping.name}" must target a server component (HTTP_SERVICE or BROWSER_DEV_SERVER)`,
          });
        }
      });
  })
  // An AUTO port has no host port in the file; 0 is what the engine reads as "allocate a free one".
  .transform((stack) => ({
    ...stack,
    ports: stack.ports.map((mapping) => ({ ...mapping, hostPort: mapping.hostPort ?? 0 })),
  }));

type StackV1 = z.output<typeof stackSchema>;
export type RunnerImage = z.output<typeof runnerImageSchema>;
export type ComponentRole = z.output<typeof componentSchema>;
export type ComponentReadiness = z.output<typeof readinessSchema>;
export type ComponentDependency = z.output<typeof dependencySchema>;
export type ComponentTask = z.output<typeof componentTaskSchema>;
export type ComponentApi = z.output<typeof componentApiSchema>;
/** The v1 toolchain, plus what a v2 stack carries per component (all absent in v1). */
export type Toolchain = StackV1['toolchains'][number] & {
  readonly runnerProfile?: RunnerProfile | undefined;
  readonly component?: ComponentRole | undefined;
  readonly readiness?: ComponentReadiness | undefined;
  readonly dependsOn?: readonly ComponentDependency[] | undefined;
  /** The route the preview window opens inside this component's origin; absent means `/`. */
  readonly previewPath?: string | undefined;
  /** `AUTO`: the host ports of this component are allocated by the engine (their `hostPort` is 0). */
  readonly hostPublication?: 'AUTO' | undefined;
  readonly tasks?: readonly ComponentTask[] | undefined;
  readonly command?: readonly string[] | undefined;
  /** What a student reads for this component; absent means the alias. */
  readonly displayName?: string | undefined;
  /** The technology Practical knows (`java`, `csharp`, `javascript`); absent means the runner profile. */
  readonly technologyId?: string | undefined;
  readonly framework?: string | undefined;
  /** Where the component documents its HTTP API; absent means Desktop probes the usual routes. */
  readonly api?: ComponentApi | undefined;
};
export type StackService = StackV1['services'][number];
/** The v1 port mapping, plus the `preview` flag of v2 (absent in v1). */
export type PortMapping = StackV1['ports'][number] & { readonly preview?: boolean | undefined };
/** What a session runs: a v1 stack or a v2 one (roles per component). Both parse into this shape. */
export type Stack = Omit<StackV1, 'schemaVersion' | 'toolchains' | 'ports' | 'runnerImages'> & {
  readonly schemaVersion: 1 | 2;
  readonly toolchains: Toolchain[];
  readonly ports: PortMapping[];
  /**
   * Only a v1 stack carries runner images. Absent in v2: the v2 schema is strict and older Desktops
   * reject a field they do not know, so delivering it there would break pairing.
   */
  readonly runnerImages?: readonly RunnerImage[] | undefined;
};
export type StackNetwork = Stack['network'];
export type EgressMode = StackNetwork['egress'];

export interface StackIssue {
  /** Dotted path, e.g. `toolchains.0.image`. Empty for the root. */
  readonly path: string;
  readonly message: string;
}

export interface StackValidationError {
  readonly issues: readonly StackIssue[];
}

const versionOf = (input: unknown): unknown =>
  typeof input === 'object' && input !== null
    ? (input as { schemaVersion?: unknown }).schemaVersion
    : undefined;

/**
 * Validates an untrusted `stack` (CON-400/CON-401), applying defaults. Never throws. Version 2 is
 * chosen only by an explicit `schemaVersion: 2`; everything else goes through v1 as it always did.
 */
export function parseStack(input: unknown): Result<Stack, StackValidationError> {
  const parsed = (versionOf(input) === 2 ? stackSchemaV2 : stackSchema).safeParse(input);
  if (parsed.success) {
    return ok(parsed.data);
  }
  return err({
    issues: parsed.error.issues.map((issue) => ({
      path: issue.path.map(String).join('.'),
      message: issue.message,
    })),
  });
}
