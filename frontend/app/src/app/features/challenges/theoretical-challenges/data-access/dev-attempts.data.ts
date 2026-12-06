import { PresentationMode } from './content-catalog.models';
import { gradeLocalAttempt, localScore, type DevKey } from './local-attempt-grading';
import { RoadmapWorld } from './roadmap-world';
import { AttemptResult, StudentContent, StudentQuestion } from './student-attempt.models';
import {
  DEV_ATTEMPT_ID,
  DEV_ARCADE_ATTEMPT_ID,
  DEV_CASTLE_ATTEMPT_ID,
  DEV_CYBERPUNK_ATTEMPT_ID,
  DEV_CLIFFS_ATTEMPT_ID,
  DEV_CEMETERY_ATTEMPT_ID,
  DEV_SNOW_ATTEMPT_ID,
  DEV_LAVA_ATTEMPT_ID,
  DEV_SPACE_ATTEMPT_ID,
  DEV_PIRATE_ISLAND_ATTEMPT_ID,
  DEV_STRESS_ATTEMPTS,
  DEV_JAPAN_ATTEMPT_ID,
  DEV_JAPAN_LONG_ATTEMPT_ID,
  DEV_ZOMBIE_ATTEMPT_ID,
  DEV_PYRAMIDS_ATTEMPT_ID,
  DEV_DOORS_ATTEMPT_ID,
  DEV_BRIDGE_ATTEMPT_ID,
  DEV_ORDER_ATTEMPT_ID,
  DEV_MATCH_ATTEMPT_ID,
  DEV_MACHINES_ATTEMPT_ID,
  DEV_MACHINES_SPACE_ATTEMPT_ID,
  DEV_TYPES_ATTEMPT_ID,
  DEV_ARCADE_TYPES_ATTEMPT_ID,
  DEV_MANY_GAPS_ATTEMPT_ID,
} from './dev-attempts';

export type { DevKey };

/**
 * Test attempts that never call the backend (HU70 #3473, HU74 spike): they let
 * anyone play a whole quiz, submit it and see a grade with only `ng serve`.
 *
 * The answer key lives here, in the front, only because these quizzes are
 * fake. A real attempt never receives it: the backend grades.
 *
 * Never import this file statically: `dev-attempts.ts` loads it with `import()`,
 * and only in development mode, so the key stays out of the main bundle.
 */

/** A fake question with its key. */
interface DevQuestion {
  question: StudentQuestion;
  key: DevKey;
}

/** One fake quiz: its questions, and how it is shown. */
interface DevQuiz {
  questions: DevQuestion[];
  presentationMode: PresentationMode;
  /** The roadmap world the fake challenge is in, which gives the scene. */
  world?: RoadmapWorld;
}

/** The classic test attempt of HU70: two multiple choice questions, 50 points each. */
const CLASSIC_QUESTIONS: DevQuestion[] = [
  {
    question: {
      itemVersionId: 101,
      statement:
        '¿Cuáles de los siguientes son lenguajes con tipado estático? (Múltiples respuestas)',
      type: 'MULTIPLE_CHOICE',
      payload: { options: ['Java', 'TypeScript', 'Python', 'Go'], multipleAnswers: true },
      points: 50,
    },
    key: { kind: 'multiple', indexes: [0, 1, 3] },
  },
  {
    question: {
      itemVersionId: 102,
      statement: '¿Cuál es el protocolo de capa de transporte orientado a conexión? (Opción única)',
      type: 'MULTIPLE_CHOICE',
      payload: { options: ['UDP', 'TCP', 'ICMP'], multipleAnswers: false },
      points: 50,
    },
    key: { kind: 'single', index: 1 },
  },
];

/** Five basic programming questions, 20 points each: one of each kind of input. */
const FOREST_QUESTIONS: DevQuestion[] = [
  {
    question: {
      itemVersionId: 101,
      statement: '¿Qué estructura de datos saca primero el último elemento que entró (LIFO)?',
      type: 'MULTIPLE_CHOICE',
      payload: { options: ['Cola', 'Pila', 'Lista enlazada', 'Árbol binario'] },
      points: 20,
    },
    key: { kind: 'single', index: 1 },
  },
  {
    question: {
      itemVersionId: 102,
      statement: 'En Java, una vez creado, un String no se puede modificar.',
      type: 'TRUE_FALSE',
      payload: {},
      points: 20,
    },
    key: { kind: 'value', value: true },
  },
  {
    question: {
      itemVersionId: 103,
      statement: 'Ordená estas complejidades de la más rápida a la más lenta.',
      type: 'ORDERING',
      payload: { items: ['O(n²)', 'O(1)', 'O(n)', 'O(log n)'] },
      points: 20,
    },
    key: { kind: 'order', order: ['O(1)', 'O(log n)', 'O(n)', 'O(n²)'] },
  },
  {
    question: {
      itemVersionId: 104,
      statement: 'Completá con el código de estado HTTP que corresponde.',
      type: 'MISSING_WORD',
      payload: {
        text: 'Si el recurso no existe se responde ___, y si el servidor falla se responde ___.',
        gaps: [{ options: ['200', '404', '301'] }, { options: ['500', '201', '302'] }],
      },
      points: 20,
    },
    key: { kind: 'gaps', indexes: [1, 0] },
  },
  {
    question: {
      itemVersionId: 105,
      statement: '¿Cuántos bits tiene un byte?',
      type: 'NUMERIC',
      payload: {},
      points: 20,
    },
    key: { kind: 'value', value: 8 },
  },
];

