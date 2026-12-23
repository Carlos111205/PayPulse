import 'package:flutter/services.dart';

const MethodChannel _channel = MethodChannel('com.paypulse.manager/device_actions');

Future<bool> openExternalUrl(String url) async {
  try {
    return (await _channel.invokeMethod<bool>(
          'openExternalUrl',
          <String, dynamic>{'url': url},
        )) ??
        false;
  } on MissingPluginException {
    return false;
  }
}
