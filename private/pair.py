"""One pinned phone. Only public enrollment files and encrypted replicas leave the desktop."""

import hashlib
import json
import os
import subprocess
from pathlib import Path
from tempfile import TemporaryDirectory
from urllib.request import HTTPRedirectHandler, build_opener

from asn1crypto import core, parser
from cryptography import x509
from cryptography.hazmat.primitives import hashes
from cryptography.hazmat.primitives import serialization as ser
from cryptography.hazmat.primitives.asymmetric import ec, padding, rsa
from vault import decode, encode, pack, seal, write

PACKAGE = b"org.moqui.finance.privatebooks"
SIGNER = bytes.fromhex(
    "e8bbfa0c123549331aa8ac95e02b2e7bca952d08db149379604bdc83328f2a94"
)
OID = x509.ObjectIdentifier("1.3.6.1.4.1.11129.2.1.17")
ROOTS = Path(__file__).with_name("roots.pem")


def check(ok):
    if not ok:
        raise ValueError("Invalid enrollment")


class FixedHost(HTTPRedirectHandler):
    def redirect_request(self, *args):
        raise ValueError()


def revocations():
    url = "https://android.googleapis.com/attestation/status"
    with build_opener(FixedHost()).open(url, timeout=20) as response:
        return {int(serial, 16) for serial in json.load(response)["entries"]}


def tags(sequence):
    result = {}
    data = sequence.contents
    while data:
        cls, method, tag, header, body, trailer = parser.parse(data)
        check(cls == 2 and method == 1 and tag not in result and not trailer)
        result[tag] = body
        data = data[len(header) + len(body) :]
    return result


def verify_policy(raw, challenge):
    desc = core.Sequence.load(raw, strict=True)
    check(len(desc) == 8 and desc[1].contents == desc[3].contents == b"\x02")
    check(desc[4].native == challenge)
    software, hardware = tags(desc[6]), tags(desc[7])
    check(503 not in hardware and 505 not in hardware)
    check(core.Integer.load(hardware[504]).native == 2)
    check(core.Integer.load(hardware[702]).native == 0)
    boot = core.Sequence.load(hardware[704])
    check(boot[1].native is True and boot[2].contents == b"\x00")
    app = core.Sequence.load(core.OctetString.load(software[709]).native)
    packages = core.SetOf.load(app[0].dump(), spec=core.Sequence)
    signers = core.SetOf.load(app[1].dump(), spec=core.OctetString)
    check(len(packages) == len(signers) == 1)
    check(packages[0][0].native == PACKAGE and signers[0].native == SIGNER)


def attest(chain, challenge):
    check(2 <= len(chain) <= 10)
    certs = [x509.load_der_x509_certificate(decode(c)) for c in chain]
    # Reject an appended leaf or a second attestation on the path.
    for child, parent in zip(certs, certs[1:]):
        child.verify_directly_issued_by(parent)
        check(all(ext.oid != OID for ext in parent.extensions))
    check(certs[-1].public_bytes(ser.PEM) in ROOTS.read_bytes())
    pem = b"".join(c.public_bytes(ser.PEM) for c in certs[1:])
    with TemporaryDirectory() as tmp:
        ca = Path(tmp) / "chain.pem"
        ca.write_bytes(pem)
        subprocess.run(
            ["openssl", "verify", "-trusted", str(ROOTS), "-untrusted", str(ca)],
            input=certs[0].public_bytes(ser.PEM),
            check=True,
            capture_output=True,
        )
    blocked = revocations()
    check(all(c.serial_number not in blocked for c in certs))
    verify_policy(certs[0].extensions.get_extension_for_oid(OID).value.value, challenge)
    key = certs[0].public_key()
    check(isinstance(key, rsa.RSAPublicKey) and key.key_size == 2048)
    return key.public_bytes(ser.Encoding.DER, ser.PublicFormat.SubjectPublicKeyInfo)


def invite(record, path):
    key = ec.generate_private_key(ec.SECP256R1())
    public = key.public_key().public_bytes(
        ser.Encoding.DER, ser.PublicFormat.SubjectPublicKeyInfo
    )
    private = key.private_bytes(
        ser.Encoding.DER, ser.PrivateFormat.PKCS8, ser.NoEncryption()
    )
    request = dict(desktop=encode(public), challenge=encode(os.urandom(32)))
    record.save(dict(record.data, invitation=dict(request, private=encode(private))))
    write(path, pack(request))
    print(
        "Match this desktop fingerprint on the phone",
        hashlib.sha256(public).hexdigest(),
    )


def accept(record, path):
    check(path.stat().st_size <= 131072)
    data = record.data.copy()
    request = data.pop("invitation")
    phone = attest(json.loads(path.read_bytes())["chain"], decode(request["challenge"]))
    fingerprint = hashlib.sha256(phone).hexdigest()
    print("Phone fingerprint", fingerprint)
    check(
        input(
            "Compare all digits on the phone. Type PAIR to replace the current peer. "
        )
        == "PAIR"
    )
    record.save(
        dict(
            data,
            peer=dict(
                private=request["private"],
                phone=encode(phone),
                previous="0" * 64,
                sequence=0,
            ),
        )
    )


def envelope(peer, view):
    public = ser.load_der_public_key(decode(peer["phone"]))
    signer = ser.load_der_private_key(decode(peer["private"]), None)
    key = os.urandom(32)
    wrapped = public.encrypt(
        key,
        padding.OAEP(
            mgf=padding.MGF1(hashes.SHA1()), algorithm=hashes.SHA256(), label=None
        ),
    )
    header = ("MF1\n%d\n%s\n" % (peer["sequence"] + 1, peer["previous"])).encode()
    payload = header + wrapped + seal(key, pack(view), header)
    signature = signer.sign(payload, ec.ECDSA(hashes.SHA256()))
    return signature + payload


def export(record, view, path):
    peer = record.data["peer"]
    packet = envelope(peer, view)
    check(len(packet) <= 32 * 1024 * 1024)
    write(path, packet)
    updated = dict(
        peer, previous=hashlib.sha256(packet).hexdigest(), sequence=peer["sequence"] + 1
    )
    record.save(dict(record.data, peer=updated))
    print("Import each snapshot in order. Keep this file until the phone accepts it.")
