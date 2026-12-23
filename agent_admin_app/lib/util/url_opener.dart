import 'url_opener_stub.dart'
    if (dart.library.js_interop) 'url_opener_web.dart'
    if (dart.library.io) 'url_opener_io.dart' as impl;

Future<bool> openExternalUrl(String url) async => await impl.openExternalUrl(url);
