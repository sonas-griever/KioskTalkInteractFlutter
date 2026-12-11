import 'package:flutter/services.dart';

class IncomingRing {
  static const _channel = MethodChannel('kiosk_talk/incoming_ring');

  static Future<void> prepare() async {
    try {
      await _channel.invokeMethod<void>('prepare');
    } catch (_) {}
  }

  static Future<void> start({bool tone = false, String title = '', bool reveal = false, Map<String, dynamic>? call}) async {
    try {
      await _channel.invokeMethod<void>('start', {
        'tone': tone,
        'title': title,
        'reveal': reveal,
        if (call != null) 'call': call,
      });
    } catch (_) {}
  }

  static Future<void> stop() async {
    try {
      await _channel.invokeMethod<void>('stop');
    } catch (_) {}
  }

  static Future<List<String>> takeIgnored() async {
    try {
      final raw = await _channel.invokeMethod<dynamic>('takeIgnored');
      if (raw is! List) return const [];
      return raw.map((item) => '$item'.trim()).where((item) => item.isNotEmpty).toList();
    } catch (_) {
      return const [];
    }
  }

  static Future<bool> declineBlocked(String callId) async {
    try {
      return await _channel.invokeMethod<bool>('declineBlocked', {'callId': callId}) == true;
    } catch (_) {
      return false;
    }
  }
}
