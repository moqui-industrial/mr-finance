"""Local encrypted records. Each purpose gets its own hardware credential."""

import json
import os
import tempfile
import warnings
from base64 import b64decode, b64encode
from getpass import GetPassWarning, getpass
from pathlib import Path

from cryptography.hazmat.primitives.ciphers.aead import AESGCM
from fido2.client import DefaultClientDataCollector, Fido2Client, UserInteraction
from fido2.hid import CtapHidDevice
from fido2.server import Fido2Server, reject_cross_origin
from fido2.webauthn import (
    AttestedCredentialData,
    PublicKeyCredentialRpEntity,
    PublicKeyCredentialUserEntity,
    UserVerificationRequirement,
)

HOME = Path.home() / ".local/share/mr-finance-private"
UV = UserVerificationRequirement.REQUIRED
warnings.simplefilter("error", GetPassWarning)


def encode(data):
    return b64encode(data).decode("ascii")


def decode(value):
    return b64decode(value, validate=True)


def pack(value):
    return json.dumps(value, allow_nan=False, separators=(",", ":")).encode()


def write(path, data, replace=False):
    with tempfile.NamedTemporaryFile(dir=path.parent, delete=False) as file:
        temp = Path(file.name)
        file.write(data)
        file.flush()
        os.fsync(file.fileno())
    try:
        if replace:
            os.replace(temp, path)
        else:
            os.link(temp, path)
    finally:
        temp.unlink(missing_ok=True)
    fd = os.open(path.parent, os.O_DIRECTORY)
    try:
        os.fsync(fd)
    finally:
        os.close(fd)


def seal(key, data, aad):
    nonce = os.urandom(12)
    return nonce + AESGCM(key).encrypt(nonce, data, aad)


def unseal(key, data, aad):
    return AESGCM(key).decrypt(data[:12], data[12:], aad)


class Prompt(UserInteraction):
    def request_pin(self, *args):
        return getpass("Security key PIN (local only) ")

    def prompt_up(self):
        print("Touch your security key.", flush=True)

    def request_uv(self, *args):
        print("Verify on your security key.", flush=True)
        return True


def authorize(name, handle=None):
    devices = list(CtapHidDevice.list_devices())
    if len(devices) != 1:
        raise SystemExit(
            "Connect one accessible USB FIDO2 key with PIN and hmac-secret support."
        )
    rp = "finance-" + name + ".invalid"
    server = Fido2Server(
        PublicKeyCredentialRpEntity(id=rp, name="Mr. Finance " + name),
        verify_top_origin=reject_cross_origin,
    )
    print("Authorize", name, flush=True)
    with devices[0] as device:
        client = Fido2Client(
            device, DefaultClientDataCollector("https://" + rp), Prompt()
        )
        if not handle:
            opts, state = server.register_begin(
                PublicKeyCredentialUserEntity(
                    id=os.urandom(32), name=name, display_name=name
                ),
                user_verification=UV,
                extensions={"prf": {}},
            )
            response = client.make_credential(opts.public_key)
            credential = server.register_complete(state, response).credential_data
            if not response.client_extension_results.prf.enabled:
                raise SystemExit("This security key lacks PRF support.")
            handle = {"id": encode(credential), "salt": encode(os.urandom(32))}
        credential = AttestedCredentialData(decode(handle["id"]))
        opts, state = server.authenticate_begin(
            [credential],
            user_verification=UV,
            extensions={"prf": {"eval": {"first": decode(handle["salt"])}}},
        )
        assertion = client.get_assertion(opts.public_key).get_response(0)
        server.authenticate_complete(state, [credential], assertion)
        return handle, assertion.client_extension_results.prf.results.first


class Record:
    def __init__(self, name, initial=None):
        self.path = HOME / name
        self.aad = b"MF1/" + name.encode()
        if initial is not None:
            if self.path.exists():
                raise FileExistsError()
            handle, wrapping = authorize(name)
            self.key = os.urandom(32)
            self.header = dict(handle, wrap=encode(seal(wrapping, self.key, self.aad)))
            self.save(initial, False)
        else:
            blob = json.loads(self.path.read_bytes())
            self.header = blob["header"]
            _, wrapping = authorize(name, self.header)
            self.key = unseal(wrapping, decode(self.header["wrap"]), self.aad)
            self.data = json.loads(unseal(self.key, decode(blob["body"]), self.aad))

    def save(self, data, replace=True):
        blob = dict(
            header=self.header, body=encode(seal(self.key, pack(data), self.aad))
        )
        write(self.path, pack(blob), replace)
        self.data = data
