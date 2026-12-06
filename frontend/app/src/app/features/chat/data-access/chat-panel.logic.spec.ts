import { describe, expect, it } from 'vitest';

import type {
  ChatUnreadBreakdown,
  ChatUnreadChannel,
  Conversation,
  ConversationOffer,
  CourseChannel,
  DirectoryPerson,
} from './chat.models';
import {
  byRecentMessage,
  courseTag,
  courseUnread,
  friendGroupRows,
  groupRows,
  individualRows,
  listPanelPeople,
  otherCoursesUnread,
  searchPeople,
  tabUnread,
  unreadByChannel,
} from './chat-panel.logic';
import type {
  IndividualRowsArgs,
  PanelCourse,
  PanelRow,
  SearchPeopleArgs,
} from './chat-panel.logic';
import type { RosterPerson } from './course-people.logic';

const ARCHIVE = {
  archiveEffect: 'NONE',
  aiInteractionsPreserved: false,
  pendingModerationKept: false,
} as const;

function direct(
  id: string,
  courseId: string | null,
  memberIds: readonly string[],
  kind: Conversation['kind'] = 'STUDENT_PAIR',
  muted = false,
): Conversation {
  return {
    id,
    kind,
    courseId,
    access: 'OPEN',
    canWrite: true,
    archive: ARCHIVE,
    memberIds,
    muted,
  };
}

function breakdown(channels: readonly ChatUnreadChannel[]): ChatUnreadBreakdown {
  return { total: channels.reduce((total, channel) => total + channel.count, 0), channels };
}

function channel(id: string, courseId: string, memberCount: number): CourseChannel {
  return {
    id,
    courseId,
    type: 'COURSE_GROUP',
    status: 'ACTIVE',
    members: Array.from({ length: memberCount }, (_, index) => ({
      userId: `member-${index}`,
      role: 'STUDENT',
    })),
  };
}

function individualArgs(
  conversations: readonly Conversation[],
  names: ReadonlyMap<string, string>,
  unread: ReadonlyMap<string, number>,
  roles: ReadonlyMap<string, string> = new Map(),
  muted: ReadonlyMap<string, boolean> = new Map(),
): IndividualRowsArgs {
  return {
    courseId: 'c-1',
    selfId: 'me',
    conversations,
    unread,
    muted,
    nameOf: userId => names.get(userId) ?? null,
    roleOf: userId => roles.get(userId) ?? null,
  };
}

function row(overrides: Partial<PanelRow>): PanelRow {
  return {
    key: 'key',
    target: { kind: 'direct', conversationId: 'conv-1' },
    title: 'Ana',
    peerId: 'ana',
    isGroup: false,
    isProfessor: false,
    memberCount: null,
    unread: 0,
    muted: false,
    ...overrides,
  };
}

describe('chat panel unread map', () => {
  it('returns an empty map for a missing breakdown', () => {
    expect(unreadByChannel(null).size).toBe(0);
  });

  it('maps every channel id to its unread count', () => {
    const map = unreadByChannel(
      breakdown([
        { channelId: 'channel-a', count: 2 },
        { channelId: 'channel-b', count: 3 },
      ]),
    );

    expect(map.get('channel-a')).toBe(2);
    expect(map.get('channel-b')).toBe(3);
    expect(map.size).toBe(2);
  });
});

describe('chat panel course unread', () => {
  it('adds the direct conversations of the course plus its group room', () => {
    const conversations = [
      direct('conv-1', 'c-1', ['me', 'ana']),
      direct('conv-2', 'c-1', ['me', 'luis']),
      direct('conv-other', 'c-2', ['me', 'zoe']),
      direct('conv-no-course', null, ['me', 'staff']),
    ];
    const unread = new Map<string, number>([
      ['conv-1', 2],
      ['conv-2', 3],
      ['conv-other', 9],
      ['g-1', 4],
    ]);
    const channels = new Map<string, CourseChannel>([['c-1', channel('g-1', 'c-1', 20)]]);

    expect(courseUnread('c-1', conversations, channels, unread)).toBe(9);
  });

  it('ignores group conversations and a course without a group channel', () => {
    const conversations = [
      direct('group-conv', 'c-1', ['me'], 'GROUP'),
      direct('conv-3', 'c-3', ['me', 'ana']),
    ];
    const unread = new Map<string, number>([
      ['group-conv', 5],
      ['conv-3', 7],
    ]);

    expect(courseUnread('c-1', conversations, new Map(), unread)).toBe(0);
  });
});

