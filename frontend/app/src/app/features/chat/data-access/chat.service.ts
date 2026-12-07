import { HttpContext, HttpResourceRef } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable, map } from 'rxjs';

import { HttpGenericService, RequestOptions } from '../../../core/http';
import { SKIP_ERROR_TOAST, skipErrorToast } from '../../../core/interceptors/auth.interceptor';
import {
  AppendBroadcastMessageRequest,
  AudioMessageSent,
  BroadcastCreated,
  BroadcastDetail,
  BroadcastMessageResult,
  BroadcastMessageSummary,
  BroadcastPageOf,
  BroadcastSummary,
  ChannelMuteState,
  ChannelReadState,
  ChatAudioAttachment,
  ChatPoll,
  CHAT_CONVERSATIONS_PAGE_SIZE,
  CHAT_ROOMS_PAGE_SIZE,
  chatRoomsOf,
  conversationsOf,
  CreatePollRequest,
  PinnedMessages,
  SendAudioMessageRequest,
  ChannelMessagePage,
  ChatMessageDto,
  ChatRoom,
  ChatUnreadBreakdown,
  Conversation,
  ConversationOffer,
  CourseChannel,
  CreateBroadcastRequest,
  CreateFriendGroupRequest,
  CreateMessageRequest,
  DirectoryRequest,
  GlobalDirectoryPage,
  GroupInvitation,
  MessageRequestFolder,
  MessageRequestOutcome,
  MessageRequestPage,
  SentMessageRequestPage,
  OpenConversationRequest,
  SendChatMessageRequest,
  normalizeCourseChannel,
} from './chat.models';

const CHAT_API = '/notifications/chat';
/** `HttpGenericService` prefixes `/api`, so this is `POST /api/notifications/chat/broadcasts`. */
const BROADCASTS_PATH = `${CHAT_API}/broadcasts`;

/**
 * Context of the calls that the chat panel makes for its own sake (badges, channel lookup,
 * directory) and whose failure it already absorbs: the person did not ask for them, so a toast
 * about a channel they never opened only gets in the way.
 */
const QUIET_FAILURE = { context: new HttpContext().set(SKIP_ERROR_TOAST, true) };

/** Campaign mutations that carry a client key, so a retry replays the first result. */
function idempotentOptions(idempotencyKey?: string): RequestOptions {
  return idempotencyKey
    ? { ...QUIET_FAILURE, headers: { 'Idempotency-Key': idempotencyKey } }
    : QUIET_FAILURE;
}

/** Most message requests the panel reads in one go; the folder total says if there are more. */
const MESSAGE_REQUESTS_PAGE_SIZE = 50;

/** Most people the panel search reads in one go; the server caps a page at 50. */
export const DIRECTORY_SEARCH_PAGE_SIZE = 50;

/** Campaigns the diffusion history reads per page. */
export const BROADCAST_HISTORY_PAGE_SIZE = 20;

/** Messages of one campaign shown per page. */
export const BROADCAST_MESSAGES_PAGE_SIZE = 5;

/** Members of a read-state page; the server caps it at 50. */
export const READ_STATE_PAGE_SIZE = 50;

/** Lines asked for around one message: 15 before, the message and 15 after (HU3/16). */
export const AROUND_PAGE_SIZE = 31;

/**
 * Data-access for Notificaciones y chat chat.
 * Models stay camelCase. `caseConverterInterceptor` writes snake_case on the wire.
 */
@Injectable({ providedIn: 'root' })
export class ChatService {
  private readonly http = inject(HttpGenericService);

  /**
   * Reactive query for `GET /api/notifications/chat/channels`. It only names the rooms of the
   * panel, which lists them unnamed when it fails, so there is no global toast.
   * The endpoint is paged: one read asks for the largest page, which covers every room a person
   * belongs to in practice, and {@link chatRoomsOf} accepts the page and the older bare list.
   */
  readonly rooms = this.http.resource<ChatRoom[]>(
    () => ({
      url: `${CHAT_API}/channels`,
      params: { size: CHAT_ROOMS_PAGE_SIZE },
      context: skipErrorToast(),
    }),
    { parse: chatRoomsOf },
  );