/** Five questions on databases and networks, 20 points each. */
const CASTLE_QUESTIONS: DevQuestion[] = [
  {
    question: {
      itemVersionId: 201,
      statement: '¿Cuáles de estos métodos HTTP son idempotentes? (Puede haber más de una)',
      type: 'MULTIPLE_CHOICE',
      payload: { options: ['GET', 'POST', 'PUT', 'DELETE'], multipleAnswers: true },
      points: 20,
    },
    key: { kind: 'multiple', indexes: [0, 2, 3] },
  },
  {
    question: {
      itemVersionId: 202,
      statement: 'Uní cada cláusula de SQL con lo que hace.',
      type: 'MATCHING',
      payload: {
        left: ['WHERE', 'GROUP BY', 'ORDER BY'],
        right: ['Ordena el resultado', 'Filtra filas', 'Agrupa filas'],
      },
      points: 20,
    },
    key: {
      kind: 'pairs',
      pairs: {
        WHERE: 'Filtra filas',
        'GROUP BY': 'Agrupa filas',
        'ORDER BY': 'Ordena el resultado',
      },
    },
  },
  {
    question: {
      itemVersionId: 203,
      statement: '¿Con qué sigla se conoce al lenguaje de consultas estructurado?',
      type: 'SHORT_ANSWER',
      payload: {},
      points: 20,
    },
    key: { kind: 'text', answers: ['sql'] },
  },
  {
    question: {
      itemVersionId: 204,
      statement: '¿Cuál es el puerto por defecto de HTTPS?',
      type: 'MULTIPLE_CHOICE',
      payload: { options: ['80', '443', '8080', '21'] },
      points: 20,
    },
    key: { kind: 'single', index: 1 },
  },
  {
    question: {
      itemVersionId: 205,
      statement: 'Una clave foránea puede quedar en NULL si la columna lo permite.',
      type: 'TRUE_FALSE',
      payload: {},
      points: 20,
    },
    key: { kind: 'value', value: true },
  },
];

/** Five questions on Git and web security, 20 points each. */
const CYBERPUNK_QUESTIONS: DevQuestion[] = [
  {
    question: {
      itemVersionId: 301,
      statement: '¿Qué comando de Git crea una rama nueva y se cambia a ella?',
      type: 'MULTIPLE_CHOICE',
      payload: {
        options: ['git branch nueva', 'git switch -c nueva', 'git merge nueva', 'git init nueva'],
      },
      points: 20,
    },
    key: { kind: 'single', index: 1 },
  },
  {
    question: {
      itemVersionId: 302,
      statement: 'Guardar las contraseñas con SHA-256, sin sal, es una práctica segura.',
      type: 'TRUE_FALSE',
      payload: {},
      points: 20,
    },
    key: { kind: 'value', value: false },
  },
  {
    question: {
      itemVersionId: 303,
      statement: 'Ordená los pasos para publicar un cambio con Git.',
      type: 'ORDERING',
      payload: { items: ['git push', 'git add', 'git commit', 'Editar el archivo'] },
      points: 20,
    },
    key: { kind: 'order', order: ['Editar el archivo', 'git add', 'git commit', 'git push'] },
  },
  {
    question: {
      itemVersionId: 304,
      statement: 'Uní cada sigla con lo que es.',
      type: 'MATCHING',
      payload: {
        left: ['JWT', 'CORS', 'CSRF'],
        right: [
          'Falsificación de peticiones entre sitios',
          'Token firmado de autenticación',
          'Política de orígenes cruzados',
        ],
      },
      points: 20,
    },
    key: {
      kind: 'pairs',
      pairs: {
        JWT: 'Token firmado de autenticación',
        CORS: 'Política de orígenes cruzados',
        CSRF: 'Falsificación de peticiones entre sitios',
      },
    },
  },
  {
    question: {
      itemVersionId: 305,
      statement: '¿En qué puerto escucha SSH por defecto?',
      type: 'NUMERIC',
      payload: {},
      points: 20,
    },
    key: { kind: 'value', value: 22 },
  },
];

