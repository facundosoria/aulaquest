# generic-chat

Generic chat frame with participant information and one bubble per message. Set `editable` to let a user revise the conversation.

## API

| Name          | Type                           | Default                        |
| ------------- | ------------------------------ | ------------------------------ |
| `name`        | `string`                       | `''`                           |
| `messages`    | `GenericChatMessage[]`         | `[]`                           |
| `status`      | `string`                       | `''`                           |
| `editable`    | `boolean`                      | `false`                        |
| `roleLabels`  | `{ me: string; them: string }` | `{ me: 'You', them: 'Tutor' }` |
| `maxMessages` | `number`                       | `12`                           |
| `maxLength`   | `number`                       | `2000`                         |

Editable mode emits `messagesChange`, `messageAdd`, and `messageRemove`. Empty messages are marked as invalid, and adding is disabled at `maxMessages`.
