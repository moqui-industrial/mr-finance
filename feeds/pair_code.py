"""Encode the one-use invitation locally. Never send it to a QR service."""
import ctypes as c


class QR(c.Structure):
    _fields_ = [("version", c.c_int), ("width", c.c_int), ("data", c.POINTER(c.c_ubyte))]


def render(invitation):
    lib = c.CDLL("libqrencode.so.4")
    encode = lib.QRcode_encodeString8bit
    encode.argtypes = [c.c_char_p, c.c_int, c.c_int]
    encode.restype = c.POINTER(QR)
    lib.QRcode_free.argtypes = [c.POINTER(QR)]
    lib.QRcode_free.restype = None
    code = encode(b"MRFINANCE1:" + invitation.encode("ascii"), 0, 0)
    if not code:
        raise OSError("QR encoding unavailable")
    try:
        n = code.contents.width
        data = code.contents.data

        def pixel(x, y):
            return data[y*n+x] & 1 if 0 <= x < n and 0 <= y < n else 0

        lines = []
        for y in range(-4, n+4, 2):
            row = "".join(" ▄▀█"[2*pixel(x, y)+pixel(x, y+1)] for x in range(-4, n+4))
            lines.append("\033[30;107m" + row + "\033[0m")
        return "\n".join(lines)
    finally:
        lib.QRcode_free(code)