/** Five questions on Java and object orientation, 20 points each. */
const CLIFFS_QUESTIONS: DevQuestion[] = [
  {
    question: {
      itemVersionId: 401,
      statement: '¿Qué palabra clave usa una clase de Java para heredar de otra?',
      type: 'MULTIPLE_CHOICE',
      payload: { options: ['implements', 'extends', 'inherits', 'super'] },
      points: 20,
    },
    key: { kind: 'single', index: 1 },
  },
  {
    question: {
      itemVersionId: 402,
      statement: 'En Java, una clase puede heredar de varias clases a la vez.',
      type: 'TRUE_FALSE',
      payload: {},
      points: 20,
    },
    key: { kind: 'value', value: false },
  },
  {
    question: {
      itemVersionId: 403,
      statement: 'Uní cada pilar de la programación orientada a objetos con su idea.',
      type: 'MATCHING',
      payload: {
        left: ['Encapsulamiento', 'Herencia', 'Polimorfismo'],
        right: [
          'Un mismo mensaje, distintas respuestas',
          'Ocultar el estado detrás de métodos',
          'Reusar y especializar una clase',
        ],
      },
      points: 20,
    },
    key: {
      kind: 'pairs',
      pairs: {
        Encapsulamiento: 'Ocultar el estado detrás de métodos',
        Herencia: 'Reusar y especializar una clase',
        Polimorfismo: 'Un mismo mensaje, distintas respuestas',
      },
    },
  },
  {
    question: {
      itemVersionId: 404,
      statement: 'Completá la firma del método de entrada de un programa de Java.',
      type: 'MISSING_WORD',
      payload: {
        text: 'public ___ void main(String[] args), y su tipo de retorno es ___.',
        gaps: [
          { options: ['final', 'static', 'abstract'] },
          { options: ['int', 'String', 'void'] },
        ],
      },
      points: 20,
    },
    key: { kind: 'gaps', indexes: [1, 2] },
  },
  {
    question: {
      itemVersionId: 405,
      statement: '¿Cuántos bytes ocupa un int en Java?',
      type: 'NUMERIC',
      payload: {},
      points: 20,
    },
    key: { kind: 'value', value: 4 },
  },
];

/** A second missing word for the bridge attempt, on Java. */
const JAVA_MISSING_WORD: DevQuestion = {
  question: {
    itemVersionId: 501,
    statement: 'Completá sobre clases e interfaces de Java.',
    type: 'MISSING_WORD',
    payload: {
      text: 'Una clase ___ no se puede instanciar, y una interfaz se implementa con ___.',
      gaps: [
        { options: ['final', 'abstracta', 'estática'] },
        { options: ['extends', 'implements'] },
      ],
    },
    points: 20,
  },
  key: { kind: 'gaps', indexes: [1, 1] },
};

/**
 * Picks test questions of the other quizzes by their version.
 * @param ids the question versions, in order
 * @returns the questions with their keys
 */
const pickQuestions = (ids: readonly number[]): DevQuestion[] => {
  const all = [
    ...FOREST_QUESTIONS,
    ...CASTLE_QUESTIONS,
    ...CYBERPUNK_QUESTIONS,
    ...CLIFFS_QUESTIONS,
    JAVA_MISSING_WORD,
  ];
  return ids.map(id => {
    const found = all.find(({ question }) => question.itemVersionId === id);
    if (!found) {
      throw new Error(`No test question ${id}`);
    }
    return found;
  });
};

/**
 * Mostly true or false and single answer questions, which become doors, and one
 * short answer that keeps its dialog, to see both side by side. 20 points each.
 */
const DOORS_QUESTIONS = pickQuestions([401, 302, 204, 203, 205]);

/** Two missing words, which become bridges, between doors. 20 points each. */
const BRIDGE_QUESTIONS = pickQuestions([104, 402, 501, 401, 205]);

/** Two orderings, which become scrolls to collect, between a bridge and doors. 20 points each. */
const ORDER_QUESTIONS = pickQuestions([303, 302, 103, 104, 301]);

/** Two matchings, which become crates to carry to pedestals, between doors. 20 points each. */
const MATCH_QUESTIONS = pickQuestions([202, 204, 304, 205, 401]);

/**
 * One question of each walking mechanic, in the order the walkway shows them:
 * doors, a bridge, scrolls, crates to pedestals, and doors again. 20 points each.
 */
const PIRATE_QUESTIONS = pickQuestions([401, 104, 303, 202, 102]);

/**
 * The questions of the machines: a number on a calculator, a text on a typewriter, an
 * open answer written on a lectern (a professor grades it, so the whole quiz stays pending
 * of manual correction), and a true or false door. 25 points each.
 */
const MACHINE_QUESTIONS: DevQuestion[] = [
  {
    question: {
      itemVersionId: 701,
      statement: '¿Cuánto es 25 por 0,5?',
      type: 'NUMERIC',
      payload: {},
      points: 25,
    },
    key: { kind: 'value', value: 12.5 },
  },
  {
    question: {
      itemVersionId: 702,
      statement: '¿Cuál es la complejidad de buscar un elemento en una lista sin ordenar?',
      type: 'SHORT_ANSWER',
      payload: {},
      points: 25,
    },
    key: { kind: 'text', answers: ['o(n)'] },
  },
  {
    question: {
      itemVersionId: 703,
      statement: 'Explicá con tus palabras para qué sirve una clase abstracta.',
      type: 'OPEN_ANSWER',
      payload: {},
      points: 25,
    },
    key: { kind: 'text', answers: [] },
  },
  {
    question: {
      itemVersionId: 704,
      statement: 'En Java, una clase abstracta puede tener métodos concretos.',
      type: 'TRUE_FALSE',
      payload: {},
      points: 25,
    },
    key: { kind: 'value', value: true },
  },
];

