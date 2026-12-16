import 'dart:js_interop';

@JS('window.open')
external JSAny? _windowOpen(String url, String target);

bool openExternalUrl(String url) {
  return _windowOpen(url, '_blank') != null;
}
