import 'dart:typed_data';

class PickedDocument {
  const PickedDocument({
    required this.fileName,
    required this.contentType,
    required this.bytes,
  });

  final String fileName;
  final String contentType;
  final Uint8List bytes;
}
