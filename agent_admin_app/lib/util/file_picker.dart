import 'file_picker_types.dart';
import 'file_picker_stub.dart'
    if (dart.library.js_interop) 'file_picker_web.dart' as impl;

export 'file_picker_types.dart';

Future<PickedDocument?> pickIdDocument() => impl.pickIdDocument();
