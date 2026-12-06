import { randomUUID } from 'node:crypto';

/**
 * Mock endpoints for cohort community (Tema 08 - Grupo 8),
 * supporting forums, paginated feed of posts, thread detail, voting,
 * question creation, answering, active vs read-only modes, and course cohort context.
 */
export function registerCommunityMock(app, { requireSession } = {}) {
  const base = '/api/community';

  let globalReadOnlyState = false;

  function isReadOnly(req, cohortId) {
    if (req.query.readonly === 'true' || req.query.read_only === 'true') return true;
    if (req.query.readonly === 'false' || req.query.read_only === 'false') return false;
    const lower = (cohortId || '').toLowerCase();
    if (lower.includes('archived') || lower.includes('readonly') || lower.includes('read-only')) {
      return true;
    }
    return globalReadOnlyState;
  }

  function is409Scenario(req, cohortId) {
    if (req.query.scenario === '409' || req.query.conflict === 'true') return true;
    return (cohortId || '').toLowerCase().includes('409');
  }

  function sendCommunityReadOnlyConflict(res, cohortId) {
    res.status(409).json({
      type: 'https://tpi.utn.edu.ar/errors/community-read-only',
      title: 'community-read-only',
      status: 409,
      detail: 'Esta comunidad está archivada y se encuentra en modo solo lectura.',
      instance: `/api/community/cohorts/${cohortId}`,
      request_id: randomUUID(),
    });
  }

  function sendValidationFailed(res, cohortId, detail) {
    res.status(422).json({
      type: 'https://tpi.utn.edu.ar/errors/validation-failed',
      title: 'validation-failed',
      status: 422,
      detail,
      instance: `/api/community/cohorts/${cohortId}/forums/order`,
      request_id: randomUUID(),
    });
  }

  // Like the backend: a cohort holds at most 50 forums (archived included) and a description at most
  // 400 characters.
  const MAX_FORUMS = 50;
  const MAX_DESCRIPTION_LENGTH = 400;

  function sendForumLimitReached(res, cohortId) {
    res.status(409).json({
      type: 'https://tpi.utn.edu.ar/errors/forum-limit-reached',
      title: 'forum-limit-reached',
      status: 409,
      detail: `The cohort already has the maximum of ${MAX_FORUMS} forums.`,
      instance: `/api/community/cohorts/${cohortId}/forums`,
      params: { max: MAX_FORUMS },
      request_id: randomUUID(),
    });
  }

  function sendDescriptionTooLong(res, instance) {
    res.status(422).json({
      type: 'https://tpi.utn.edu.ar/errors/validation-failed',
      title: 'validation-failed',
      status: 422,
      detail: `description must have at most ${MAX_DESCRIPTION_LENGTH} characters.`,
      instance,
      errors: [
        {
          field: 'description',
          code: 'VALIDATION_TOO_LONG',
          params: { max: MAX_DESCRIPTION_LENGTH },
          message: `description must have at most ${MAX_DESCRIPTION_LENGTH} characters.`,
        },
      ],
      request_id: randomUUID(),
    });
  }

  let forums = [
    {
      id: 'f-general',
      cohort_id: 'c-active',
      title: 'General',
      description: 'Consultas generales de cursada, anuncios y dudas generales de la materia',
      display_order: 1,
      is_official: true,
      is_archived: false,
      created_by_user_id: 'u-docente',
      created_at: '2026-10-15T12:00:00Z',
    },
    {
      id: 'f-practicos',
      cohort_id: 'c-active',
      title: 'Trabajos Prácticos',
      description: 'Dudas sobre los TPs, entregas de código, frontend, backend y despliegue',
      display_order: 2,
      is_official: true,
      is_archived: false,
      created_by_user_id: 'u-docente',
      created_at: '2026-10-15T12:00:00Z',
    },
    {
      id: 'f-teoria',
      cohort_id: 'c-active',
      title: 'Teoría y Algoritmos',
      description: 'Debates conceptuales, arquitecturas limpias, algoritmos y preguntas de examen',
      display_order: 3,
      is_official: true,
      is_archived: false,
      created_by_user_id: 'u-docente',
      created_at: '2026-10-15T12:00:00Z',
    },
  ];

  // Content formats like the backend: posts and answers are MARKDOWN (default) or HTML, comments are
  // MARKDOWN when written now. Anything else is a 422. Rows without a format read as the default.
  const POST_FORMATS = ['MARKDOWN', 'HTML'];
  const COMMENT_FORMATS = ['MARKDOWN'];

  /** The format of a request body, the default when absent, or null when it is not allowed. */
  function requestedFormat(body, allowed) {
    const value = body?.contentFormat ?? body?.content_format;
    if (value === undefined || value === null) return 'MARKDOWN';
    return allowed.includes(value) ? value : null;
  }

  function sendInvalidContentFormat(res, instance) {
    res.status(422).json({
      type: 'https://tpi.utn.edu.ar/errors/validation-failed',
      title: 'validation-failed',
      status: 422,
      detail: 'content_format is not allowed here.',
      instance,
      request_id: randomUUID(),
    });
  }

  // Comments by the id of what they hang from: a post id, or an answer id.
  const commentsStore = {};

  function commentsOf(targetId) {
    return (commentsStore[targetId] || []).map(comment => ({
      ...comment,
      content_format: comment.content_format || 'TEXT',
    }));
  }

  function answerWithFormat(answer) {
    return {
      ...answer,
      content_format: answer.content_format || 'MARKDOWN',
      comments: commentsOf(answer.id),
    };
  }

  let posts = [
    {
      id: 'post-1',
      forum_id: 'f-general',
      post_type: 'QUESTION',
      title: '¿Cómo implementar ChangeDetectionStrategy.OnPush correctamente con Signals?',
      content_markdown:
        "Buenas gente, estoy refactorizando componentes presentacionales para cumplir con la regla OnPush. Al mutar un Signal en el store del padre, ¿el hijo OnPush siempre reacciona sin invocar markForCheck()?\n\n```typescript\n@Component({\n  selector: 'app-counter',\n  changeDetection: ChangeDetectionStrategy.OnPush,\n  template: `<p>{{ count() }}</p>`\n})\nexport class CounterComponent {\n  readonly count = input.required<number>();\n}\n```",
      status: 'OPEN',
      author: {
        user_id: 'u-1',
        display_name: 'Martín Gómez',
        avatar_url: null,
      },
      tags: [
        { id: 't-angular', name: 'Angular', normalized_name: 'angular', usage_count: 24 },
        { id: 't-signals', name: 'Signals', normalized_name: 'signals', usage_count: 18 },
      ],
      score: 18,
      answers_count: 2,
      is_featured: true,
      has_accepted_answer: true,
      created_at: new Date(Date.now() - 2 * 3600 * 1000).toISOString(),
    },
    {
      id: 'post-2',
      forum_id: 'f-practicos',
      post_type: 'QUESTION',
      title: 'TP3: Error de compilación al inyectar HttpGenericService en Zoneless',
      content_markdown:
        'Hola a todos, al ejecutar `npm run test` me tira error de provider en HttpGenericService. ¿Hace falta agregar provideHttpClient() con provideZonelessChangeDetection()? Saludos.',
      status: 'OPEN',
      author: {
        user_id: 'u-2',
        display_name: 'Sofía Rossi',
        avatar_url: null,
      },
      tags: [
        { id: 't-tp3', name: 'TP3', normalized_name: 'tp3', usage_count: 12 },
        { id: 't-zoneless', name: 'Zoneless', normalized_name: 'zoneless', usage_count: 9 },
      ],
      score: 7,
      answers_count: 1,
      is_featured: false,
      has_accepted_answer: false,
      created_at: new Date(Date.now() - 5 * 3600 * 1000).toISOString(),
    },
    {
      id: 'post-3',
      forum_id: 'f-teoria',
      post_type: 'QUESTION',
      title: 'Duda sobre complejidad temporal en algoritmos de árbol B+ y hash distribuido',
      content_markdown:
        'Profesor, en el apunte de almacenamiento distribuido dice que la búsqueda en árbol B+ es O(log_B N) mientras que en tabla hash distribuida (DHT tipo Chord) es O(log N). ¿Cuál es la ventaja de B+ para consultas por rango?',
      status: 'OPEN',
      author: {
        user_id: 'u-3',
        display_name: 'Lucas Benítez',
        avatar_url: null,
      },
      tags: [
        { id: 't-algoritmos', name: 'Algoritmos', normalized_name: 'algoritmos', usage_count: 8 },
        {
          id: 't-estructuras',
          name: 'Estructuras',
          normalized_name: 'estructuras',
          usage_count: 6,
        },
      ],
      score: 12,
      answers_count: 0,
      is_featured: false,
      has_accepted_answer: false,
      created_at: new Date(Date.now() - 24 * 3600 * 1000).toISOString(),
    },
    {
      id: 'post-4',
      forum_id: 'f-general',
      post_type: 'CHALLENGE_RESOLUTION',
      title: 'Resolución Desafío 2: Consulta SQL con Window Functions y CTEs optimizadas',
      content_markdown:
        'Les comparto la solución al desafío de ranking ponderado utilizando CTEs recursivas y window function `DENSE_RANK() OVER (PARTITION BY curso_id ORDER BY nota DESC)`. Funciona perfecto con PostgreSQL 16 y pasó todos los tests automáticos.',
      status: 'OPEN',
      author: {
        user_id: 'u-4',
        display_name: 'Valentina Cruz',
        avatar_url: null,
      },
      tags: [
        { id: 't-sql', name: 'SQL', normalized_name: 'sql', usage_count: 15 },
        { id: 't-desafios', name: 'Desafíos', normalized_name: 'desafios', usage_count: 11 },
      ],
      score: 25,
      answers_count: 2,
      is_featured: true,
      has_accepted_answer: true,
      created_at: new Date(Date.now() - 48 * 3600 * 1000).toISOString(),
    },
    {
      id: 'post-5',
      forum_id: 'f-practicos',
      post_type: 'QUESTION',
      title:
        '¿Qué librería de tokens de diseño se debe consumir en los estilos de cada componente?',
      content_markdown:
        'No me pasa el script `npm run check:tokens` porque puse `#3b82f6` directo en el css del botón. ¿Cuáles son las variables css institucionales permitidas?',
      status: 'OPEN',
      author: {
        user_id: 'u-5',
        display_name: 'Joaquín Silva',
        avatar_url: null,
      },
      tags: [
        { id: 't-ui', name: 'UI-Kit', normalized_name: 'ui-kit', usage_count: 22 },
        { id: 't-tokens', name: 'Tokens', normalized_name: 'tokens', usage_count: 14 },
      ],
      score: 3,
      answers_count: 0,
      is_featured: false,
      has_accepted_answer: false,
      created_at: new Date(Date.now() - 72 * 3600 * 1000).toISOString(),
    },
    {
      id: 'post-6',
      forum_id: 'f-general',
      post_type: 'QUESTION',
      title: 'Guía de convenciones Git y Conventional Commits para el TPI',
      content_markdown:
        'Recuerden que los commits deben seguir el formato Conventional Commits estricto (`feat:`, `fix:`, `chore:`) y nunca incluir líneas de Co-Authored-By ni atribuciones automáticas. El hook pre-commit y el CI rechazan automáticamente cualquier commit con esas líneas.',
      status: 'OPEN',
      author: {
        user_id: 'u-docente',
        display_name: 'Prof. Carlos Sánchez',
        avatar_url: null,
      },
      tags: [
        { id: 't-git', name: 'Git', normalized_name: 'git', usage_count: 16 },
        { id: 't-tpi', name: 'TPI', normalized_name: 'tpi', usage_count: 30 },
      ],
      score: 34,
      answers_count: 3,
      is_featured: true,
      has_accepted_answer: true,
      created_at: new Date(Date.now() - 80 * 3600 * 1000).toISOString(),
    },
    {
      id: 'post-7',
      forum_id: 'f-general',
      post_type: 'QUESTION',
      title: 'Duda sobre inyección de dependencias: inject() vs constructor en Angular 22',
      content_markdown:
        '¿Por qué la cátedra prohíbe inyectar servicios en el constructor y exige la función `inject()`? ¿Hay ventajas a nivel tipado o tree-shaking?',
      status: 'OPEN',
      author: {
        user_id: 'u-6',
        display_name: 'Ignacio Rossi',
        avatar_url: null,
      },
      tags: [
        { id: 't-angular', name: 'Angular', normalized_name: 'angular', usage_count: 24 },
        { id: 't-di', name: 'DI', normalized_name: 'di', usage_count: 8 },
      ],
      score: 9,
      answers_count: 0,
      is_featured: false,
      has_accepted_answer: false,
      created_at: new Date(Date.now() - 12 * 3600 * 1000).toISOString(),
    },
    {
      id: 'post-8',
      forum_id: 'f-practicos',
      post_type: 'QUESTION',
      title: 'Docker Compose: Configuración de Eureka Server, PostgreSQL y Gateway local',
      content_markdown:
        'Para los que tengan problemas con la resolución de nombres entre contenedores en Windows, les dejo la configuración correcta del archivo docker-compose.yml con network bridge y healthchecks.',
      status: 'OPEN',
      author: {
        user_id: 'u-7',
        display_name: 'Mariano López',
        avatar_url: null,
      },
      tags: [
        { id: 't-docker', name: 'Docker', normalized_name: 'docker', usage_count: 17 },
        { id: 't-postgres', name: 'Postgres', normalized_name: 'postgres', usage_count: 13 },
      ],
      score: 21,
      answers_count: 2,
      is_featured: false,
      has_accepted_answer: true,
      created_at: new Date(Date.now() - 30 * 3600 * 1000).toISOString(),
    },
    {
      id: 'post-9',
      forum_id: 'f-practicos',
      post_type: 'CHALLENGE_RESOLUTION',
      title: 'Resolución Desafío 1: Arquitectura Hexagonal en Spring Boot y DTO mappers',
      content_markdown:
        'Paso el repositorio del Desafío 1 donde desacoplamos el dominio de los adaptadores de infraestructura (JPA y Web) con puertos e interfaces limpias.',
      status: 'OPEN',
      author: {
        user_id: 'u-8',
        display_name: 'Camila Fernández',
        avatar_url: null,
      },
      tags: [
        { id: 't-hexagonal', name: 'Hexagonal', normalized_name: 'hexagonal', usage_count: 10 },
        {
          id: 't-spring-boot',
          name: 'Spring-Boot',
          normalized_name: 'spring-boot',
          usage_count: 19,
        },
      ],
      score: 38,
      answers_count: 2,
      is_featured: true,
      has_accepted_answer: true,
      created_at: new Date(Date.now() - 50 * 3600 * 1000).toISOString(),
    },
    {
      id: 'post-10',
      forum_id: 'f-practicos',
      post_type: 'QUESTION',
      title: 'Error 403 Forbidden al enviar cookie de sesión desde el frontend al gateway',
      content_markdown:
        'Al hacer llamadas a través de Nginx/Proxy, la cookie `SameSite=Strict` no viaja cuando navego entre dominios distintos. ¿Conviene usar `SameSite=Lax` para desarrollo?',
      status: 'OPEN',
      author: {
        user_id: 'u-9',
        display_name: 'Gastón Morales',
        avatar_url: null,
      },
      tags: [
        { id: 't-jwt', name: 'JWT', normalized_name: 'jwt', usage_count: 7 },
        { id: 't-auth', name: 'Auth', normalized_name: 'auth', usage_count: 12 },
      ],
      score: 5,
      answers_count: 0,
      is_featured: false,
      has_accepted_answer: false,
      created_at: new Date(Date.now() - 8 * 3600 * 1000).toISOString(),
    },
    {
      id: 'post-11',
      forum_id: 'f-teoria',
      post_type: 'QUESTION',
      title: '¿Cuándo conviene usar optimistic locking con @Version vs pessimistic locking en JPA?',
      content_markdown:
        'Para la inscripción a cursos con cupos limitados, ¿alcanza con un campo @Version o se genera mucha contención si muchos alumnos se inscriben al mismo segundo?',
      status: 'OPEN',
      author: {
        user_id: 'u-10',
        display_name: 'Nicolás Herrera',
        avatar_url: null,
      },
      tags: [
        { id: 't-jpa', name: 'JPA', normalized_name: 'jpa', usage_count: 9 },
        {
          id: 't-concurrencia',
          name: 'Concurrencia',
          normalized_name: 'concurrencia',
          usage_count: 7,
        },
      ],
      score: 16,
      answers_count: 1,
      is_featured: false,
      has_accepted_answer: false,
      created_at: new Date(Date.now() - 40 * 3600 * 1000).toISOString(),
    },
    {
      id: 'post-12',
      forum_id: 'f-teoria',
      post_type: 'QUESTION',
      title:
        'Preguntas tipo parcial: Consistencia eventual vs ACID en arquitecturas de microservicios',
      content_markdown:
        '¿Alguien tiene a mano el resumen del teorema CAP y cómo se implementa el patrón Saga orquestado para compensar transacciones fallidas en el TPI?',
      status: 'OPEN',
      author: {
        user_id: 'u-11',
        display_name: 'Lucía Moyano',
        avatar_url: null,
      },
      tags: [
        {
          id: 't-microservicios',
          name: 'Microservicios',
          normalized_name: 'microservicios',
          usage_count: 14,
        },
        { id: 't-teoria', name: 'Teoría', normalized_name: 'teoria', usage_count: 20 },
      ],
      score: 29,
      answers_count: 3,
      is_featured: true,
      has_accepted_answer: true,
      created_at: new Date(Date.now() - 60 * 3600 * 1000).toISOString(),
    },
  ];

  const answersStore = {
    'post-1': [
      {
        id: 'ans-1-1',
        post_id: 'post-1',
        author_user_id: 'u-docente',
        author: {
          user_id: 'u-docente',
          display_name: 'Prof. Carlos Sánchez',
          avatar_url: null,
        },
        content_markdown:
          '¡Exacto Martín! En Angular 22 Zoneless con OnPush, cuando se utiliza un `input()` basado en Signals o un `signal()` leído directamente en el template, Angular marca automáticamente la vista como sucia (dirty) en el grafo de reactividad reactiva pura. No necesitás llamar a `ChangeDetectorRef.markForCheck()`.\n\nLo fundamental es declarar las propiedades como `readonly` y no generar efectos colaterales dentro de `computed()`.',
        score: 16,
        upvotes_count: 16,
        downvotes_count: 0,
        my_vote: null,
        is_accepted: true,
        is_teacher_validated: true,
        is_author_accepted: true,
        created_at: new Date(Date.now() - 1 * 3600 * 1000).toISOString(),
        updated_at: new Date(Date.now() - 1 * 3600 * 1000).toISOString(),
        comments: [],
      },
      {
        id: 'ans-1-2',
        post_id: 'post-1',
        author_user_id: 'u-4',
        author: {
          user_id: 'u-4',
          display_name: 'Valentina Cruz',
          avatar_url: null,
        },
        content_markdown:
          'Sumo a lo que dice el profe: si usás NgRx SignalStore con `withState` o `withMethods`, el enlace con el componente es instantáneo y súper fluido. ¡Queda mucho más limpio que con RxJS Subjects!',
        score: 8,
        upvotes_count: 8,
        downvotes_count: 0,
        my_vote: null,
        is_accepted: false,
        is_teacher_validated: false,
        is_author_accepted: false,
        created_at: new Date(Date.now() - 30 * 60 * 1000).toISOString(),
        updated_at: new Date(Date.now() - 30 * 60 * 1000).toISOString(),
        comments: [],
      },
    ],
    'post-2': [
      {
        id: 'ans-2-1',
        post_id: 'post-2',
        author_user_id: 'u-docente',
        author: {
          user_id: 'u-docente',
          display_name: 'Prof. Carlos Sánchez',
          avatar_url: null,
        },
        content_markdown:
          'Hola Sofía, sí, en la configuración de tests con TestBed necesitás proveer `provideHttpClient()` y `provideHttpClientTesting()`. Recordá nunca usar Karma ni zone.js, estamos 100% sobre Vitest.',
        score: 6,
        upvotes_count: 6,
        downvotes_count: 0,
        my_vote: null,
        is_accepted: false,
        is_teacher_validated: true,
        is_author_accepted: false,
        created_at: new Date(Date.now() - 4 * 3600 * 1000).toISOString(),
        updated_at: new Date(Date.now() - 4 * 3600 * 1000).toISOString(),
        comments: [],
      },
    ],
    'post-4': [
      {
        id: 'ans-4-1',
        post_id: 'post-4',
        author_user_id: 'u-docente',
        author: {
          user_id: 'u-docente',
          display_name: 'Prof. Carlos Sánchez',
          avatar_url: null,
        },
        content_markdown:
          '¡Impecable solución Valentina! Excelente aplicación de window functions sin escaneos completos de tabla. Queda convalidada como solución de referencia para la comisión.',
        score: 18,
        upvotes_count: 18,
        downvotes_count: 0,
        my_vote: null,
        is_accepted: true,
        is_teacher_validated: true,
        is_author_accepted: true,
        created_at: new Date(Date.now() - 40 * 3600 * 1000).toISOString(),
        updated_at: new Date(Date.now() - 40 * 3600 * 1000).toISOString(),
        comments: [],
      },
    ],
    'post-6': [
      {
        id: 'ans-6-1',
        post_id: 'post-6',
        author_user_id: 'u-1',
        author: {
          user_id: 'u-1',
          display_name: 'Martín Gómez',
          avatar_url: null,
        },
        content_markdown:
          '¡Gracias profe! Para los que tengan commits previos con autores duplicados, pueden hacer `git rebase -i origin/develop` y marcar `reword` para limpiarlos antes de pushear.',
        score: 12,
        upvotes_count: 12,
        downvotes_count: 0,
        my_vote: null,
        is_accepted: true,
        is_teacher_validated: false,
        is_author_accepted: true,
        created_at: new Date(Date.now() - 70 * 3600 * 1000).toISOString(),
        updated_at: new Date(Date.now() - 70 * 3600 * 1000).toISOString(),
        comments: [],
      },
    ],
    'post-8': [
      {
        id: 'ans-8-1',
        post_id: 'post-8',
        author_user_id: 'u-docente',
        author: {
          user_id: 'u-docente',
          display_name: 'Prof. Carlos Sánchez',
          avatar_url: null,
        },
        content_markdown:
          'Buen aporte Mariano. Recuerden que en frontend siempre consumimos `environment.apiUrl` que apunta a `/api`, y el `proxy.conf.json` se encarga de rutear hacia los microservicios sin hardcodear localhost:8080.',
        score: 15,
        upvotes_count: 15,
        downvotes_count: 0,
        my_vote: null,
        is_accepted: true,
        is_teacher_validated: true,
        is_author_accepted: true,
        created_at: new Date(Date.now() - 20 * 3600 * 1000).toISOString(),
        updated_at: new Date(Date.now() - 20 * 3600 * 1000).toISOString(),
        comments: [],
      },
    ],
    'post-9': [
      {
        id: 'ans-9-1',
        post_id: 'post-9',
        author_user_id: 'u-docente',
        author: {
          user_id: 'u-docente',
          display_name: 'Prof. Carlos Sánchez',
          avatar_url: null,
        },
        content_markdown:
          'Excelente división de paquetes Camila: `domain`, `ports.in`, `ports.out`, y `adapters.in.web`, `adapters.out.persistence`. Así es como se construye software mantenible.',
        score: 24,
        upvotes_count: 24,
        downvotes_count: 0,
        my_vote: null,
        is_accepted: true,
        is_teacher_validated: true,
        is_author_accepted: true,
        created_at: new Date(Date.now() - 45 * 3600 * 1000).toISOString(),
        updated_at: new Date(Date.now() - 45 * 3600 * 1000).toISOString(),
        comments: [],
      },
    ],
    'post-12': [
      {
        id: 'ans-12-1',
        post_id: 'post-12',
        author_user_id: 'u-docente',
        author: {
          user_id: 'u-docente',
          display_name: 'Prof. Carlos Sánchez',
          avatar_url: null,
        },
        content_markdown:
          'Hola Lucía. Para microservicios no existe 2PC (Two-Phase Commit) por temas de latencia y disponibilidad. Se aplica consistencia eventual mediante eventos (RabbitMQ / Kafka) y el patrón Saga: cada servicio ejecuta su transacción local y, si alguno falla, se disparan transacciones compensatorias en reversa.',
        score: 22,
        upvotes_count: 22,
        downvotes_count: 0,
        my_vote: null,
        is_accepted: true,
        is_teacher_validated: true,
        is_author_accepted: true,
        created_at: new Date(Date.now() - 55 * 3600 * 1000).toISOString(),
        updated_at: new Date(Date.now() - 55 * 3600 * 1000).toISOString(),
        comments: [],
      },
    ],
  };

  // GET /api/community/cohorts/:cohortId
  app.get(`${base}/cohorts/:cohortId`, (req, res) => {
    const { cohortId } = req.params;

    if (is409Scenario(req, cohortId)) {
      return sendCommunityReadOnlyConflict(res, cohortId);
    }

    const readOnly = isReadOnly(req, cohortId);

    res.json({
      id: `comm-${cohortId}`,
      cohort_id: cohortId,
      course_base_id: 'course-base-p4',
      name:
        cohortId === 'c-active' ? 'Comunidad de Programación IV' : `Comunidad Cohorte ${cohortId}`,
      status: readOnly ? 'READ_ONLY' : 'ACTIVE',
      rules:
        'Normas de convivencia: respeto mutuo, código limpio, foco académico y apego a las convenciones institucionales.',
      active_forums_count: forums.filter(f => !f.is_archived).length,
      total_posts_count: posts.length,
      created_at: '2026-10-15T12:00:00Z',
      archived_at: readOnly ? '2026-10-19T18:00:00Z' : null,
    });
  });

  // GET /api/community/cohorts/:cohortId/me
  app.get(`${base}/cohorts/:cohortId/me`, (req, res) => {
    const { cohortId } = req.params;

    if (is409Scenario(req, cohortId)) {
      return sendCommunityReadOnlyConflict(res, cohortId);
    }

    const readOnly = isReadOnly(req, cohortId);

    res.json({
      user_id: 'user-mock-123',
      cohort_id: cohortId,
      cohort_role: 'STUDENT',
      is_cohort_moderator: true,
      is_read_only: readOnly,
      permissions: {
        can_create_posts: !readOnly,
        can_reply: !readOnly,
        can_vote: !readOnly,
        can_create_forums: !readOnly,
        can_manage_forums: !readOnly,
        can_edit_tags_and_titles: !readOnly,
        can_close_questions: !readOnly,
        can_mark_duplicates: !readOnly,
        can_hide_content: !readOnly,
        can_manage_reports: !readOnly,
        can_validate_officially: false,
        can_lock_posts: false,
        can_feature_posts: !readOnly,
        can_assign_moderators: false,
        can_view_audit: !readOnly,
      },
    });
  });

  // GET /api/community/cohorts/:cohortId/forums
  app.get(`${base}/cohorts/:cohortId/forums`, (req, res) => {
    const { cohortId } = req.params;

    if (is409Scenario(req, cohortId)) {
      return sendCommunityReadOnlyConflict(res, cohortId);
    }

    res.json(forums.map(f => ({ ...f, cohort_id: cohortId })));
  });

  // POST /api/community/cohorts/:cohortId/forums (Create forum)
  app.post(`${base}/cohorts/:cohortId/forums`, (req, res) => {
    const { cohortId } = req.params;
    if (isReadOnly(req, cohortId)) {
      return sendCommunityReadOnlyConflict(res, cohortId);
    }
    if (String(req.body?.description ?? '').length > MAX_DESCRIPTION_LENGTH) {
      return sendDescriptionTooLong(res, `/api/community/cohorts/${cohortId}/forums`);
    }
    if (forums.length >= MAX_FORUMS) {
      return sendForumLimitReached(res, cohortId);
    }
    const newForum = {
      id: `f-${randomUUID()}`,
      cohort_id: cohortId,
      title: req.body?.title || 'Nuevo Foro',
      description: req.body?.description || '',
      // Like the backend: without a display order the forum goes at the end (MAX + 1).
      display_order: forums.reduce((max, f) => Math.max(max, f.display_order), -1) + 1,
      is_official: false,
      is_archived: false,
      created_by_user_id: 'user-mock-123',
      created_at: new Date().toISOString(),
    };
    forums.push(newForum);
    res.status(201).json(newForum);
  });

  // PUT /api/community/cohorts/:cohortId/forums/order (Save the whole forum order)
  // forum_ids must be exactly the forums of the cohort, archived included; otherwise 422.
  app.put(`${base}/cohorts/:cohortId/forums/order`, (req, res) => {
    const { cohortId } = req.params;
    if (isReadOnly(req, cohortId) || is409Scenario(req, cohortId)) {
      return sendCommunityReadOnlyConflict(res, cohortId);
    }

    const ids = req.body?.forum_ids ?? req.body?.forumIds;
    if (!Array.isArray(ids) || ids.length === 0) {
      return sendValidationFailed(res, cohortId, 'forum_ids must list the forums of the cohort.');
    }
    const known = new Set(forums.map(f => f.id));
    const isExactSet =
      ids.length === forums.length &&
      new Set(ids).size === ids.length &&
      ids.every(id => known.has(id));
    if (!isExactSet) {
      return sendValidationFailed(
        res,
        cohortId,
        'forum_ids must contain every forum of the cohort exactly once.',
      );
    }

    forums = ids.map((id, index) => ({ ...forums.find(f => f.id === id), display_order: index }));
    res.json(forums.map(f => ({ ...f, cohort_id: cohortId })));
  });

  // PATCH /api/community/forums/:forumId (Update forum)
  app.patch(`${base}/forums/:forumId`, (req, res) => {
    const { forumId } = req.params;
    const forum = forums.find(f => f.id === forumId);
    if (!forum) {
      return res.status(404).json({ title: 'Foro no encontrado', status: 404 });
    }
    if (String(req.body?.description ?? '').length > MAX_DESCRIPTION_LENGTH) {
      return sendDescriptionTooLong(res, `/api/community/forums/${forumId}`);
    }
    if (req.body?.title !== undefined) forum.title = req.body.title;
    if (req.body?.description !== undefined) forum.description = req.body.description;
    if (req.body?.isArchived !== undefined) forum.is_archived = req.body.isArchived;
    if (req.body?.is_archived !== undefined) forum.is_archived = req.body.is_archived;
    res.json(forum);
  });

  // GET /api/community/cohorts/:cohortId/posts (Feed)
  app.get(`${base}/cohorts/:cohortId/posts`, (req, res) => {
    const { cohortId } = req.params;

    if (is409Scenario(req, cohortId)) {
      return sendCommunityReadOnlyConflict(res, cohortId);
    }

    let filtered = [...posts];

    // Filter by forum
    if (req.query.forum_id) {
      filtered = filtered.filter(p => p.forum_id === req.query.forum_id);
    }

    // Filter by search query
    if (req.query.q) {
      const q = String(req.query.q).toLowerCase().trim();
      filtered = filtered.filter(
        p =>
          p.title.toLowerCase().includes(q) ||
          p.content_markdown.toLowerCase().includes(q) ||
          p.tags.some(t => t.name.toLowerCase().includes(q) || t.normalized_name.includes(q)),
      );
    }

    // Filter by tag: repeated ?tag=a&tag=b, a post must carry all of them
    const wantedTags = []
      .concat(req.query.tag ?? [])
      .map(tag => String(tag).toLowerCase().trim())
      .filter(Boolean);
    for (const tagQuery of wantedTags) {
      filtered = filtered.filter(p =>
        p.tags.some(t => t.name.toLowerCase() === tagQuery || t.normalized_name === tagQuery),
      );
    }

    // Tab sort / filter
    const tab = (req.query.tab || 'recent').toLowerCase();
    if (tab === 'popular') {
      filtered.sort((a, b) => b.score - a.score);
    } else if (tab === 'unanswered') {
      filtered = filtered.filter(p => p.answers_count === 0);
      filtered.sort((a, b) => new Date(b.created_at).getTime() - new Date(a.created_at).getTime());
    } else if (tab === 'featured') {
      filtered = filtered.filter(p => p.is_featured);
      filtered.sort((a, b) => new Date(b.created_at).getTime() - new Date(a.created_at).getTime());
    } else if (tab === 'resolutions') {
      filtered = filtered.filter(p => p.post_type === 'CHALLENGE_RESOLUTION');
      filtered.sort((a, b) => new Date(b.created_at).getTime() - new Date(a.created_at).getTime());
    } else {
      // 'recent'
      filtered.sort((a, b) => new Date(b.created_at).getTime() - new Date(a.created_at).getTime());
    }

    const page = Math.max(0, parseInt(req.query.page, 10) || 0);
    const size = Math.max(1, parseInt(req.query.size, 10) || 20);
    const total = filtered.length;
    const paginated = filtered.slice(page * size, (page + 1) * size);

    res.json({
      items: paginated,
      page,
      size,
      total,
    });
  });

  // GET /api/community/posts/:postId (Thread Detail)
  app.get(`${base}/posts/:postId`, (req, res) => {
    const { postId } = req.params;
    const post = posts.find(p => p.id === postId) || posts[0];
    const postAnswers = answersStore[post.id] || [];

    res.json({
      id: post.id,
      cohort_id: 'c-active',
      forum_id: post.forum_id,
      author_user_id: post.author.user_id,
      author: post.author,
      post_type: post.post_type,
      title: post.title,
      content_markdown:
        post.content_markdown ||
        'Buenas gente, les comparto esta consulta sobre el avance del proyecto.',
      content_format: post.content_format || 'MARKDOWN',
      status: post.status,
      score: post.score,
      upvotes_count: Math.max(0, post.score),
      downvotes_count: 0,
      my_vote: post.my_vote || null,
      answers_count: postAnswers.length,
      views_count: 42 + post.score * 3,
      is_featured: post.is_featured,
      is_teacher_validated: post.has_accepted_answer,
      is_deleted: false,
      created_at: post.created_at,
      updated_at: post.created_at,
      tags: post.tags,
      attachments: [],
      comments: commentsOf(post.id),
      answers: postAnswers.map(answerWithFormat),
      page: 0,
      size: 50,
      total_answers: postAnswers.length,
      totalPages: 1,
    });
  });

  // PUT /api/community/posts/:postId/vote
  app.put(`${base}/posts/:postId/vote`, (req, res) => {
    const { postId } = req.params;
    const post = posts.find(p => p.id === postId);
    const value = req.body?.value;

    if (post) {
      if (post.my_vote === value) {
        // Toggle off
        post.score -= value === 'UP' ? 1 : -1;
        post.my_vote = null;
      } else {
        const prevDelta = post.my_vote === 'UP' ? 1 : post.my_vote === 'DOWN' ? -1 : 0;
        const newDelta = value === 'UP' ? 1 : value === 'DOWN' ? -1 : 0;
        post.score += newDelta - prevDelta;
        post.my_vote = value;
      }
    }

    res.json({
      target_id: postId,
      target_type: 'POST',
      new_score: post ? post.score : value === 'UP' ? 1 : -1,
      user_vote: post ? post.my_vote : value,
    });
  });

  // POST /api/community/posts/:postId/answers (Answer submission)
  app.post(`${base}/posts/:postId/answers`, (req, res) => {
    const { postId } = req.params;
    const post = posts.find(p => p.id === postId);
    const contentFormat = requestedFormat(req.body, POST_FORMATS);
    if (!contentFormat) return sendInvalidContentFormat(res, `${base}/posts/${postId}/answers`);

    const newAnswer = {
      id: `ans-${Date.now()}`,
      post_id: postId,
      author_user_id: 'user-mock-123',
      author: {
        user_id: 'user-mock-123',
        display_name: 'Alumno D.',
        avatar_url: null,
      },
      content_markdown:
        req.body?.contentMarkdown || req.body?.content_markdown || 'Respuesta agregada.',
      content_format: contentFormat,
      score: 1,
      upvotes_count: 1,
      downvotes_count: 0,
      my_vote: 'UP',
      is_accepted: false,
      is_teacher_validated: false,
      is_author_accepted: false,
      created_at: new Date().toISOString(),
      updated_at: new Date().toISOString(),
      comments: [],
    };

    if (!answersStore[postId]) {
      answersStore[postId] = [];
    }
    answersStore[postId].push(newAnswer);

    if (post) {
      post.answers_count = answersStore[postId].length;
    }

    res.status(201).json(newAnswer);
  });

  // PUT /api/community/answers/:answerId/vote
  app.put(`${base}/answers/:answerId/vote`, (req, res) => {
    const { answerId } = req.params;
    const value = req.body?.value;
    let foundAnswer = null;

    for (const postAnswers of Object.values(answersStore)) {
      const match = postAnswers.find(a => a.id === answerId);
      if (match) {
        foundAnswer = match;
        break;
      }
    }

    if (foundAnswer) {
      const delta = value === 'UP' ? 1 : value === 'DOWN' ? -1 : 0;
      foundAnswer.score += delta;
      foundAnswer.my_vote = value;
    }

    res.json({
      target_id: answerId,
      target_type: 'ANSWER',
      new_score: foundAnswer ? foundAnswer.score : 1,
      user_vote: value,
    });
  });

  // POST /api/community/answers/:answerId/accept
  app.post(`${base}/answers/:answerId/accept`, (req, res) => {
    const { answerId } = req.params;
    let parentPost = null;

    for (const [postId, postAnswers] of Object.entries(answersStore)) {
      const match = postAnswers.find(a => a.id === answerId);
      if (match) {
        match.is_accepted = !match.is_accepted;
        parentPost = posts.find(p => p.id === postId);
        if (parentPost) {
          parentPost.has_accepted_answer = match.is_accepted;
        }
        break;
      }
    }

    res.json(parentPost || posts[0]);
  });

  // POST /api/community/forums/:forumId/posts (Create post from question editor)
  app.post(`${base}/forums/:forumId/posts`, (req, res) => {
    const { forumId } = req.params;
    const forum = forums.find(f => f.id === forumId) || forums[0];
    const postType = req.body?.postType || req.body?.post_type || 'QUESTION';
    const tagNames = req.body?.tags || ['general'];
    const contentFormat = requestedFormat(req.body, POST_FORMATS);
    if (!contentFormat) return sendInvalidContentFormat(res, `${base}/forums/${forumId}/posts`);

    const newPost = {
      id: `post-${Date.now()}`,
      forum_id: forum.id,
      post_type: postType,
      title: req.body?.title || 'Nueva consulta',
      content_markdown:
        req.body?.contentMarkdown || req.body?.content_markdown || req.body?.content || '',
      content_format: contentFormat,
      status: 'OPEN',
      author: {
        user_id: 'user-mock-123',
        display_name: 'Alumno D.',
        avatar_url: null,
      },
      tags: tagNames.map((name, idx) => ({
        id: `t-${name.toLowerCase()}`,
        name,
        normalized_name: name.toLowerCase(),
        usage_count: 5 + idx,
      })),
      score: 1,
      answers_count: 0,
      is_featured: false,
      has_accepted_answer: false,
      created_at: new Date().toISOString(),
    };

    posts.unshift(newPost);
    answersStore[newPost.id] = [];

    res.status(201).json({
      id: newPost.id,
      forumId: newPost.forum_id,
      title: newPost.title,
      postType: newPost.post_type,
      contentFormat: newPost.content_format,
      createdAt: newPost.created_at,
    });
  });

  // PATCH /api/community/posts/:postId (edit title, body and the format of the body)
  app.patch(`${base}/posts/:postId`, (req, res) => {
    const post = posts.find(p => p.id === req.params.postId);
    if (!post) return res.status(404).json({ title: 'not-found', status: 404 });
    const contentFormat = requestedFormat(req.body, POST_FORMATS);
    if (!contentFormat) return sendInvalidContentFormat(res, `${base}/posts/${post.id}`);

    const content = req.body?.contentMarkdown ?? req.body?.content_markdown;
    if (typeof req.body?.title === 'string') post.title = req.body.title;
    if (typeof content === 'string') {
      post.content_markdown = content;
      post.content_format = contentFormat;
    }
    res.json({ ...post, content_format: post.content_format || 'MARKDOWN' });
  });

  // PATCH /api/community/answers/:answerId (edit body and the format of the body)
  app.patch(`${base}/answers/:answerId`, (req, res) => {
    const { answerId } = req.params;
    const answer = Object.values(answersStore)
      .flat()
      .find(a => a.id === answerId);
    if (!answer) return res.status(404).json({ title: 'not-found', status: 404 });
    const contentFormat = requestedFormat(req.body, POST_FORMATS);
    if (!contentFormat) return sendInvalidContentFormat(res, `${base}/answers/${answerId}`);

    const content = req.body?.contentMarkdown ?? req.body?.content_markdown;
    if (typeof content === 'string') {
      answer.content_markdown = content;
      answer.content_format = contentFormat;
      answer.updated_at = new Date().toISOString();
    }
    res.json(answerWithFormat(answer));
  });

  function createComment(req, res, { postId, answerId }) {
    const targetId = answerId ?? postId;
    const contentFormat = requestedFormat(req.body, COMMENT_FORMATS);
    if (!contentFormat) return sendInvalidContentFormat(res, req.originalUrl);
    const text = req.body?.contentText ?? req.body?.content_text;
    if (typeof text !== 'string' || !text.trim() || text.length > 1000) {
      return res.status(422).json({
        type: 'https://tpi.utn.edu.ar/errors/validation-failed',
        title: 'validation-failed',
        status: 422,
        detail: 'content_text must have between 1 and 1000 characters.',
        instance: req.originalUrl,
        request_id: randomUUID(),
      });
    }

    const comment = {
      id: `comment-${randomUUID()}`,
      post_id: postId,
      answer_id: answerId ?? null,
      author_user_id: 'user-mock-123',
      author: { user_id: 'user-mock-123', display_name: 'Alumno D.', avatar_url: null },
      content_text: text,
      content_format: contentFormat,
      is_hidden: false,
      is_deleted: false,
      created_at: new Date().toISOString(),
    };
    (commentsStore[targetId] ||= []).push(comment);
    res.status(201).json(comment);
  }

  // POST /api/community/posts/:postId/comments
  app.post(`${base}/posts/:postId/comments`, (req, res) =>
    createComment(req, res, { postId: req.params.postId }),
  );

  // POST /api/community/answers/:answerId/comments
  app.post(`${base}/answers/:answerId/comments`, (req, res) => {
    const answer = Object.values(answersStore)
      .flat()
      .find(a => a.id === req.params.answerId);
    createComment(req, res, { postId: answer?.post_id ?? '', answerId: req.params.answerId });
  });

  // POST /api/community/cohorts/:cohortId/questions (Legacy question creation endpoint)
  app.post(`${base}/cohorts/:cohortId/questions`, (req, res) => {
    const { cohortId } = req.params;
    if (isReadOnly(req, cohortId)) {
      return sendCommunityReadOnlyConflict(res, cohortId);
    }
    const newPost = {
      id: `post-${randomUUID()}`,
      forum_id: req.body?.forum_id || 'f-general',
      post_type: 'QUESTION',
      title: req.body?.title || 'Nueva consulta',
      content_markdown: req.body?.content || 'Consulta generada.',
      status: 'OPEN',
      author: {
        user_id: 'user-mock-123',
        display_name: 'Alumno D.',
        avatar_url: null,
      },
      tags: [{ id: 't-general', name: 'General', normalized_name: 'general', usage_count: 10 }],
      score: 0,
      answers_count: 0,
      is_featured: false,
      has_accepted_answer: false,
      created_at: new Date().toISOString(),
    };
    posts.unshift(newPost);
    answersStore[newPost.id] = [];
    res.status(201).json(newPost);
  });

  // POST /api/community/mock/toggle
  app.post(`${base}/mock/toggle`, (req, res) => {
    globalReadOnlyState = !globalReadOnlyState;
    res.json({
      message: `Community mock readOnly is now ${globalReadOnlyState}`,
      isReadOnly: globalReadOnlyState,
    });
  });

  // Auxiliary course endpoints for cohort preview without Java backend
  app.get('/api/course/students/me/pending-surveys', (req, res) => {
    res.json([]);
  });

  app.get('/api/course/course-cohorts/me', (req, res) => {
    const hasSession = !!req.cookies?.tpi_session && !!requireSession;
    const user = hasSession ? requireSession(req, res) : null;
    if (hasSession && !user) return;
    if (['PROFESSOR', 'GESTOR'].includes(user?.role)) {
      return res.json({
        content: [
          {
            id: 'mock-course-cohort',
            course_base_id: 'mock-course-base',
            course_base_name: 'Programación IV',
            professor_role: user.role,
            status: 'ACTIVE',
            start_date: '2026-03-01',
            end_date: '2026-12-15',
          },
        ],
        page: Number(req.query.page ?? 0),
        size: Number(req.query.size ?? 100),
        total_elements: 1,
        total_pages: 1,
      });
    }
    res.json({
      content: [
        {
          id: 'c-active',
          course_base_id: 'cb-1',
          course_base_name: 'Programación IV',
          role: 'STUDENT',
          status: 'ACTIVE',
          is_active: true,
        },
      ],
      total_elements: 1,
      total_pages: 1,
    });
  });

  app.get('/api/course/course-cohorts/:cohortId/membership', (req, res) => {
    const { cohortId } = req.params;
    const user = requireSession(req, res);
    if (!user) return;
    // The session that asks decides the membership: a professor opening the cohort needs to be a
    // teaching member, or every authoring screen inside it redirects away.
    const professor = user.role === 'PROFESSOR' || user.role === 'GESTOR';
    const role = professor ? 'PROFESSOR' : 'STUDENT';
    res.json({
      course_cohort_id: cohortId,
      cohort_id: cohortId,
      user_id: user.id,
      roles: [role],
      role,
      status: 'ACTIVE',
      is_active: true,
      can_read: true,
      can_write: true,
    });
  });

  app.get('/api/course/course-cohorts/:cohortId', (req, res) => {
    const { cohortId } = req.params;
    res.json({
      id: cohortId,
      course_base_id: 'course-base-p4',
      course_base_name: 'Programación IV',
      status: 'ACTIVE',
      start_date: '2026-03-01T00:00:00Z',
      end_date: '2026-11-30T00:00:00Z',
      is_active: true,
      short_description: 'Comisión 2K6 - 2026',
      ai_enabled: true,
    });
  });

  app.get('/api/course/course-cohorts/:cohortId/professors', (req, res) => {
    res.json({
      data: [
        {
          professor_id: 'u-docente',
          name: 'Prof. Carlos Sánchez',
          email: 'usuario3@example.com',
          role: 'teacher',
        },
      ],
      total: 1,
    });
  });

  app.get('/api/accounting/courses/:cohortId/accounts/me', (req, res) => {
    res.json({
      course_id: req.params.cohortId,
      lives: 3,
      max_lives: 3,
      coins: 0,
    });
  });

  app.get('/api/accounting/courses/:cohortId/accounts/me/items', (req, res) => {
    res.json({ items: [] });
  });

  app.get('/api/course/enrollments/me', (req, res) => {
    res.json([
      {
        cohort_id: 'c-active',
        status: 'ACTIVE',
      },
    ]);
  });

  // Teacher validate main post (HU-C4.3-T2)
  app.post('/api/community/posts/:postId/validation', (req, res) => {
    const post = posts.find(p => p.id === req.params.postId);
    if (post) post.is_teacher_validated = true;
    res.status(200).json({ ok: true });
  });

  // Teacher invalidate main post (HU-C4.3-T2)
  app.delete('/api/community/posts/:postId/validation', (req, res) => {
    const post = posts.find(p => p.id === req.params.postId);
    if (post) post.is_teacher_validated = false;
    res.status(200).json({ ok: true });
  });

  // Teacher validate answer (HU-C4.3-T2)
  app.post('/api/community/answers/:answerId/validation', (req, res) => {
    const answerId = req.params.answerId;
    for (const p of posts) {
      const ans = p.answers?.find(a => a.id === answerId);
      if (ans) {
        ans.is_teacher_validated = true;
        break;
      }
    }
    res.status(200).json({ ok: true });
  });

  // Teacher invalidate answer (HU-C4.3-T2)
  app.delete('/api/community/answers/:answerId/validation', (req, res) => {
    const answerId = req.params.answerId;
    for (const p of posts) {
      const ans = p.answers?.find(a => a.id === answerId);
      if (ans) {
        ans.is_teacher_validated = false;
        break;
      }
    }
    res.status(200).json({ ok: true });
  });
}
