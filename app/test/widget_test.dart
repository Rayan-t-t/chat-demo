import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';

import 'package:udit_chat/main.dart';

void main() {
  testWidgets('name screen opens the chat with the entered name', (
    WidgetTester tester,
  ) async {
    await tester.pumpWidget(const MyApp());

    await tester.tap(find.text('Entrar al chat'));
    await tester.pump();
    expect(find.text('Escribe tu nombre para continuar.'), findsOneWidget);

    await tester.enterText(find.byKey(const Key('name-field')), 'María');
    await tester.tap(find.text('Entrar al chat'));
    await tester.pumpAndSettle();

    expect(find.text('Chat grupal'), findsOneWidget);
    expect(find.text('María'), findsOneWidget);
  });

  test('processes the supported server event formats', () {
    final message = processChatEvent({
      'evento': 'MENSAJE',
      'mensaje': {'texto': 'Hola'},
    });
    final error = processChatEvent({
      'evento': 'ERROR',
      'codigo': 'MENSAJE_INVALIDO',
      'mensaje': 'Texto vacío',
    });
    final history = processChatEvent({'evento': 'HISTORIAL'});

    expect(message.event, 'MENSAJE');
    expect(message.text, 'Hola');
    expect(error.event, 'ERROR');
    expect(error.text, 'Texto vacío');
    expect(history.event, 'HISTORIAL');
    expect(history.text, contains('todavía no envía'));
  });
}