  /**
   * Rooms the signed-in person may see, including 1:1 chats.
   * The gateway supplies the caller. This client does not send `X-User-Id`.
   * The panel shows its own error state when it fails, so there is no global toast.
   */
  readonly conversations = this.http.resource<Conversation[]>(
    () => ({
      url: `${CHAT_API}/conversations`,
      params: { size: CHAT_CONVERSATIONS_PAGE_SIZE },
      context: skipErrorToast(),
    }),
    { parse: conversationsOf },
  );

  /**
   * The single group channel of a course, with its state and members.
   * The backend hides a DRAFT channel from students. The room shows its own load error, so there
   * is no global toast.
   */
  courseChannel(courseId: () => string | undefined): HttpResourceRef<CourseChannel | undefined> {
    return this.http.resource<CourseChannel>(
      () => {
        const id = courseId();
        if (!id) {
          return undefined;
        }
        return { url: `${CHAT_API}/courses/${id}/channel`, context: skipErrorToast() };
      },
      { parse: normalizeCourseChannel },
    );
  }

  /**
   * Newest-first history of one channel the caller belongs to.
   * The case converter reads `messages` and `next_cursor` as camelCase.
   * With a message to focus, it asks for the lines around it instead of the newest ones, so a
   * mention notification opens on that message however old it is (HU3/16).
   * Every room shows its own load error, so there is no global toast.
   */
  history(
    channelId: () => string | undefined,
    aroundMessageId: () => string | null | undefined = () => null,
  ): HttpResourceRef<ChannelMessagePage | undefined> {
    return this.http.resource<ChannelMessagePage>(() => {
      const id = channelId();
      if (!id) {
        return undefined;
      }
      const around = aroundMessageId();
      return around
        ? {
            url: `${CHAT_API}/channels/${id}/messages`,
            params: { around, size: AROUND_PAGE_SIZE },
            context: skipErrorToast(),
          }
        : { url: `${CHAT_API}/channels/${id}/messages`, context: skipErrorToast() };
    });
  }

  /**
   * Whether the signed-in person may read and write this room. The room shows its own load
   * error, so there is no global toast.
   */
  access(channelId: () => string | undefined): HttpResourceRef<Conversation | undefined> {
    return this.http.resource<Conversation>(() => {
      const id = channelId();
      if (!id) {
        return undefined;
      }
      return { url: `${CHAT_API}/conversations/${id}/access`, context: skipErrorToast() };
    });
  }

  /** People the caller may open a room with. This does not create the room. */
  directory(request: DirectoryRequest): Observable<ConversationOffer[]> {
    return this.http.post<ConversationOffer[], DirectoryRequest>(
      `${CHAT_API}/directory`,
      request,
      QUIET_FAILURE,
    );
  }

  /** Opens one offered room and returns it. Every caller explains a failure itself. */
  openConversation(request: OpenConversationRequest): Observable<Conversation> {
    return this.http.post<Conversation, OpenConversationRequest>(
      `${CHAT_API}/conversations`,
      request,
      { context: skipErrorToast() },
    );
  }

  /**
   * Sends a message to a room. The backend may mark it as blocked.
   * The live thread sends over STOMP. This command is the legacy HTTP send.
   */
  sendMessage(request: SendChatMessageRequest): Observable<ChatMessageDto> {
    const payload: ChatMessageDto = {
      roomId: request.roomId,
      authorId: request.authorId,
      body: request.body,
      blocked: false,
    };
    return this.http.post<ChatMessageDto, ChatMessageDto>(`${CHAT_API}/messages`, payload);
  }

  /**
   * Marks a channel as read for the signed-in person (`POST /api/notifications/chat/channels/{id}/read`).
   * The answer carries the badge that remains, which the caller refreshes with {@link unreadBreakdown}.
   */
  markRead(channelId: string): Observable<unknown> {
    return this.http.post<unknown, Record<string, never>>(
      `${CHAT_API}/channels/${channelId}/read`,
      {},
      QUIET_FAILURE,
    );
  }

  /**
   * Silences or unsilences a channel for the signed-in person
   * (`PUT /api/notifications/chat/channels/{channelId}/mute`).
   *
   * The identity comes from the gateway header, so the body carries nothing but the
   * flag. The call is idempotent: asking for the state the channel already has is
   * answered like the first time, not as an error. The room reports a failure itself, so there
   * is no global toast.
   */
  setMuted(channelId: string, muted: boolean): Observable<ChannelMuteState> {
    return this.http.put<ChannelMuteState, { muted: boolean }>(
      `${CHAT_API}/channels/${channelId}/mute`,
      { muted },
      { context: skipErrorToast() },
    );
  }