describe('chat panel other courses unread', () => {
  const courses: readonly PanelCourse[] = [
    { id: 'c-1', name: 'Matemática', unread: 2 },
    { id: 'c-2', name: 'Física', unread: 3 },
    { id: 'c-3', name: 'Química', unread: 4 },
  ];

  it('sums every course except the selected one', () => {
    expect(otherCoursesUnread('c-1', courses)).toBe(7);
  });

  it('sums them all when no course is selected', () => {
    expect(otherCoursesUnread(null, courses)).toBe(9);
  });
});

describe('chat panel individual rows', () => {
  it('returns no rows without conversations', () => {
    expect(individualRows(individualArgs([], new Map(), new Map()))).toEqual([]);
  });

  it('keeps only the direct conversations of the selected course', () => {
    const conversations = [
      direct('conv-mine', 'c-1', ['me', 'ana']),
      direct('conv-other-course', 'c-2', ['me', 'luis']),
      direct('conv-no-course', null, ['me', 'admin']),
      direct('conv-group', 'c-1', ['me'], 'GROUP'),
    ];
    const names = new Map([
      ['ana', 'Ana'],
      ['luis', 'Luis'],
      ['admin', 'Admin'],
    ]);

    const rows = individualRows(individualArgs(conversations, names, new Map()));

    expect(rows.map(entry => entry.key)).toEqual(['direct:conv-mine']);
  });

  it('excludes self from the counterpart and reads name, role and unread', () => {
    const conversations = [direct('conv-1', 'c-1', ['ana', 'me'])];
    const names = new Map([['ana', 'Ana']]);
    const roles = new Map([['ana', 'PROFESSOR']]);
    const unread = new Map([['conv-1', 4]]);

    const rows = individualRows(individualArgs(conversations, names, unread, roles));

    expect(rows).toEqual([
      {
        key: 'direct:conv-1',
        target: { kind: 'direct', conversationId: 'conv-1' },
        title: 'Ana',
        peerId: 'ana',
        isGroup: false,
        isProfessor: true,
        memberCount: null,
        unread: 4,
        muted: false,
      },
    ]);
  });

  it('keeps a null title and no unread when the directory does not know the counterpart', () => {
    const conversations = [direct('conv-1', 'c-1', ['me', 'ghost'])];

    const rows = individualRows(individualArgs(conversations, new Map(), new Map()));

    expect(rows[0].title).toBeNull();
    expect(rows[0].isProfessor).toBe(false);
    expect(rows[0].unread).toBe(0);
  });

  it('names a room still waiting for an answer after the person it was sent to', () => {
    // Only the sender is a member until the other person accepts.
    const conversations = [direct('conv-wait', null, ['me'])];
    const args: IndividualRowsArgs = {
      ...individualArgs(conversations, new Map(), new Map()),
      courseId: null,
      pendingRecipients: new Map([
        ['conv-wait', { recipientId: 'bruno', recipientName: 'Bruno Alumno', status: 'PENDING' }],
      ]),
    };

    const rows = individualRows(args);

    expect(rows).toHaveLength(1);
    expect(rows[0].title).toBe('Bruno Alumno');
    expect(rows[0].peerId).toBe('bruno');
    expect(rows[0].requestStatus).toBe('PENDING');
  });

  it('tells a declined request from one still waiting', () => {
    const conversations = [direct('conv-no', null, ['me']), direct('conv-wait', null, ['me'])];
    const args: IndividualRowsArgs = {
      ...individualArgs(conversations, new Map(), new Map()),
      courseId: null,
      pendingRecipients: new Map([
        ['conv-no', { recipientId: 'bruno', recipientName: 'Bruno Alumno', status: 'DECLINED' }],
        ['conv-wait', { recipientId: 'sofia', recipientName: 'Sofía Alumna', status: 'PENDING' }],
      ]),
    };

    const byKey = new Map(individualRows(args).map(entry => [entry.key, entry.requestStatus]));

    expect(byKey.get('direct:conv-no')).toBe('DECLINED');
    expect(byKey.get('direct:conv-wait')).toBe('PENDING');
  });

  it('prefers the directory name over the one the request carried', () => {
    const conversations = [direct('conv-wait', null, ['me'])];
    const args: IndividualRowsArgs = {
      ...individualArgs(conversations, new Map([['bruno', 'Bruno A.']]), new Map()),
      courseId: null,
      pendingRecipients: new Map([
        ['conv-wait', { recipientId: 'bruno', recipientName: 'Bruno', status: 'PENDING' }],
      ]),
    };

    expect(individualRows(args)[0].title).toBe('Bruno A.');
  });

  it('does not mark a room whose request was answered as waiting', () => {
    const conversations = [direct('conv-open', null, ['me', 'bruno'])];
    const names = new Map([['bruno', 'Bruno Alumno']]);
    const args: IndividualRowsArgs = {
      ...individualArgs(conversations, names, new Map()),
      courseId: null,
      pendingRecipients: new Map(),
    };

    const [row] = individualRows(args);

    expect(row.requestStatus).toBeUndefined();
    expect(row.title).toBe('Bruno Alumno');
  });

  it('keeps the counterpart unknown when the signed-in id is blank', () => {
    const conversations = [direct('conv-1', 'c-1', ['me', 'ana'])];
    const names = new Map([
      ['me', 'Yo'],
      ['ana', 'Ana'],
    ]);
    const roles = new Map([['me', 'PROFESSOR']]);
    const args: IndividualRowsArgs = {
      courseId: 'c-1',
      selfId: '',
      conversations,
      unread: new Map(),
      muted: new Map(),
      nameOf: userId => names.get(userId) ?? null,
      roleOf: userId => roles.get(userId) ?? null,
    };

    const rows = individualRows(args);

    expect(rows).toHaveLength(1);
    expect(rows[0].title).toBeNull();
    expect(rows[0].isProfessor).toBe(false);
  });

  it('sorts by unread descending, then title ascending, null titles last', () => {
    const conversations = [
      direct('conv-zoe', 'c-1', ['me', 'zoe']),
      direct('conv-ana', 'c-1', ['me', 'ana']),
      direct('conv-bruno', 'c-1', ['me', 'bruno']),
      direct('conv-unknown', 'c-1', ['me', 'ghost']),
      direct('conv-zoe-low', 'c-1', ['me', 'zoe-two']),
      direct('conv-unknown-low', 'c-1', ['me', 'ghost-two']),
    ];
    const names = new Map([
      ['zoe', 'Zoe'],
      ['zoe-two', 'Zoe'],
      ['ana', 'Ana'],
      ['bruno', 'Bruno'],
    ]);
    const unread = new Map([
      ['conv-zoe', 3],
      ['conv-ana', 3],
      ['conv-bruno', 3],
      ['conv-unknown', 3],
      ['conv-zoe-low', 1],
      ['conv-unknown-low', 1],
    ]);

    const rows = individualRows(individualArgs(conversations, names, unread));

    expect(rows.map(entry => entry.key)).toEqual([
      'direct:conv-ana',
      'direct:conv-bruno',
      'direct:conv-zoe',
      'direct:conv-unknown',
      'direct:conv-zoe-low',
      'direct:conv-unknown-low',
    ]);
  });
});

