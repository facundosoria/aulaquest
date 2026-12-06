export interface GenericChatMessage {
  id?: string;
  text: string;
  from?: 'me' | 'them';
}

/** Accessible labels for the two chat message roles in editable mode. */
export interface GenericChatRoleLabels {
  me: string;
  them: string;
}