  /**
   * Per-channel unread counts for the signed-in person.
   * `GET /api/notifications/chat/unread`.
   */
  unreadBreakdown(): Observable<ChatUnreadBreakdown> {
    return this.http.get<ChatUnreadBreakdown>(`${CHAT_API}/unread`, QUIET_FAILURE);
  }

  /**
   * The single group channel of a course, fetched on demand.
   * The backend hides a DRAFT channel from students.
   */
  fetchCourseChannel(courseId: string): Observable<CourseChannel> {
    return this.http
      .get<unknown>(`${CHAT_API}/courses/${courseId}/channel`, QUIET_FAILURE)
      .pipe(map(normalizeCourseChannel));
  }

  /**
   * Hides all messages of a room for the signed-in person only.
   * Messages after clearing remain visible. The room reports a failure itself.
   */
  clearRoom(roomId: string): Observable<void> {
    return this.http.post<void, Record<string, never>>(
      `${CHAT_API}/rooms/${roomId}/clear`,
      {},
      { context: skipErrorToast() },
    );
  }

  /**
   * Searches every student and professor of the platform by name, the caller excluded
   * (`GET /api/notifications/chat/directory?q=`). Each person says whether the caller already has a
   * room or a request with them. Read for the panel's own sake, so a failure shows no toast.
   */
  searchDirectory(query: string): Observable<GlobalDirectoryPage> {
    return this.http.get<GlobalDirectoryPage>(`${CHAT_API}/directory`, {
      ...QUIET_FAILURE,
      params: { q: query, size: DIRECTORY_SEARCH_PAGE_SIZE },
    });
  }

  /**
   * Message requests the signed-in person received in one folder, newest first
   * (`GET /api/notifications/chat/requests?folder=`). Read for the panel's own sake.
   */
  messageRequests(folder: MessageRequestFolder): Observable<MessageRequestPage> {
    return this.http.get<MessageRequestPage>(
      `${CHAT_API}/requests?folder=${folder.toLowerCase()}&size=${MESSAGE_REQUESTS_PAGE_SIZE}`,
      QUIET_FAILURE,
    );
  }

  /**
   * Message requests the signed-in person sent and still waits for, newest first
   * (`GET /api/notifications/chat/requests/sent`). Read for the panel's own sake.
   */
  sentMessageRequests(): Observable<SentMessageRequestPage> {
    return this.http.get<SentMessageRequestPage>(
      `${CHAT_API}/requests/sent?size=${MESSAGE_REQUESTS_PAGE_SIZE}`,
      QUIET_FAILURE,
    );
  }

  /**
   * Accepts a message request: both people may write in its room from now on. The panel explains
   * a failure itself, so there is no global toast.
   */
  acceptMessageRequest(requestId: string): Observable<MessageRequestOutcome> {
    return this.http.post<MessageRequestOutcome, Record<string, never>>(
      `${CHAT_API}/requests/${requestId}/accept`,
      {},
      { context: skipErrorToast() },
    );
  }

  /**
   * Writes to someone the caller has never written to (`POST /api/notifications/chat/requests`).
   * The first message travels with the request; the room opens for both only after that person
   * accepts.
   */
  createMessageRequest(request: CreateMessageRequest): Observable<MessageRequestOutcome> {
    // The panel shows the refusal on its form, so the global toast would only repeat it.
    return this.http.post<MessageRequestOutcome, CreateMessageRequest>(
      `${CHAT_API}/requests`,
      request,
      QUIET_FAILURE,
    );
  }

  /** Declines a message request. The requester is never told. The panel explains a failure. */
  declineMessageRequest(requestId: string): Observable<void> {
    return this.http.post<void, Record<string, never>>(
      `${CHAT_API}/requests/${requestId}/decline`,
      {},
      { context: skipErrorToast() },
    );
  }

  /**
   * Invitations to friend groups waiting for the signed-in person, newest first
   * (`GET /api/notifications/chat/groups/invitations`, HU-06 T03). Read for the panel's own sake.
   */
  groupInvitations(): Observable<GroupInvitation[]> {
    return this.http.get<GroupInvitation[]>(`${CHAT_API}/groups/invitations`, QUIET_FAILURE);
  }