describe('chat panel row mute flag', () => {
  it('reads the flag of the loaded room and lets a local change win over it', () => {
    const conversations = [
      direct('conv-1', 'c-1', ['me', 'ana'], 'STUDENT_PAIR', true),
      direct('conv-2', 'c-1', ['me', 'luis']),
    ];
    const names = new Map([
      ['ana', 'Ana'],
      ['luis', 'Luis'],
    ]);

    const rows = individualRows(
      individualArgs(conversations, names, new Map(), new Map(), new Map([['conv-2', true]])),
    );

    expect(rows.find(entry => entry.key === 'direct:conv-1')?.muted).toBe(true);
    expect(rows.find(entry => entry.key === 'direct:conv-2')?.muted).toBe(true);
  });

  it('keeps a room with alerts untouched', () => {
    const rows = individualRows(
      individualArgs(
        [direct('conv-1', 'c-1', ['me', 'ana'])],
        new Map([['ana', 'Ana']]),
        new Map(),
      ),
    );

    expect(rows[0].muted).toBe(false);
  });
});

describe('chat panel group rows', () => {
  it('always returns exactly one row for the course', () => {
    expect(
      groupRows({ courseId: 'c-1', channel: null, unread: new Map(), muted: new Map() }),
    ).toEqual([
      {
        key: 'course:c-1',
        target: { kind: 'course', courseId: 'c-1' },
        title: null,
        peerId: null,
        isGroup: true,
        isProfessor: false,
        memberCount: null,
        unread: 0,
        muted: false,
      },
    ]);
  });

  it('reads the member count and unread from the course channel', () => {
    const unread = new Map([['g-1', 6]]);

    const rows = groupRows({
      courseId: 'c-1',
      channel: channel('g-1', 'c-1', 12),
      unread,
      muted: new Map(),
    });

    expect(rows).toHaveLength(1);
    expect(rows[0].memberCount).toBe(12);
    expect(rows[0].unread).toBe(6);
  });

  it('carries the mute flag of the group channel, and no channel is never muted', () => {
    const muted = new Map([['g-1', true]]);

    expect(
      groupRows({ courseId: 'c-1', channel: channel('g-1', 'c-1', 3), unread: new Map(), muted })[0]
        .muted,
    ).toBe(true);
    expect(groupRows({ courseId: 'c-1', channel: null, unread: new Map(), muted })[0].muted).toBe(
      false,
    );
  });

  it('has a stable key per course', () => {
    const first = groupRows({
      courseId: 'c-1',
      channel: null,
      unread: new Map(),
      muted: new Map(),
    })[0];
    const second = groupRows({
      courseId: 'c-1',
      channel: channel('g-1', 'c-1', 3),
      unread: new Map(),
      muted: new Map(),
    })[0];

    expect(first.key).toBe(second.key);
  });
});

