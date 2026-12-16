import 'dart:async';
import 'dart:convert';
import 'dart:js_interop';
import 'dart:js_interop_unsafe';
import 'dart:typed_data';

import 'file_picker_types.dart';

@JS('eval')
external JSAny? _jsEval(String script);

Future<PickedDocument?> pickIdDocument() async {
  final completer = Completer<PickedDocument?>();

  // Attach a tiny one-shot helper on window to invoke the browser file picker
  // and deliver {fileName, contentType, dataUrl} via callback.
  final callbackName = '__ppPickDoc_${DateTime.now().microsecondsSinceEpoch}';
  globalContext.setProperty(
    callbackName.toJS,
    ((JSAny? result) {
      globalContext.delete(callbackName.toJS);
      if (result == null) {
        if (!completer.isCompleted) completer.complete(null);
        return;
      }
      try {
        final obj = result as JSObject;
        final name = (obj.getProperty('fileName'.toJS) as JSString?)?.toDart ??
            'national-id.jpg';
        final mime =
            (obj.getProperty('contentType'.toJS) as JSString?)?.toDart ??
                'image/jpeg';
        final dataUrl =
            (obj.getProperty('dataUrl'.toJS) as JSString?)?.toDart ?? '';
        final comma = dataUrl.indexOf(',');
        if (comma < 0) {
          if (!completer.isCompleted) completer.complete(null);
          return;
        }
        final bytes = Uint8List.fromList(
          base64Decode(dataUrl.substring(comma + 1)),
        );
        if (!completer.isCompleted) {
          completer.complete(PickedDocument(
            fileName: name,
            contentType: mime,
            bytes: bytes,
          ));
        }
      } catch (_) {
        if (!completer.isCompleted) completer.complete(null);
      }
    }).toJS,
  );

  _jsEval('''
    (function() {
      var cb = window['$callbackName'];
      var input = document.createElement('input');
      input.type = 'file';
      input.accept = '.jpg,.jpeg,.png,.webp,.pdf,image/*,application/pdf';
      input.style.display = 'none';
      document.body.appendChild(input);
      var settled = false;
      function finish(val) {
        if (settled) return;
        settled = true;
        input.remove();
        if (cb) cb(val);
      }
      input.addEventListener('change', function() {
        var file = input.files && input.files[0];
        if (!file) { finish(null); return; }
        var reader = new FileReader();
        reader.onload = function() {
          finish({
            fileName: file.name || 'national-id.jpg',
            contentType: file.type || 'application/octet-stream',
            dataUrl: String(reader.result || '')
          });
        };
        reader.onerror = function() { finish(null); };
        reader.readAsDataURL(file);
      });
      window.addEventListener('focus', function onFocus() {
        setTimeout(function() {
          window.removeEventListener('focus', onFocus);
          if (!settled && (!input.files || input.files.length === 0)) {
            finish(null);
          }
        }, 600);
      }, { once: true });
      input.click();
    })();
  ''');

  return completer.future;
}
