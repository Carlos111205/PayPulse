import 'dart:js_interop';

@JS('window.open')
external JSAny? _windowOpen(String url, String target);

Future<bool> openExternalUrl(String url) async {
  return _windowOpen(url, '_blank') != null;
}