/**
 * One calculated question of each kind (HU38) and two CLOZE questions (HU40), 100 points
 * in all, each CLOZE split in two blanks of 10 points. The values are
 * already drawn and the statement already has them, as the service sends them to
 * a student; the key is the result the formula gives for those values.
 */
const TYPES_QUESTIONS: DevQuestion[] = [
  {
    question: {
      itemVersionId: 801,
      statement: 'Un rectángulo tiene base 7 y altura 3. ¿Cuál es su área?',
      type: 'CALCULATED',
      payload: { values: { b: 7, h: 3 } },
      points: 20,
    },
    // b * h, with a tolerance of 0.5.
    key: { kind: 'near', value: 21, tolerance: 0.5 },
  },
  {
    question: {
      itemVersionId: 802,
      statement: 'Si x vale 4, ¿cuánto vale 3 * x + 2?',
      type: 'CALCULATED_SIMPLE',
      payload: { values: { x: 4 } },
      points: 20,
    },
    // 3 * x + 2, with a tolerance of 0.01.
    key: { kind: 'near', value: 14, tolerance: 0.01 },
  },
  {
    question: {
      itemVersionId: 803,
      statement: '¿Cuál es el doble de 7?',
      type: 'CALCULATED_MULTIPLE_CHOICE',
      payload: { values: { b: 7 }, options: [9, 12, 14, 16] },
      points: 20,
    },
    // b * 2 is the option at index 2; the rest are the distractors.
    key: { kind: 'single', index: 2 },
  },
  {
    question: {
      itemVersionId: 804,
      statement: 'Completá los espacios sobre Java.',
      type: 'CLOZE',
      payload: {
        text: 'Java corre sobre la ___ y lo creó ___.',
        blanks: [
          { type: 'MULTIPLE_CHOICE', payload: { options: ['JVM', 'CLR', 'V8'] } },
          { type: 'SHORT_ANSWER', payload: {} },
        ],
      },
      points: 20,
    },
    // The JVM is the option at index 0; the author is compared without case or edge spaces.
    key: {
      kind: 'cloze',
      blanks: [
        { key: { kind: 'single', index: 0 }, points: 10 },
        { key: { kind: 'text', answers: ['james gosling'] }, points: 10 },
      ],
    },
  },
  {
    question: {
      itemVersionId: 805,
      statement: 'Verdadero o falso, y un año, sobre Java.',
      type: 'CLOZE',
      payload: {
        text: 'Java se compila a bytecode antes de ejecutarse. ¿Es un lenguaje compilado? ___. Su primera versión pública salió en ___.',
        blanks: [
          { type: 'TRUE_FALSE', payload: {} },
          { type: 'NUMERIC', payload: {} },
        ],
      },
      points: 20,
    },
    // True, and 1995 with no tolerance.
    key: {
      kind: 'cloze',
      blanks: [
        { key: { kind: 'value', value: true }, points: 10 },
        { key: { kind: 'near', value: 1995, tolerance: 0 }, points: 10 },
      ],
    },
  },
];

/**
 * A missing word of seven gaps (a bridge of seven holes), a CLOZE of seven blanks with the four
 * subtypes and an open answer a professor grades (the attempt ends under review): few
 * questions, to walk it again quickly. 30, 30 and 40 points; the CLOZE shares its points
 * among the blanks.
 */
const MANY_GAPS_QUESTIONS: DevQuestion[] = [
  {
    question: {
      itemVersionId: 901,
      statement: 'Completá el recorrido de una petición HTTP.',
      type: 'MISSING_WORD',
      payload: {
        text: 'El cliente ___ una petición, el servidor la ___, consulta la ___, arma la ___, responde con un ___ de estado, el cliente lo ___ y cierra la ___.',
        gaps: [
          { options: ['envía', 'recibe'] },
          { options: ['procesa', 'ignora', 'duplica'] },
          { options: ['base de datos', 'impresora'] },
          { options: ['respuesta', 'pregunta'] },
          { options: ['código', 'color', 'sonido'] },
          { options: ['interpreta', 'borra'] },
          { options: ['conexión', 'ventana'] },
        ],
      },
      points: 30,
    },
    key: { kind: 'gaps', indexes: [0, 0, 0, 0, 0, 0, 0] },
  },
  {
    question: {
      itemVersionId: 902,
      statement: 'Completá los espacios sobre Java.',
      type: 'CLOZE',
      payload: {
        text: 'Java corre sobre la ___; es un lenguaje compilado: ___; un int ocupa ___ bytes; lo creó ___; su extensión de código es ___; el método de entrada se llama ___ y su primera versión salió en ___.',
        blanks: [
          { type: 'MULTIPLE_CHOICE', payload: { options: ['JVM', 'CLR', 'V8'] } },
          { type: 'TRUE_FALSE', payload: {} },
          { type: 'NUMERIC', payload: {} },
          { type: 'SHORT_ANSWER', payload: {} },
          { type: 'SHORT_ANSWER', payload: {} },
          { type: 'SHORT_ANSWER', payload: {} },
          { type: 'NUMERIC', payload: {} },
        ],
      },
      points: 30,
    },
    key: {
      kind: 'cloze',
      blanks: [
        { key: { kind: 'single', index: 0 }, points: 4 },
        { key: { kind: 'value', value: true }, points: 4 },
        { key: { kind: 'near', value: 4, tolerance: 0 }, points: 4 },
        { key: { kind: 'text', answers: ['james gosling'] }, points: 4 },
        { key: { kind: 'text', answers: ['.java', 'java'] }, points: 3 },
        { key: { kind: 'text', answers: ['main'] }, points: 3 },
        { key: { kind: 'near', value: 1995, tolerance: 0 }, points: 3 },
      ],
    },
  },
  {
    question: {
      itemVersionId: 903,
      statement: 'Explicá con tus palabras para qué sirve una clase abstracta.',
      type: 'OPEN_ANSWER',
      payload: {},
      points: 40,
    },
    key: { kind: 'text', answers: [] },
  },
];

