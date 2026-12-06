// Chat feature preview: all /api traffic routed to the chat mock server.
// Enables WebSocket proxying for STOMP at /api/notifications/chat/ws.
const PORT = Number(process.env.CHAT_MOCK_PORT) || 8011;

module.exports = {
  '/api': {
    target: `http://localhost:${PORT}`,
    ws: true,
    secure: false,
    changeOrigin: true,
    logLevel: 'info',
  },
};