  /**
   * Accepts an invitation: the signed-in person joins the group and gets the room back. The panel
   * explains a failure itself, so there is no global toast.
   */
  acceptGroupInvitation(invitationId: string): Observable<Conversation> {
    return this.http.post<Conversation, Record<string, never>>(
      `${CHAT_API}/groups/invitations/${invitationId}/accept`,
      {},
      { context: skipErrorToast() },
    );
  }

  /**
   * Declines an invitation. Nobody is told, and the person can be invited again. The panel
   * explains a failure itself.
   */
  declineGroupInvitation(invitationId: string): Observable<void> {
    return this.http.post<void, Record<string, never>>(
      `${CHAT_API}/groups/invitations/${invitationId}/decline`,
      {},
      { context: skipErrorToast() },
    );
  }

  /**
   * Creates a diffusion campaign and sends its first message privately to each recipient
   * (`POST /api/notifications/chat/broadcasts`). A recipient that fails does not stop the rest.
   * The diffusion screen explains a failure itself, so it raises no toast.
   */
  createBroadcast(
    request: CreateBroadcastRequest,
    idempotencyKey?: string,
  ): Observable<BroadcastCreated> {
    return this.http.post<BroadcastCreated, CreateBroadcastRequest>(
      BROADCASTS_PATH,
      request,
      idempotentOptions(idempotencyKey),
    );
  }

  /** Sends one more message to the audience of an existing campaign. Only its creator may. */
  appendBroadcastMessage(
    broadcastId: string,
    body: string,
    idempotencyKey?: string,
  ): Observable<BroadcastMessageResult> {
    return this.http.post<BroadcastMessageResult, AppendBroadcastMessageRequest>(
      `${BROADCASTS_PATH}/${broadcastId}/messages`,
      { body },
      idempotentOptions(idempotencyKey),
    );
  }

  /** The caller's campaigns, newest first. Read for the screen's own sake. */
  broadcasts(
    page = 0,
    size = BROADCAST_HISTORY_PAGE_SIZE,
  ): Observable<BroadcastPageOf<BroadcastSummary>> {
    return this.http.get<BroadcastPageOf<BroadcastSummary>>(BROADCASTS_PATH, {
      ...QUIET_FAILURE,
      params: { page, size },
    });
  }

  /** One campaign and the audience its next message reuses. */
  broadcastDetail(broadcastId: string): Observable<BroadcastDetail> {
    return this.http.get<BroadcastDetail>(`${BROADCASTS_PATH}/${broadcastId}`, QUIET_FAILURE);
  }

  /** One page of the messages of a campaign, newest first. */
  broadcastMessages(
    broadcastId: string,
    page = 0,
    size = BROADCAST_MESSAGES_PAGE_SIZE,
  ): Observable<BroadcastPageOf<BroadcastMessageSummary>> {
    return this.http.get<BroadcastPageOf<BroadcastMessageSummary>>(
      `${BROADCASTS_PATH}/${broadcastId}/messages`,
      { ...QUIET_FAILURE, params: { page, size } },
    );
  }

  /** Deletes a campaign and its history. The private messages already sent stay in each chat. */
  deleteBroadcast(broadcastId: string): Observable<void> {
    return this.http.delete<void>(`${BROADCASTS_PATH}/${broadcastId}`, QUIET_FAILURE);
  }

  /** Pinned messages of a course channel. Read for the screen's own sake. */
  pins(channelId: string): Observable<PinnedMessages> {
    return this.http.get<PinnedMessages>(`${CHAT_API}/channels/${channelId}/pins`, QUIET_FAILURE);
  }

  /**
   * Pins a message of a course channel. Any member may; a fourth pin answers 409. The screen
   * explains the failures itself, so they raise no toast.
   */
  pin(channelId: string, messageId: string): Observable<PinnedMessages> {
    return this.http.post<PinnedMessages, { messageId: string }>(
      `${CHAT_API}/channels/${channelId}/pins`,
      { messageId },
      QUIET_FAILURE,
    );
  }

  /** Unpins a message of a course channel. */
  unpin(channelId: string, messageId: string): Observable<PinnedMessages> {
    return this.http.delete<PinnedMessages>(
      `${CHAT_API}/channels/${channelId}/pins/${messageId}`,
      QUIET_FAILURE,
    );
  }