/** Deliberately verbose development fixture for variable-height content. */
const JAPAN_LONG_QUESTIONS: DevQuestion[] = [
  {
    question: {
      itemVersionId: 9402,
      statement:
        'Ejemplo de desarrollo para probar la lectura de una pregunta extensa. En un formulario de suscripci\u00f3n a un bolet\u00edn se utiliza el siguiente componente de ejemplo. El c\u00f3digo conserva sus l\u00edneas completas y su indentaci\u00f3n; las l\u00edneas que no entran deben poder recorrerse horizontalmente dentro del bloque.\n\n```typescript\ninterface Subscription {\n  email: string;\n  confirmed: boolean;\n}\n\nexport class NewsletterExample {\n  readonly subscriptions: Subscription[] = [];\n\n  add(email: string): void {\n    const normalized = email.trim().toLowerCase();\n    const existing = this.subscriptions.find(subscription => subscription.email === normalized);\n    if (existing) return;\n    this.subscriptions.push({ email: normalized, confirmed: false });\n  }\n\n  confirm(email: string): void {\n    const entry = this.subscriptions.find(subscription => subscription.email === email);\n    if (entry) entry.confirmed = true;\n  }\n}\n```\n\nPara esta prueba de interfaz, seleccion\u00e1 la primera y la \u00faltima opci\u00f3n. Las seis alternativas tienen varias l\u00edneas para comprobar que se puede leer todo el contenido, seleccionar m\u00e1s de una respuesta y volver a revisar las selecciones antes de entregar. No es una transcripci\u00f3n ni una resoluci\u00f3n de la pregunta de las fotos.',
      type: 'MULTIPLE_CHOICE',
      payload: {
        multipleAnswers: true,
        options: [
          'Primera respuesta de prueba: esta alternativa es deliberadamente extensa para comprobar que el texto se distribuye en varias l\u00edneas, que la casilla conserva su posici\u00f3n y que se puede seleccionar toda la opci\u00f3n sin perder la lectura del enunciado.',
          'Segunda respuesta de prueba: el usuario debe poder desplazarse hasta el final de la explicaci\u00f3n sin que el contenido se recorte, sin que las opciones se encimen y sin que cambie el tama\u00f1o de la tipograf\u00eda para compensar la extensi\u00f3n del texto.',
          'Tercera respuesta de prueba: una l\u00ednea larga del bloque de programaci\u00f3n puede necesitar desplazamiento horizontal, pero ese desplazamiento debe pertenecer al c\u00f3digo y no ensanchar toda la tarjeta ni desplazar los botones del panel.',
          'Cuarta respuesta de prueba: al desplazarse verticalmente por el cuerpo de la pregunta, el t\u00edtulo y las acciones deben seguir disponibles en sus lugares, conservando la posibilidad de volver al inicio para releer el ejemplo completo.',
          'Quinta respuesta de prueba: esta alternativa comprueba que las opciones con diferentes longitudes puedan crecer de forma natural y mantener una separaci\u00f3n legible entre ellas, incluso cuando la pregunta tiene varios p\u00e1rrafos antes de las respuestas.',
          '\u00daltima respuesta de prueba: seleccion\u00e1 tambi\u00e9n esta opci\u00f3n para comprobar que se conserva la primera selecci\u00f3n al recorrer el cuerpo hasta el final y que ambas se mantienen al volver hacia arriba antes de utilizar el bot\u00f3n Entregar.',
        ],
      },
      points: 50,
    },
    key: {
      kind: 'multiple',
      indexes: [0, 5],
    },
  },
  {
    question: {
      itemVersionId: 9401,
      statement: [
        'Un equipo desarrolla una plataforma de turnos con una API REST en Java. Cada turno pertenece a un paciente y a un profesional, mientras que ambos pueden tener muchos turnos a lo largo del tiempo. La plataforma debe consultar disponibilidad, impedir reservas simultaneas sobre un mismo horario y mantener un historial de cancelaciones.',
        'La reserva comienza al recibir una solicitud HTTP. Antes de persistirla se verifica que el profesional este habilitado, que el horario siga disponible y que el paciente no tenga otra reserva incompatible. Dos solicitudes pueden llegar al mismo tiempo desde dispositivos distintos; por eso, una validacion realizada solamente en el navegador no alcanza para garantizar consistencia.',
        'Ademas, el sistema debe enviar una notificacion cuando la reserva queda confirmada. Esa notificacion puede fallar temporalmente, pero ese fallo no debe borrar un turno ya confirmado ni provocar una segunda reserva cuando el cliente reintenta la solicitud. El equipo quiere separar las reglas del dominio de los detalles de transporte y persistencia.',
        'Considerando la cardinalidad de las relaciones, el limite transaccional y la concurrencia, selecciona la alternativa que mejor conserva la integridad de los datos y permite evolucionar el sistema sin duplicar las reglas en cada controlador.',
      ].join('\n\n'),
      type: 'MULTIPLE_CHOICE',
      payload: {
        options: [
          'Modelar Turno como una entidad independiente con referencias a Paciente y Profesional. Coordinar la reserva desde un servicio de aplicacion, proteger la disponibilidad en la base de datos y publicar la notificacion de forma recuperable despues de confirmar la transaccion. Tratar los reintentos con una estrategia de idempotencia.',
          'Guardar todos los turnos como arrays duplicados dentro de Paciente y Profesional. Actualizar cada array desde un controlador diferente y confiar en que el navegador deshabilite el boton mientras espera, ya que asi ninguna otra solicitud puede reservar el mismo horario.',
          'Enviar primero la notificacion y crear despues el turno, sin una transaccion que proteja la disponibilidad. Si el cliente no recibe respuesta, repetir todas las operaciones desde el principio, aunque la solicitud anterior haya alcanzado a persistir una reserva.',
          'Representar pacientes, profesionales y turnos en una sola fila con columnas repetidas para cada horario. Permitir que cada endpoint interprete por su cuenta las reglas de compatibilidad y resolver los conflictos eliminando la reserva anterior cuando llegue una nueva.',
        ],
      },
      points: 50,
    },
    key: { kind: 'single', index: 0 },
  },
];