describe('chat panel tab unread', () => {
  it('sums the unread count of every row', () => {
    expect(tabUnread([row({ unread: 2 }), row({ unread: 3 }), row({ unread: 0 })])).toBe(5);
  });

  it('is zero without rows', () => {
    expect(tabUnread([])).toBe(0);
  });
});

const ACTOR: DirectoryPerson = { id: 'me', role: 'STUDENT' };

function rosterPerson(
  userId: string,
  name: string,
  role: RosterPerson['role'],
  legajo: string | null = null,
): RosterPerson {
  return { userId, name, legajo, role };
}

function offer(
  peerId: string | null,
  access: ConversationOffer['access'],
  kind: ConversationOffer['kind'] = 'STUDENT_PAIR',
  courseId: string | null = 'c-1',
): ConversationOffer {
  return { kind, courseId, peerId, access };
}

function searchArgs(overrides: Partial<SearchPeopleArgs> = {}): SearchPeopleArgs {
  return {
    courseId: 'c-1',
    actor: ACTOR,
    roster: [
      rosterPerson('me', 'Ana Propia', 'STUDENT'),
      rosterPerson('ana', 'Ana Pérez', 'STUDENT', '100'),
      rosterPerson('luis', 'Luis Gómez', 'PROFESSOR'),
    ],
    offers: [],
    conversations: [],
    query: '',
    ...overrides,
  };
}

