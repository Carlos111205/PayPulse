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

  // Attach a one-shot helper on window to invoke the browser file picker,
  // auto-compress oversized camera photos, and deliver {fileName, contentType, dataUrl}.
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
        final err = (obj.getProperty('error'.toJS) as JSString?)?.toDart;
        if (err != null && err.isNotEmpty) {
          if (!completer.isCompleted) {
            completer.completeError(Exception(err));
          }
          return;
        }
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
      } catch (e) {
        if (!completer.isCompleted) completer.completeError(e);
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
      var pickingStarted = false;

      function inferMime(name, rawMime) {
        var m = (rawMime || '').toLowerCase();
        if (m && m !== 'application/octet-stream') return m;
        var n = (name || '').toLowerCase();
        if (n.endsWith('.png')) return 'image/png';
        if (n.endsWith('.webp')) return 'image/webp';
        if (n.endsWith('.pdf')) return 'application/pdf';
        return 'image/jpeg';
      }

      function finish(val) {
        if (settled) return;
        settled = true;
        input.remove();
        if (cb) cb(val);
      }

      input.addEventListener('cancel', function() {
        finish(null);
      });

      input.addEventListener('change', function() {
        pickingStarted = true;
        var file = input.files && input.files[0];
        if (!file) { finish(null); return; }
        var fileName = file.name || 'national-id.jpg';
        var mime = inferMime(fileName, file.type);

        var reader = new FileReader();
        reader.onerror = function() {
          finish({ error: 'Could not read selected file.' });
        };
        reader.onload = function() {
          var rawDataUrl = String(reader.result || '');
          var isImage = mime.indexOf('image/') === 0 && mime !== 'image/svg+xml';
          if (isImage && (file.size > 1500 * 1024 || (mime !== 'image/jpeg' && mime !== 'image/png' && mime !== 'image/webp'))) {
            var img = new Image();
            img.onload = function() {
              try {
                var maxDim = 2048;
                var w = img.width || 1200;
                var h = img.height || 900;
                if (w > maxDim || h > maxDim) {
                  if (w >= h) { h = Math.round(h * (maxDim / w)); w = maxDim; }
                  else { w = Math.round(w * (maxDim / h)); h = maxDim; }
                }
                var canvas = document.createElement('canvas');
                canvas.width = w;
                canvas.height = h;
                var ctx = canvas.getContext('2d');
                ctx.drawImage(img, 0, 0, w, h);
                var jpegUrl = canvas.toDataURL('image/jpeg', 0.85);
                var stem = fileName.replace(/\\.[^.]+\$/, '') || 'national-id';
                finish({
                  fileName: stem + '.jpg',
                  contentType: 'image/jpeg',
                  dataUrl: jpegUrl
                });
              } catch (e) {
                finish({ fileName: fileName, contentType: mime, dataUrl: rawDataUrl });
              }
            };
            img.onerror = function() {
              finish({ fileName: fileName, contentType: mime, dataUrl: rawDataUrl });
            };
            img.src = rawDataUrl;
          } else {
            finish({ fileName: fileName, contentType: mime, dataUrl: rawDataUrl });
          }
        };
        reader.readAsDataURL(file);
      });

      window.addEventListener('focus', function onFocus() {
        setTimeout(function() {
          window.removeEventListener('focus', onFocus);
          if (!settled && !pickingStarted && (!input.files || input.files.length === 0)) {
            finish(null);
          }
        }, 1500);
      }, { once: true });

      input.click();
    })();
  ''');

  return completer.future;
}