/** Synthetic layout copy: intentionally verbose, not an academic assessment. */
const STRESS_PARAGRAPH =
  'Caso sintetico de interfaz: revisa cada parrafo completo antes de responder. La pregunta debe poder leerse sin reducir el texto, sin perder palabras contra los adornos y sin desplazar las acciones fuera del panel. Esta explicacion representa un contexto extenso con requisitos, restricciones y excepciones que necesitan conservar su separacion visual. Comprueba que puedes volver al inicio, recorrer todas las opciones y mantener tus selecciones despues de desplazarte. ';

const stressLabel = (label: string): string => `${label} — ${STRESS_PARAGRAPH.repeat(2)}`;

/** Enlarge display text while preserving discriminators, numbers and blank markers. */
const stressPayload = (payload: unknown): unknown => {
  if (Array.isArray(payload)) return payload.map(stressPayload);
  if (!payload || typeof payload !== 'object') return payload;
  return Object.fromEntries(
    Object.entries(payload).map(([name, value]) => {
      if (['options', 'items', 'left', 'right'].includes(name) && Array.isArray(value)) {
        return [
          name,
          value.map((option: unknown): unknown =>
            typeof option === 'string' ? stressLabel(option) : option,
          ),
        ];
      }
      if (['text', 'instructions'].includes(name) && typeof value === 'string') {
        return [name, `${STRESS_PARAGRAPH}\n\n${value}\n\n${STRESS_PARAGRAPH}`];
      }
      return [name, stressPayload(value)];
    }),
  );
};

/** Labels are also identities for ordering and matching; keep their keys aligned. */
const stressKey = (key: DevKey): DevKey => {
  if (key.kind === 'order') return { ...key, order: key.order.map(stressLabel) };
  if (key.kind === 'pairs') {
    return {
      ...key,
      pairs: Object.fromEntries(
        Object.entries(key.pairs).map(([left, right]) => [stressLabel(left), stressLabel(right)]),
      ),
    };
  }
  if (key.kind === 'cloze') {
    return { ...key, blanks: key.blanks.map(blank => ({ ...blank, key: stressKey(blank.key) })) };
  }
  return key;
};