  /** Creates a poll in a course channel. Its question becomes a message of the channel. */
  createPoll(channelId: string, request: CreatePollRequest): Observable<ChatPoll> {
    return this.http.post<ChatPoll, CreatePollRequest>(
      `${CHAT_API}/channels/${channelId}/polls`,
      request,
      QUIET_FAILURE,
    );
  }

  /** Votes, replacing the caller's previous vote. */
  votePoll(pollId: string, optionIds: readonly string[]): Observable<ChatPoll> {
    return this.http.post<ChatPoll, { optionIds: readonly string[] }>(
      `${CHAT_API}/polls/${pollId}/votes`,
      { optionIds },
      QUIET_FAILURE,
    );
  }

  /** Closes a poll: its creator or a member of the staff may. */
  closePoll(pollId: string): Observable<ChatPoll> {
    return this.http.post<ChatPoll, Record<string, never>>(
      `${CHAT_API}/polls/${pollId}/close`,
      {},
      QUIET_FAILURE,
    );
  }

  /** A poll as the caller sees it, with their vote and whether they may close it. */
  poll(pollId: string): Observable<ChatPoll> {
    return this.http.get<ChatPoll>(`${CHAT_API}/polls/${pollId}`, QUIET_FAILURE);
  }

  /**
   * Uploads a recorded voice note (`multipart/form-data`, part `file`). The browser sets the
   * content type with its boundary, so none is set here.
   */
  uploadAudio(
    channelId: string,
    file: Blob,
    durationMs: number | null,
  ): Observable<ChatAudioAttachment> {
    const form = new FormData();
    form.append('file', file, audioFileName(file.type));
    return this.http.post<ChatAudioAttachment, FormData>(
      `${CHAT_API}/channels/${channelId}/audio`,
      form,
      {
        ...QUIET_FAILURE,
        ...(durationMs !== null ? { params: { duration_ms: Math.round(durationMs) } } : {}),
      },
    );
  }

  /** Sends an uploaded voice note as a message of the channel. */
  sendAudioMessage(
    channelId: string,
    request: SendAudioMessageRequest,
  ): Observable<AudioMessageSent> {
    return this.http.post<AudioMessageSent, SendAudioMessageRequest>(
      `${CHAT_API}/channels/${channelId}/audio-messages`,
      request,
      QUIET_FAILURE,
    );
  }

  /** Downloads a voice note with the session headers, to play it from an object URL. */
  downloadAttachment(attachmentId: string): Observable<Blob> {
    return this.http.getBlob(`${CHAT_API}/attachments/${attachmentId}`, QUIET_FAILURE);
  }

  /** When each member last read a channel. The answer is paginated by member. */
  readState(
    channelId: string,
    page = 0,
    size = READ_STATE_PAGE_SIZE,
  ): Observable<ChannelReadState> {
    return this.http.get<ChannelReadState>(`${CHAT_API}/channels/${channelId}/read-state`, {
      ...QUIET_FAILURE,
      params: { page, size },
    });
  }

  /**
   * Creates a friend group (`POST /api/notifications/chat/groups`, HU-06): the caller joins it
   * and every person named gets an invitation. A blank title is stored as "Grupo". The form shows
   * why it failed, so there is no global toast.
   */
  createFriendGroup(request: CreateFriendGroupRequest): Observable<Conversation> {
    return this.http.post<Conversation, CreateFriendGroupRequest>(`${CHAT_API}/groups`, request, {
      context: skipErrorToast(),
    });
  }

  /**
   * Invites more people to a friend group the caller belongs to. Members are skipped. The picker
   * shows why it failed, so there is no global toast.
   */
  inviteToFriendGroup(groupId: string, memberIds: readonly string[]): Observable<Conversation> {
    return this.http.post<Conversation, { memberIds: readonly string[] }>(
      `${CHAT_API}/groups/${groupId}/members`,
      { memberIds },
      { context: skipErrorToast() },
    );
  }

  /** The caller leaves a friend group. The room reports a failure itself. */
  leaveFriendGroup(groupId: string): Observable<void> {
    return this.http.delete<void>(`${CHAT_API}/groups/${groupId}/members/me`, {
      context: skipErrorToast(),
    });
  }
}

/** File name of an uploaded voice note; the backend accepts webm and ogg. */
function audioFileName(mimeType: string): string {
  return mimeType.includes('ogg') ? 'voice-note.ogg' : 'voice-note.webm';
}
