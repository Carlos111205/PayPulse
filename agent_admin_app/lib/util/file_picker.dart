import 'file_picker_types.dart';
import 'file_picker_stub.dart'
    if (dart.library.js_interop) 'file_picker_web.dart'
    if (dart.library.io) 'file_picker_io.dart' as impl;

export 'file_picker_types.dart';

Future<PickedDocument?> pickIdDocument() => impl.pickIdDocument();