/** Two compact controls, both choice modes, then every other supported type. */
const PIRATE_STRESS_CASES: DevQuestion[] = [
  ...PIRATE_QUESTIONS.slice(0, 2),
  ...[
    {
      ...JAPAN_LONG_QUESTIONS[0],
      question: {
        ...JAPAN_LONG_QUESTIONS[0].question,
        payload: {
          multipleAnswers: true,
          options: Array.from({ length: 6 }, (_, index) =>
            [
              `Alternative ${index + 1}: preserve this code and its indentation.`,
              '```typescript',
              `const selectedAlternative = ${index + 1};`,
              'const matchingSubscriptions = subscriptions.filter(subscription => subscription.confirmed && subscription.email.endsWith("@example.edu"));',
              'for (const subscription of matchingSubscriptions) {',
              '  notifySubscriber(subscription.email, selectedAlternative);',
              '}',
              '```',
            ].join('\n'),
          ),
        },
      },
    },
    FOREST_QUESTIONS[0],
    ...MACHINE_QUESTIONS,
    ...FOREST_QUESTIONS.filter(({ question }) =>
      ['ORDERING', 'MISSING_WORD'].includes(question.type),
    ),
    CASTLE_QUESTIONS[1],
    {
      ...CASTLE_QUESTIONS[1],
      question: { ...CASTLE_QUESTIONS[1].question, type: 'RANDOM_MATCHING' },
    },
    ...TYPES_QUESTIONS.slice(0, 3),
    MANY_GAPS_QUESTIONS[1],
  ].map(({ question, key }, index) => ({
    question: {
      ...question,
      itemVersionId: 9600 + index,
      statement: `[Layout stress ${question.type}]\n\n${STRESS_PARAGRAPH.repeat(4)}\n\n${question.statement}\n\n${STRESS_PARAGRAPH}`,
      payload: stressPayload(question.payload),
    },
    key: stressKey(key),
  })),
];

const PIRATE_STRESS_QUESTIONS: DevQuestion[] = PIRATE_STRESS_CASES.map((entry, index, entries) => {
  const points = Math.floor(100 / entries.length);
  return {
    ...entry,
    question: {
      ...entry.question,
      points: index === entries.length - 1 ? 100 - points * (entries.length - 1) : points,
    },
  };
});

const DEV_QUIZZES: Readonly<Record<string, DevQuiz>> = {
  ...Object.fromEntries(
    DEV_STRESS_ATTEMPTS.map(({ id, world }) => [
      id,
      { questions: PIRATE_STRESS_QUESTIONS, presentationMode: 'ARCADE', world } satisfies DevQuiz,
    ]),
  ),
  [DEV_ATTEMPT_ID]: { questions: CLASSIC_QUESTIONS, presentationMode: 'CLASSIC' },
  [DEV_TYPES_ATTEMPT_ID]: { questions: TYPES_QUESTIONS, presentationMode: 'CLASSIC' },
  [DEV_ARCADE_ATTEMPT_ID]: {
    questions: FOREST_QUESTIONS,
    presentationMode: 'ARCADE',
    world: 'MEADOW',
  },
  [DEV_CASTLE_ATTEMPT_ID]: {
    questions: CASTLE_QUESTIONS,
    presentationMode: 'ARCADE',
    world: 'MEADOW',
  },
  [DEV_CEMETERY_ATTEMPT_ID]: {
    questions: CASTLE_QUESTIONS,
    presentationMode: 'ARCADE',
    world: 'CEMETERY',
  },
  [DEV_SNOW_ATTEMPT_ID]: {
    questions: FOREST_QUESTIONS,
    presentationMode: 'ARCADE',
    world: 'SNOW',
  },
  [DEV_LAVA_ATTEMPT_ID]: {
    questions: CLIFFS_QUESTIONS,
    presentationMode: 'ARCADE',
    world: 'LAVA',
  },
  [DEV_SPACE_ATTEMPT_ID]: {
    questions: FOREST_QUESTIONS,
    presentationMode: 'ARCADE',
    world: 'SPACE',
  },
  [DEV_PIRATE_ISLAND_ATTEMPT_ID]: {
    questions: PIRATE_QUESTIONS,
    presentationMode: 'ARCADE',
    world: 'PIRATE_ISLAND',
  },
  [DEV_JAPAN_LONG_ATTEMPT_ID]: {
    questions: JAPAN_LONG_QUESTIONS,
    presentationMode: 'ARCADE',
    world: 'JAPAN',
  },
  [DEV_JAPAN_ATTEMPT_ID]: {
    questions: CLIFFS_QUESTIONS,
    presentationMode: 'ARCADE',
    world: 'JAPAN',
  },
  [DEV_ZOMBIE_ATTEMPT_ID]: {
    questions: CYBERPUNK_QUESTIONS,
    presentationMode: 'ARCADE',
    world: 'ZOMBIE',
  },
  [DEV_PYRAMIDS_ATTEMPT_ID]: {
    questions: FOREST_QUESTIONS,
    presentationMode: 'ARCADE',
    world: 'DESERT',
  },
  [DEV_CYBERPUNK_ATTEMPT_ID]: {
    questions: CYBERPUNK_QUESTIONS,
    presentationMode: 'ARCADE',
    world: 'CYBERPUNK',
  },
  [DEV_CLIFFS_ATTEMPT_ID]: {
    questions: CLIFFS_QUESTIONS,
    presentationMode: 'ARCADE',
    world: 'MEADOW',
  },
  [DEV_DOORS_ATTEMPT_ID]: {
    questions: DOORS_QUESTIONS,
    presentationMode: 'ARCADE',
    world: 'MEADOW',
  },
  [DEV_MATCH_ATTEMPT_ID]: {
    questions: MATCH_QUESTIONS,
    presentationMode: 'ARCADE',
    world: 'JAPAN',
  },
  [DEV_ORDER_ATTEMPT_ID]: {
    questions: ORDER_QUESTIONS,
    presentationMode: 'ARCADE',
    world: 'CYBERPUNK',
  },
  [DEV_BRIDGE_ATTEMPT_ID]: {
    questions: BRIDGE_QUESTIONS,
    presentationMode: 'ARCADE',
    world: 'MEADOW',
  },
  [DEV_MACHINES_ATTEMPT_ID]: {
    questions: MACHINE_QUESTIONS,
    presentationMode: 'ARCADE',
    world: 'DESERT',
  },
  [DEV_MACHINES_SPACE_ATTEMPT_ID]: {
    questions: MACHINE_QUESTIONS,
    presentationMode: 'ARCADE',
    world: 'SPACE',
  },
  [DEV_ARCADE_TYPES_ATTEMPT_ID]: {
    questions: [...TYPES_QUESTIONS],
    presentationMode: 'ARCADE',
  },
  [DEV_MANY_GAPS_ATTEMPT_ID]: {
    questions: MANY_GAPS_QUESTIONS,
    presentationMode: 'ARCADE',
    world: 'MEADOW',
  },
};

