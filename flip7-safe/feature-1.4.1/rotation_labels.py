"""Update the seven rotation labels in the exported 1.4 UTF-8 resource string pool."""
from hashlib import sha256
import struct


BASE_TABLE = "51fda98925aad5e56892f4b0721e17abade50c8566fa43cd81c916467d898e9f"
LABELS = (
    (13, "Choose an orientation or turn the panel using its rotate button.",
         "Choose a direction or use the button to rotate the cover screen."),
    (69, "Rotate cover panel 90° clockwise", "Turn cover screen 90° clockwise"),
    (70, "Rotate panel left", "Rotate cover left"),
    (71, "Rotate panel right", "Rotate cover right"),
    (150, "外屏面板顺时针旋转 90°", "外屏顺时针旋转 90°"),
    (228, "面板向右旋转", "外屏向右旋转"),
    (229, "面板向左旋转", "外屏向左旋转"),
)


def entry(text):
    # ResStringPool's UTF-8 format carries both the UTF-16 and byte lengths.
    utf8 = text.encode("utf-8")
    units = len(text.encode("utf-16-le")) // 2
    if units >= 128 or len(utf8) >= 128:
        raise ValueError("Rotation label exceeds the original one-byte length fields")
    return bytes((units, len(utf8))) + utf8 + b"\0"


def update(data: bytes) -> bytes:
    if sha256(data).hexdigest() != BASE_TABLE:
        raise ValueError("Unexpected baseline resources.arsc")
    _, pool_offset = struct.unpack_from("<HH", data)
    pool_type, header_size, _, count, styles, flags, strings_start, _ = struct.unpack_from(
        "<HH6I", data, pool_offset
    )
    if (pool_type, styles, flags) != (1, 0, 0x100):
        raise ValueError("Unexpected global string pool layout")
    offsets = struct.unpack_from(f"<{count}I", data, pool_offset + header_size)
    result = bytearray(data)
    for index, original, replacement in LABELS:
        offset = pool_offset + strings_start + offsets[index]
        old, new = entry(original), entry(replacement)
        if len(new) > len(old) or not data.startswith(old, offset):
            raise ValueError(f"Unexpected string pool entry at index {index}")
        # Keep every offset intact and clear any bytes left beyond the new terminator.
        result[offset:offset + len(old)] = new.ljust(len(old), b"\0")
    return bytes(result)
