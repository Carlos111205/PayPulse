import 'package:flutter/services.dart';

import 'file_picker_types.dart';

const MethodChannel _channel = MethodChannel('com.paypulse.manager/device_actions');

Future<PickedDocument?> pickIdDocument() async {
  try {
    final raw = await _channel.invokeMethod<dynamic>('pickIdDocument');
    if (raw is! Map) return null;
    final bytes = raw['bytes'];
    if (bytes is! Uint8List) return null;
    final name = raw['fileName']?.toString() ?? 'national-id.jpg';
    final mime = raw['contentType']?.toString() ?? 'image/jpeg';
    return PickedDocument(
      fileName: name,
      contentType: mime,
      bytes: bytes,
    );
  } on MissingPluginException {
    return null;
  } on PlatformException catch (e) {
    throw Exception(e.message ?? 'Could not pick National ID file.');
  }
}
