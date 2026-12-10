import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';

import 'package:udit_chat/main.dart';

void main() {
  testWidgets('name screen opens the chat with the entered name', (
    WidgetTester tester,
  ) async {
    await tester.pumpWidget(const MyApp());

    expect(find.text('Silenciados'), findsOneWidget);
    await tester.tap(find.text('Entrar al chat'));
    await tester.pump();
    expect(find.text('Escribe tu nombre para continuar.'), findsOneWidget);

    await tester.enterText(find.byKey(const Key('name-field')), 'María');
    await tester.tap(find.text('Entrar al chat'));
    await tester.pumpAndSettle();

    expect(find.text('Conversaciones'), findsOneWidget);
    expect(find.byKey(const Key('group-conversation-card')), findsOneWidget);
    expect(find.textContaining('Conectado a'), findsNothing);
    expect(find.text('Reintentar'), findsNothing);

    await tester.tap(find.byKey(const Key('group-conversation-card')));
    await tester.pumpAndSettle();

    expect(find.text('Chat grupal'), findsOneWidget);
    expect(find.text('María'), findsOneWidget);
  });

  test('processes the supported server event formats', () {
    final message = processChatEvent({
      'evento': 'MENSAJE',
      'mensaje': {
        'id': 'msg-1',
        'conversacionId': 'con-general',
        'texto': 'Hola',
      },
    });
    final error = processChatEvent({
      'evento': 'ERROR',
      'codigo': 'MENSAJE_INVALIDO',
      'mensaje': 'Texto vacío',
    });
    final history = processChatEvent({'evento': 'HISTORIAL'});
    final users = processChatEvent({
      'evento': 'USUARIOS',
      'usuarios': ['ana', 'luis'],
    });
    final privateConversation = processChatEvent({
      'evento': 'PRIVADO',
      'conversacionId': 'privada-ana-luis',
      'otroUsuarioId': 'luis',
    });

    expect(message.event, 'MENSAJE');
    expect(message.text, 'Hola');
    expect(message.conversationId, 'con-general');
    expect(error.event, 'ERROR');
    expect(error.text, 'Texto vacío');
    expect(history.event, 'HISTORIAL');
    expect(history.text, contains('todavía no envía'));
    expect(users.event, 'USUARIOS');
    expect(users.users, ['ana', 'luis']);
    expect(privateConversation.event, 'PRIVADO');
    expect(privateConversation.otherUserId, 'luis');
  });
}