/**
 * The ids this module has a quiz for; `dev-attempts.ts` keeps its own list of the ids
 * the route may carry, and a spec checks that both lists say the same.
 */
export const DEV_QUIZ_IDS: readonly string[] = Object.keys(DEV_QUIZZES);

/**
 * The questions of a test attempt, as the backend would send them: without the key.
 * @param attemptId one of the test attempts
 * @returns the content to solve, with no draft
 */
export const devContent = (attemptId: string, now: Date = new Date()): StudentContent => {
  const quiz = DEV_QUIZZES[attemptId];
  return {
    contentId: 'dev-content',
    questions: quiz.questions.map(({ question }) => question),
    draft: null,
    presentationMode: quiz.presentationMode,
    // Visual QA must remain editable while inspecting all sixteen long-content cases.
    closesAt: DEV_STRESS_ATTEMPTS.some(attempt => attempt.id === attemptId)
      ? null
      : devDeadline(attemptId, now),
    serverTime: now.toISOString(),
  };
};

/** How long a test attempt lasts, so the timer can be seen counting. */
export const DEV_TIME_LIMIT_MS = 15 * 60_000;

/** The session key where the deadline of one test attempt is kept. */
const devDeadlineKey = (attemptId: string): string => `tc.dev-deadline.${attemptId}`;

/**
 * The deadline of a test attempt: 15 minutes from the first time it opens in this tab. It is
 * kept in the session, as the backend keeps a real one, so a reload does not start it over.
 * Without storage it starts over on each load.
 * @param attemptId one of the test attempts
 * @param now       when it opens
 * @returns the deadline, ISO-8601 UTC
 */
const devDeadline = (attemptId: string, now: Date): string => {
  const fresh = new Date(now.getTime() + DEV_TIME_LIMIT_MS).toISOString();
  try {
    const kept = sessionStorage.getItem(devDeadlineKey(attemptId));
    if (kept && Date.parse(kept) > now.getTime()) {
      return kept;
    }
    sessionStorage.setItem(devDeadlineKey(attemptId), fresh);
  } catch {
    // Without storage the deadline restarts on every load.
  }
  return fresh;
};

/**
 * Forgets the deadline of a test attempt, so "Empezar de nuevo" gets a whole time limit again.
 * @param attemptId one of the test attempts
 */
export const resetDevDeadline = (attemptId: string): void => {
  try {
    sessionStorage.removeItem(devDeadlineKey(attemptId));
  } catch {
    // Without storage there is nothing saved.
  }
};

/**
 * The roadmap world of a test attempt, which roadmap would tell for a real one.
 * @param attemptId one of the test attempts
 * @returns its world, or null for the default one
 */
export const devWorld = (attemptId: string): RoadmapWorld | null =>
  DEV_QUIZZES[attemptId]?.world ?? null;

/**
 * The open state of a test attempt, before submitting.
 * @param attemptId one of the test attempts
 * @returns an open attempt without a grade
 */
export const devOpenResult = (attemptId: string): AttemptResult => ({
  attemptId,
  status: 'OPEN',
  submitted: false,
  grade: null,
  correction: 'IMMEDIATE',
  submittedAt: null,
  items: [],
  manuallyAdjusted: false,
});

/** The share of a question the student got right, from 0 to 1 (see {@link localScore}). */
export const devScore = localScore;

/**
 * Grades a test attempt the way the backend would (see {@link gradeLocalAttempt}).
 * @param attemptId one of the test attempts
 * @param answers   the student's answers, by question version
 * @param now       when it was submitted
 * @returns the graded or pending attempt, with the points of each question and the grade over 100
 */
export const gradeDevAttempt = (
  attemptId: string,
  answers: Readonly<Record<number, unknown>>,
  now: Date = new Date(),
): AttemptResult => gradeLocalAttempt(attemptId, DEV_QUIZZES[attemptId].questions, answers, now);