describe('chat panel people search', () => {
  it('returns no result for a blank query', () => {
    expect(searchPeople(searchArgs({ query: '   ' }))).toEqual([]);
  });

  it('matches a name ignoring the case and the accents', () => {
    expect(searchPeople(searchArgs({ query: 'PERÉZ' })).map(entry => entry.userId)).toEqual([
      'ana',
    ]);
    expect(searchPeople(searchArgs({ query: 'perez' })).map(entry => entry.userId)).toEqual([
      'ana',
    ]);
  });

  it('matches the legajo of a person', () => {
    expect(searchPeople(searchArgs({ query: '100' })).map(entry => entry.userId)).toEqual(['ana']);
  });

  it('excludes the actor even when they match the query', () => {
    expect(searchPeople(searchArgs({ query: 'ana' })).map(entry => entry.userId)).toEqual(['ana']);
  });

  it('excludes the people the directory hides', () => {
    const roster = [
      rosterPerson('ana', 'Ana Uno', 'STUDENT'),
      rosterPerson('luis', 'Ana Luis', 'STUDENT'),
    ];
    const offers = [offer('ana', 'HIDDEN')];

    const results = searchPeople(searchArgs({ roster, offers, query: 'ana' }));

    expect(results.map(entry => entry.userId)).toEqual(['luis']);
  });

  it('carries the kind and the access the directory resolved', () => {
    const offers = [offer('ana', 'CLOSED', 'STUDENT_TEACHER')];

    const results = searchPeople(searchArgs({ offers, query: 'ana' }));

    expect(results[0]).toMatchObject({ kind: 'STUDENT_TEACHER', access: 'CLOSED' });
  });

  it('marks the direct conversation of the course as the existing one', () => {
    const conversations = [
      direct('conv-group', 'c-1', ['me', 'ana'], 'GROUP'),
      direct('conv-1', 'c-1', ['me', 'ana']),
    ];

    const results = searchPeople(searchArgs({ conversations, query: 'ana' }));

    expect(results[0].existingConversationId).toBe('conv-1');
  });

  it('does not take a friend group shared with the person for their 1:1', () => {
    const conversations = [direct('fg-amigos', null, ['me', 'ana', 'luis'], 'FRIEND_GROUP')];

    const results = searchPeople(searchArgs({ conversations, query: 'ana' }));

    expect(results[0].existingConversationId).toBeNull();
  });

  it('marks an admin room that has no course as the existing one', () => {
    const conversations = [direct('conv-staff', null, ['me', 'luis'])];

    const results = searchPeople(
      searchArgs({
        courseId: 'staff',
        actor: { id: 'me', role: 'ADMIN' },
        roster: [
          rosterPerson('me', 'Ada Admin', 'ADMIN'),
          rosterPerson('luis', 'Luis Gómez', 'PROFESSOR'),
        ],
        conversations,
        query: 'luis',
      }),
    );

    expect(results[0].existingConversationId).toBe('conv-staff');
  });

  it('ignores a conversation of another course when looking for the existing one', () => {
    const conversations = [direct('conv-other', 'c-2', ['me', 'ana'])];

    const results = searchPeople(searchArgs({ conversations, query: 'ana' }));

    expect(results[0].existingConversationId).toBeNull();
  });

  it('sorts the results by name in Spanish order', () => {
    const roster = [
      rosterPerson('zoe', 'Zoe Ana', 'STUDENT'),
      rosterPerson('nano', 'Ñaño Ana', 'STUDENT'),
      rosterPerson('ana', 'Ana Zoe', 'STUDENT'),
    ];

    const results = searchPeople(searchArgs({ roster, query: 'ana' }));

    expect(results.map(entry => entry.name)).toEqual(['Ana Zoe', 'Ñaño Ana', 'Zoe Ana']);
  });
});

describe('chat panel people list', () => {
  const professor: DirectoryPerson = { id: 'me', role: 'PROFESSOR' };

  function listArgs(overrides: Partial<SearchPeopleArgs> = {}): SearchPeopleArgs & {
    unread: ReadonlyMap<string, number>;
    muted: ReadonlyMap<string, boolean>;
  } {
    return {
      ...searchArgs({ actor: professor, ...overrides }),
      unread: new Map(),
      muted: new Map(),
    };
  }

  it('lists a person with a room of this course who is missing from the roster', () => {
    const conversations = [direct('conv-1', 'c-1', ['me', 'stranger'], 'STUDENT_TEACHER')];

    const rows = listPanelPeople(listArgs({ conversations }));

    expect(rows.find(row => row.userId === 'stranger')).toMatchObject({
      existingConversationId: 'conv-1',
    });
  });

  it('does not list a person from a room of another course', () => {
    const conversations = [direct('conv-2', 'c-2', ['me', 'stranger'], 'STUDENT_TEACHER')];

    const rows = listPanelPeople(listArgs({ conversations }));

    expect(rows.some(row => row.userId === 'stranger')).toBe(false);
  });

  it('does not bring a room with no course into every course through someone off the roster', () => {
    const conversations = [direct('conv-orphan', null, ['me', 'stranger'], 'STUDENT_TEACHER')];

    const rows = listPanelPeople(listArgs({ conversations }));

    expect(rows.some(row => row.userId === 'stranger')).toBe(false);
  });

  it('still finds the room with no course of a person who is on the roster', () => {
    const conversations = [direct('conv-orphan', null, ['me', 'ana'], 'STUDENT_TEACHER')];

    const rows = listPanelPeople(listArgs({ conversations }));

    expect(rows.find(row => row.userId === 'ana')).toMatchObject({
      existingConversationId: 'conv-orphan',
    });
  });
});

