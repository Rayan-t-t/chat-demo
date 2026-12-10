import 'dart:async';
import 'dart:convert';

import 'package:flutter/material.dart';
import 'package:web_socket_channel/web_socket_channel.dart';

// Servidor en la nube (Render). Para pruebas locales: 'ws://localhost:8080'
const _chatServerUrl = 'wss://chat-demo-sroj.onrender.com';
const _conversationId = 'con-general';

void main() {
  runApp(const MyApp());
}

class MyApp extends StatelessWidget {
  const MyApp({super.key});

  @override
  Widget build(BuildContext context) {
    return MaterialApp(
      title: 'Silenciados',
      theme: ThemeData(
        colorScheme: ColorScheme.fromSeed(seedColor: const Color(0xFF3157A4)),
        useMaterial3: true,
      ),
      home: const NameScreen(),
    );
  }
}

class NameScreen extends StatefulWidget {
  const NameScreen({super.key});

  @override
  State<NameScreen> createState() => _NameScreenState();
}

class _NameScreenState extends State<NameScreen> {
  final _nameController = TextEditingController();
  String? _errorMessage;

  @override
  void dispose() {
    _nameController.dispose();
    super.dispose();
  }

  void _enterChat() {
    final name = _nameController.text.trim();
    if (name.isEmpty) {
      setState(() {
        _errorMessage = 'Escribe tu nombre para continuar.';
      });
      return;
    }

    Navigator.of(context).push(
      MaterialPageRoute<void>(builder: (context) => ChatScreen(userName: name)),
    );
  }

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      appBar: AppBar(title: const Text('Silenciados')),
      body: Center(
        child: ConstrainedBox(
          constraints: const BoxConstraints(maxWidth: 420),
          child: Padding(
            padding: const EdgeInsets.all(24),
            child: Column(
              mainAxisAlignment: MainAxisAlignment.center,
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                const Icon(Icons.forum_outlined, size: 56),
                const SizedBox(height: 20),
                Text(
                  'Entra al chat',
                  textAlign: TextAlign.center,
                  style: Theme.of(context).textTheme.headlineMedium,
                ),
                const SizedBox(height: 8),
                Text(
                  'Elige el nombre que verán los demás.',
                  textAlign: TextAlign.center,
                  style: Theme.of(context).textTheme.bodyLarge,
                ),
                const SizedBox(height: 24),
                TextField(
                  key: const Key('name-field'),
                  controller: _nameController,
                  autofocus: true,
                  textInputAction: TextInputAction.done,
                  onSubmitted: (_) => _enterChat(),
                  decoration: InputDecoration(
                    labelText: 'Tu nombre',
                    border: const OutlineInputBorder(),
                    errorText: _errorMessage,
                  ),
                ),
                const SizedBox(height: 16),
                FilledButton(
                  onPressed: _enterChat,
                  child: const Text('Entrar al chat'),
                ),
              ],
            ),
          ),
        ),
      ),
    );
  }
}

class ChatScreen extends StatefulWidget {
  const ChatScreen({super.key, required this.userName});

  final String userName;

  @override
  State<ChatScreen> createState() => _ChatScreenState();
}

