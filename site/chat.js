const CHAT_SERVER_URL = 'wss://chat-demo-sroj.onrender.com';
const GROUP_CONVERSATION_ID = 'con-general';

const loginView = document.querySelector('#login-view');
const chatView = document.querySelector('#chat-view');
const conversationList = document.querySelector('#conversation-list');
const messageView = document.querySelector('#message-view');
const loginForm = document.querySelector('#login-form');
const userNameInput = document.querySelector('#user-name');
const onlineUsers = document.querySelector('#online-users');
const noUsers = document.querySelector('#no-users');
const connectionError = document.querySelector('#connection-error');
const conversationTitle = document.querySelector('#conversation-title');
const messagesElement = document.querySelector('#messages');
const messageForm = document.querySelector('#message-form');
const messageInput = document.querySelector('#message-text');

let socket;
let userName = '';
let activeConversationId = GROUP_CONVERSATION_ID;
let activeConversationName = 'Chat grupal';
let reconnectTimer;
let reconnectDelay = 1000;
const messagesByConversation = new Map();

loginForm.addEventListener('submit', (event) => {
  event.preventDefault();
  userName = userNameInput.value.trim();
  if (!userName) return;

  loginView.hidden = true;
  chatView.hidden = false;
  connect();
});

document.querySelector('#open-group').addEventListener('click', () => {
  activeConversationId = GROUP_CONVERSATION_ID;
  activeConversationName = 'Chat grupal';
  showMessages();
});

document.querySelector('#back-to-list').addEventListener('click', () => {
  messageView.hidden = true;
  conversationList.hidden = false;
});

messageForm.addEventListener('submit', (event) => {
  event.preventDefault();
  const text = messageInput.value.trim();
  if (!text) return;

  if (!send({
    evento: 'ENVIAR',
    conversacionId: activeConversationId,
    texto: text,
  })) {
    connectionError.textContent = 'Sin conexión. Reconectando automáticamente…';
    return;
  }

  messageInput.value = '';
});

function connect() {
  if (
    socket &&
    (socket.readyState === WebSocket.OPEN ||
      socket.readyState === WebSocket.CONNECTING)
  ) {
    return;
  }

  socket = new WebSocket(CHAT_SERVER_URL);
  const currentSocket = socket;

  currentSocket.addEventListener('open', () => {
    if (socket !== currentSocket) return;
    reconnectDelay = 1000;
    connectionError.textContent = '';
    send({
      evento: 'UNIRSE',
      conversacionId: GROUP_CONVERSATION_ID,
      usuarioId: userName,
    });
    if (activeConversationId !== GROUP_CONVERSATION_ID) {
      send({
        evento: 'UNIRSE',
        conversacionId: activeConversationId,
        usuarioId: userName,
      });
    }
  });

  currentSocket.addEventListener('message', (event) => {
    if (socket !== currentSocket) return;
    handleServerMessage(event.data);
  });

  currentSocket.addEventListener('error', () => {
    if (socket === currentSocket) {
      connectionError.textContent = 'Problema de conexión con el servidor.';
    }
  });

  currentSocket.addEventListener('close', () => {
    if (socket !== currentSocket || !userName) return;
    socket = null;
    connectionError.textContent = 'Conexión perdida. Reconectando automáticamente…';
    if (reconnectTimer) return;

    reconnectTimer = window.setTimeout(() => {
      reconnectTimer = null;
      connect();
    }, reconnectDelay);
    reconnectDelay = Math.min(reconnectDelay * 2, 30000);
  });
}

function send(message) {
  if (!socket || socket.readyState !== WebSocket.OPEN) return false;
  socket.send(JSON.stringify(message));
  return true;
}

function handleServerMessage(rawMessage) {
  let event;
  try {
    event = JSON.parse(rawMessage);
  } catch {
    connectionError.textContent = 'El servidor envió un mensaje no válido.';
    return;
  }

  if (event.evento === 'USUARIOS' && Array.isArray(event.usuarios)) {
    renderOnlineUsers(event.usuarios);
    return;
  }

  if (event.evento === 'MENSAJE' && event.mensaje) {
    addMessage(event.mensaje);
    return;
  }

  if (event.evento === 'PRIVADO') {
    activeConversationId = event.conversacionId;
    activeConversationName = event.otroUsuarioId;
    showMessages();
    return;
  }

  if (event.evento === 'ERROR') {
    connectionError.textContent = event.mensaje || 'El servidor ha rechazado la solicitud.';
  }
}

function renderOnlineUsers(users) {
  const otherUsers = users.filter((user) => user !== userName);
  onlineUsers.replaceChildren();
  noUsers.hidden = otherUsers.length > 0;

  for (const user of otherUsers) {
    const button = document.createElement('button');
    button.className = 'user-row';
    button.type = 'button';

    const icon = document.createElement('span');
    icon.className = 'user-icon';
    icon.textContent = user.slice(0, 1).toUpperCase();

    const details = document.createElement('span');
    details.className = 'user-details';
    const name = document.createElement('strong');
    name.textContent = user;
    const status = document.createElement('small');
    status.textContent = 'Conectado';
    details.append(name, status);

    const arrow = document.createElement('span');
    arrow.className = 'chevron';
    arrow.textContent = '›';
    button.append(icon, details, arrow);
    button.addEventListener('click', () => {
      connectionError.textContent = 'Abriendo conversación…';
      send({ evento: 'ABRIR_PRIVADO', destinatarioId: user });
    });
    onlineUsers.append(button);
  }
}

function addMessage(message) {
  if (typeof message.conversacionId !== 'string') return;
  const conversationMessages =
    messagesByConversation.get(message.conversacionId) || [];
  if (
    message.id &&
    conversationMessages.some((existing) => existing.id === message.id)
  ) {
    return;
  }

  conversationMessages.push(message);
  messagesByConversation.set(message.conversacionId, conversationMessages);
  if (message.conversacionId === activeConversationId) renderMessages();
}

function showMessages() {
  conversationTitle.textContent =
    activeConversationId === GROUP_CONVERSATION_ID
      ? 'Chat grupal'
      : `Chat con ${activeConversationName}`;
  conversationList.hidden = true;
  messageView.hidden = false;
  renderMessages();
}

function renderMessages() {
  messagesElement.replaceChildren();
  const conversationMessages =
    messagesByConversation.get(activeConversationId) || [];

  for (const message of conversationMessages) {
    const item = document.createElement('article');
    item.className =
      message.emisorId === userName ? 'message message-mine' : 'message';

    const sender = document.createElement('strong');
    sender.className = 'message-sender';
    sender.textContent = message.emisorId || 'Usuario';
    const text = document.createElement('p');
    text.textContent = message.texto || '';
    item.append(sender, text);
    messagesElement.append(item);
  }

  messagesElement.scrollTop = messagesElement.scrollHeight;
}

window.addEventListener('beforeunload', () => {
  if (reconnectTimer) window.clearTimeout(reconnectTimer);
  socket?.close();
});