describe('friendGroupRows', () => {
  const names = new Map([
    ['fg-1', 'Estudio'],
    ['fg-2', 'Fútbol'],
  ]);

  it('lists only the friend groups, named by the channel list, whatever their course', () => {
    const rows = friendGroupRows({
      conversations: [
        direct('fg-1', null, ['me', 'ana', 'bruno'], 'FRIEND_GROUP'),
        direct('conv-1', 'c-1', ['me', 'ana']),
        direct('fg-2', null, ['me', 'carla'], 'FRIEND_GROUP', true),
      ],
      names,
      unread: new Map([['fg-2', 4]]),
      muted: new Map(),
    });

    expect(rows.map(row => row.key)).toEqual(['friend:fg-2', 'friend:fg-1']);
    expect(rows[0]).toEqual({
      key: 'friend:fg-2',
      target: { kind: 'friend', conversationId: 'fg-2', title: 'Fútbol' },
      title: 'Fútbol',
      peerId: null,
      isGroup: true,
      isProfessor: false,
      memberCount: 2,
      unread: 4,
      muted: true,
    });
    expect(rows[1].memberCount).toBe(3);
  });

  it('leaves the title empty when the channel list does not name the group', () => {
    const [row] = friendGroupRows({
      conversations: [direct('fg-9', null, ['me', 'ana'], 'FRIEND_GROUP')],
      names: new Map(),
      unread: new Map(),
      muted: new Map(),
    });

    expect(row.title).toBeNull();
    expect(row.target).toEqual({ kind: 'friend', conversationId: 'fg-9', title: '' });
  });
});

describe('courseTag', () => {
  it('takes the initials of the words, skipping joiners', () => {
    expect(courseTag('Arquitectura de Software')).toBe('AS');
    expect(courseTag('Gestión de Datos')).toBe('GD');
  });

  it('keeps a numeral whole', () => {
    expect(courseTag('Programación IV')).toBe('PIV');
    expect(courseTag('Análisis Matemático 2')).toBe('AM2');
  });

  it('reads a capitalised word as a word, not as a numeral', () => {
    expect(courseTag('Ingeniería Civil')).toBe('IC');
  });

  it('gives the first three letters of a one-word name, and nothing for an empty one', () => {
    expect(courseTag('Matemática')).toBe('MAT');
    expect(courseTag('   ')).toBe('');
  });

  it('never grows past four letters', () => {
    expect(courseTag('Taller de Diseño Web Avanzado Final')).toBe('TDWA');
  });
});

describe('chat panel order by most recent message', () => {
  function row(key: string): PanelRow {
    return {
      key,
      target: { kind: 'direct', conversationId: key },
      title: key,
      peerId: null,
      isGroup: false,
      isProfessor: false,
      memberCount: null,
      unread: 0,
      muted: false,
    };
  }

  it('puts the newest message first and the rooms without one last, in their given order', () => {
    const times: Record<string, string | null> = {
      older: '2026-11-06T10:00:00Z',
      silentA: null,
      newest: '2026-11-06T12:00:00.500Z',
      silentB: 'not a date',
      middle: '2026-11-06T11:00:00Z',
    };
    const rows = ['older', 'silentA', 'newest', 'silentB', 'middle'].map(row);

    const sorted = byRecentMessage(rows, entry => times[entry.key]);

    expect(sorted.map(entry => entry.key)).toEqual([
      'newest',
      'middle',
      'older',
      'silentA',
      'silentB',
    ]);
  });

  it('keeps the given order between rooms with the same time', () => {
    const rows = ['first', 'second'].map(row);

    const sorted = byRecentMessage(rows, () => '2026-11-06T10:00:00Z');

    expect(sorted.map(entry => entry.key)).toEqual(['first', 'second']);
  });
});