class _ChatScreenState extends State<ChatScreen> with WidgetsBindingObserver {
  final _messageController = TextEditingController();
  final _messages = <ChatEventResult>[];
  final _onlineUsers = <String>[];
  WebSocketChannel? _channel;
  StreamSubscription<dynamic>? _subscription;
  Timer? _reconnectTimer;
  String _activeConversationId = _conversationId;
  String _activeConversationName = 'Chat grupal';
  bool _showConversationList = true;
  bool _appIsResumed = true;
  bool _connecting = false;
  bool _connected = false;
  int _reconnectAttempts = 0;
  String? _connectionError;
  String? _serverError;
  String? _historyNotice;

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addObserver(this);
    _connect();
  }

  void _connect() {
    if (!mounted || !_appIsResumed || _connecting || _connected) return;
    _reconnectTimer?.cancel();
    _reconnectTimer = null;

    final previousChannel = _channel;
    _channel = null;
    _subscription?.cancel();
    previousChannel?.sink.close();

    setState(() {
      _connecting = true;
      _connected = false;
      _connectionError = null;
      _serverError = null;
    });

    final channel = WebSocketChannel.connect(Uri.parse(_chatServerUrl));
    _channel = channel;
    _subscription = channel.stream.listen(
      _handleServerMessage,
      onError: (Object error) => _handleConnectionError(channel, error),
      onDone: () => _handleConnectionClosed(channel),
    );

    channel.ready.then<void>((_) {
      if (!mounted || !identical(_channel, channel)) return;
      channel.sink.add(
        jsonEncode({
          'evento': 'UNIRSE',
          'conversacionId': _conversationId,
          'usuarioId': widget.userName,
        }),
      );
      if (_activeConversationId != _conversationId) {
        channel.sink.add(
          jsonEncode({
            'evento': 'UNIRSE',
            'conversacionId': _activeConversationId,
            'usuarioId': widget.userName,
          }),
        );
      }
      setState(() {
        _connecting = false;
        _connected = true;
        _connectionError = null;
        _reconnectAttempts = 0;
      });
    }, onError: (Object error) => _handleConnectionError(channel, error));
  }

  @override
  void didChangeAppLifecycleState(AppLifecycleState state) {
    if (state == AppLifecycleState.resumed) {
      _appIsResumed = true;
      if (!_connected && !_connecting) _connect();
      return;
    }

    if (state == AppLifecycleState.paused) {
      _appIsResumed = false;
      _reconnectTimer?.cancel();
      _reconnectTimer = null;

      final channel = _channel;
      _channel = null;
      _subscription?.cancel();
      _subscription = null;
      channel?.sink.close();

      if (mounted) {
        setState(() {
          _connecting = false;
          _connected = false;
        });
      }
    }
  }

  void _handleConnectionError(WebSocketChannel channel, Object error) {
    if (!mounted || !identical(_channel, channel)) return;
    setState(() {
      _connecting = false;
      _connected = false;
      _connectionError =
          'No se pudo conectar ($error). Reconectando automáticamente.';
    });
    _scheduleReconnect();
  }

  void _handleConnectionClosed(WebSocketChannel channel) {
    if (!mounted || !identical(_channel, channel)) return;
    setState(() {
      _connecting = false;
      _connected = false;
      _connectionError =
          'El servidor cerró la conexión. Reconectando automáticamente.';
    });
    _scheduleReconnect();
  }

  void _scheduleReconnect() {
    if (!mounted || !_appIsResumed || (_reconnectTimer?.isActive ?? false)) {
      return;
    }

    final seconds = _reconnectAttempts >= 5 ? 30 : 1 << _reconnectAttempts;
    _reconnectAttempts++;
    _reconnectTimer = Timer(Duration(seconds: seconds), () {
      _reconnectTimer = null;
      _connect();
    });
  }

  void _handleServerMessage(dynamic rawMessage) {
    if (!mounted) return;
    try {
      final decoded = jsonDecode(rawMessage.toString());
      if (decoded is! Map<String, dynamic>) {
        setState(() {
          _serverError = 'El servidor envió un evento con formato incorrecto.';
        });
        return;
      }

      final result = processChatEvent(decoded);
      setState(() {
        switch (result.event) {
          case 'MENSAJE':
            if (result.id == null ||
                !_messages.any((message) => message.id == result.id)) {
              _messages.add(result);
            }
            _serverError = null;
          case 'HISTORIAL':
            _historyNotice = result.text;
          case 'ERROR':
            _serverError = result.text;
          case 'USUARIOS':
            _onlineUsers
              ..clear()
              ..addAll(result.users);
          case 'PRIVADO':
            _activeConversationId = result.conversationId!;
            _activeConversationName = result.otherUserId!;
            _showConversationList = false;
            _serverError = null;
        }
      });
    } on FormatException {
      setState(() {
        _serverError = 'El servidor envió un JSON no válido.';
      });
    }
  }

  void _sendMessage() {
    final text = _messageController.text.trim();
    if (!_connected || text.isEmpty) return;
    if (text.length > 1000) {
      setState(() {
        _serverError = 'El mensaje no puede superar los 1000 caracteres.';
      });
      return;
    }

    _channel?.sink.add(
      jsonEncode({
        'evento': 'ENVIAR',
        'conversacionId': _activeConversationId,
        'texto': text,
      }),
    );
    _messageController.clear();
  }

  void _openPrivateConversation(String user) {
    _channel?.sink.add(
      jsonEncode({'evento': 'ABRIR_PRIVADO', 'destinatarioId': user}),
    );
  }

  void _openGroupConversation() {
    setState(() {
      _activeConversationId = _conversationId;
      _activeConversationName = 'Chat grupal';
      _showConversationList = false;
    });
  }

  void _returnToConversationList() {
    setState(() {
      _showConversationList = true;
    });
  }

  @override
  void dispose() {
    WidgetsBinding.instance.removeObserver(this);
    _reconnectTimer?.cancel();
    _subscription?.cancel();
    _channel?.sink.close();
    _messageController.dispose();
    super.dispose();
  }

  Widget _buildConnectionError(BuildContext context) {
    return Padding(
      padding: const EdgeInsets.symmetric(horizontal: 16, vertical: 8),
      child: Text(
        _connectionError!,
        style: TextStyle(color: Theme.of(context).colorScheme.error),
      ),
    );
  }

  Widget _buildConversationList(BuildContext context) {
    final otherUsers = _onlineUsers
        .where((user) => user != widget.userName)
        .toList();

    return Column(
      children: [
        if (_connectionError != null) _buildConnectionError(context),
        if (_serverError != null)
          Padding(
            padding: const EdgeInsets.symmetric(horizontal: 16, vertical: 4),
            child: Text(
              _serverError!,
              style: TextStyle(color: Theme.of(context).colorScheme.error),
            ),
          ),
        Expanded(
          child: ListView(
            padding: const EdgeInsets.all(16),
            children: [
              Card(
                key: const Key('group-conversation-card'),
                color: Theme.of(context).colorScheme.primaryContainer,
                clipBehavior: Clip.antiAlias,
                child: InkWell(
                  onTap: _openGroupConversation,
                  child: Padding(
                    padding: const EdgeInsets.all(24),
                    child: Row(
                      children: [
                        Icon(
                          Icons.groups_rounded,
                          size: 44,
                          color: Theme.of(context).colorScheme.primary,
                        ),
                        const SizedBox(width: 20),
                        Expanded(
                          child: Column(
                            crossAxisAlignment: CrossAxisAlignment.start,
                            children: [
                              Text(
                                'Chat grupal',
                                style: Theme.of(context).textTheme.titleLarge,
                              ),
                              const SizedBox(height: 4),
                              Text(
                                'Habla con todos en la conversación',
                                style: Theme.of(context).textTheme.bodyMedium,
                              ),
                            ],
                          ),
                        ),
                        const Icon(Icons.chevron_right),
                      ],
                    ),
                  ),
                ),
              ),
              const SizedBox(height: 24),
              Text(
                'Chats privados',
                style: Theme.of(context).textTheme.titleMedium,
              ),
              const SizedBox(height: 8),
              if (otherUsers.isEmpty)
                Padding(
                  padding: const EdgeInsets.symmetric(vertical: 16),
                  child: Text(
                    _connected
                        ? 'No hay otros usuarios conectados.'
                        : 'Esperando conexión para mostrar usuarios.',
                    style: Theme.of(context).textTheme.bodyMedium,
                  ),
                )
              else
                for (final user in otherUsers)
                  Card(
                    child: ListTile(
                      key: ValueKey('private-user-$user'),
                      leading: const CircleAvatar(
                        child: Icon(Icons.person_outline),
                      ),
                      title: Text(user),
                      subtitle: const Text('Conectado'),
                      trailing: const Icon(Icons.chevron_right),
                      onTap: _connected
                          ? () => _openPrivateConversation(user)
                          : null,
                    ),
                  ),
            ],
          ),
        ),
      ],
    );
  }

  Widget _buildChatBody(BuildContext context, List<ChatEventResult> messages) {
    return Column(
      children: [
        if (_connectionError != null) _buildConnectionError(context),
        if (_serverError != null || _historyNotice != null)
          Padding(
            padding: const EdgeInsets.symmetric(horizontal: 16, vertical: 4),
            child: Text(
              _serverError ?? _historyNotice!,
              style: TextStyle(
                color: _serverError == null
                    ? Theme.of(context).colorScheme.onSurfaceVariant
                    : Theme.of(context).colorScheme.error,
              ),
            ),
          ),
        Expanded(
          child: messages.isEmpty
              ? const Center(child: Text('Aún no hay mensajes'))
              : ListView.builder(
                  padding: const EdgeInsets.all(16),
                  itemCount: messages.length,
                  itemBuilder: (context, index) {
                    final message = messages[index];
                    return Align(
                      alignment: message.sender == widget.userName
                          ? Alignment.centerRight
                          : Alignment.centerLeft,
                      child: Card(
                        child: Padding(
                          padding: const EdgeInsets.all(12),
                          child: Column(
                            crossAxisAlignment: CrossAxisAlignment.start,
                            children: [
                              if (message.sender != null)
                                Text(
                                  message.sender!,
                                  style: Theme.of(context).textTheme.labelSmall,
                                ),
                              Text(message.text),
                            ],
                          ),
                        ),
                      ),
                    );
                  },
                ),
        ),
        SafeArea(
          top: false,
          child: Padding(
            padding: const EdgeInsets.all(16),
            child: Row(
              children: [
                Expanded(
                  child: TextField(
                    controller: _messageController,
                    enabled: _connected,
                    maxLength: 1000,
                    onSubmitted: (_) => _sendMessage(),
                    decoration: const InputDecoration(
                      hintText: 'Escribe un mensaje',
                      border: OutlineInputBorder(),
                      counterText: '',
                    ),
                  ),
                ),
                const SizedBox(width: 8),
                IconButton.filled(
                  onPressed: _connected ? _sendMessage : null,
                  icon: const Icon(Icons.send),
                  tooltip: 'Enviar mensaje',
                ),
              ],
            ),
          ),
        ),
      ],
    );
  }

  @override
  Widget build(BuildContext context) {
    final visibleMessages = _messages
        .where((message) => message.conversationId == _activeConversationId)
        .toList();

    return Scaffold(
      appBar: AppBar(
        title: Text(
          _showConversationList
              ? 'Conversaciones'
              : _activeConversationName == 'Chat grupal'
              ? _activeConversationName
              : 'Chat con $_activeConversationName',
        ),
        actions: [
          if (!_showConversationList)
            IconButton(
              onPressed: _returnToConversationList,
              icon: const Icon(Icons.forum_outlined),
              tooltip: 'Ver conversaciones',
            ),
          Padding(
            padding: const EdgeInsets.only(right: 16),
            child: Center(child: Text(widget.userName)),
          ),
        ],
      ),
      body: _showConversationList
          ? _buildConversationList(context)
          : _buildChatBody(context, visibleMessages),
    );
  }
}

class ChatEventResult {
  const ChatEventResult({
    required this.event,
    required this.text,
    this.sender,
    this.id,
    this.conversationId,
    this.otherUserId,
    this.users = const [],
  });

  final String event;
  final String text;
  final String? sender;
  final String? id;
  final String? conversationId;
  final String? otherUserId;
  final List<String> users;
}

ChatEventResult processChatEvent(Map<String, dynamic> data) {
  switch (data['evento']) {
    case 'HISTORIAL':
      return const ChatEventResult(
        event: 'HISTORIAL',
        text: 'El servidor todavía no envía el evento HISTORIAL.',
      );
    case 'MENSAJE':
      final message = data['mensaje'];
      if (message is! Map<String, dynamic>) {
        return const ChatEventResult(
          event: 'ERROR',
          text: 'El evento MENSAJE no contiene un mensaje válido.',
        );
      }
      final text = message['texto'];
      if (text is! String) {
        return const ChatEventResult(
          event: 'ERROR',
          text: 'El mensaje no contiene un texto válido.',
        );
      }
      final conversationId = message['conversacionId'];
      if (conversationId is! String) {
        return const ChatEventResult(
          event: 'ERROR',
          text: 'El mensaje no contiene una conversación válida.',
        );
      }
      final sender = message['emisorId'];
      final id = message['id'];
      return ChatEventResult(
        event: 'MENSAJE',
        text: text,
        sender: sender is String ? sender : null,
        id: id is String ? id : null,
        conversationId: conversationId,
      );
    case 'ERROR':
      final text = data['mensaje'];
      if (text is! String) {
        return const ChatEventResult(
          event: 'ERROR',
          text: 'El evento ERROR no contiene un mensaje válido.',
        );
      }
      return ChatEventResult(event: 'ERROR', text: text);
    case 'USUARIOS':
      final users = data['usuarios'];
      if (users is! List || users.any((user) => user is! String)) {
        return const ChatEventResult(
          event: 'ERROR',
          text: 'La lista de usuarios conectados no es válida.',
        );
      }
      return ChatEventResult(
        event: 'USUARIOS',
        text: '',
        users: users.cast<String>().toList(growable: false),
      );
    case 'PRIVADO':
      final conversationId = data['conversacionId'];
      final otherUserId = data['otroUsuarioId'];
      if (conversationId is! String || otherUserId is! String) {
        return const ChatEventResult(
          event: 'ERROR',
          text: 'El servidor no indicó los datos de la conversación privada.',
        );
      }
      return ChatEventResult(
        event: 'PRIVADO',
        text: '',
        conversationId: conversationId,
        otherUserId: otherUserId,
      );
    default:
      return ChatEventResult(
        event: 'ERROR',
        text: 'Evento desconocido: ${data['evento'] ?? 'sin nombre'}.',
      );
  }
}
