#!/usr/bin/env python3
"""Private Linux presentation packages compatible with the Windows portable reader."""
import argparse
import base64
from contextlib import contextmanager
import ctypes
from datetime import datetime, timedelta, timezone
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import stat
import sys
import zipfile

NAMES = ("database.dump", "manifest.json", "restore-secrets.json")
DATABASE = "mkoperation_staging"
FORMAT = "UNIFEF-PORTABLE-1"
MAX_DUMP = 1099511627776
MAX_METADATA = 131072
CHUNK = 1024 * 1024
RESERVE = 16 * 1024 * 1024
META_CREDENTIALS = {
    "MKOP_META_TOKEN_KEY": "TokenKey",
    "MKOP_META_INSTAGRAM_APP_ID": "InstagramAppId",
    "MKOP_META_INSTAGRAM_APP_SECRET": "InstagramAppSecret",
    "MKOP_META_GRAPH_VERSION": "GraphVersion",
}
META_ALLOWED_USERNAMES = "curso.sistemas,instituicaofef"
META_FIELDS = frozenset({"MfaEncryptionKey", "AllowedUsernames", *META_CREDENTIALS.values()})
MAX_META_CREDENTIAL = 4096


def _is_link(info):
    return stat.S_ISLNK(info.st_mode) or bool(
        getattr(info, "st_file_attributes", 0)
        & getattr(stat, "FILE_ATTRIBUTE_REPARSE_POINT", 0)
    )


def _checked_path(path):
    result = Path(os.path.abspath(os.fspath(path)))
    for parent in reversed(result.parents):
        info = parent.lstat()
        if _is_link(info) or not stat.S_ISDIR(info.st_mode):
            raise ValueError("Invalid directory")
    return result


@contextmanager
def _regular_file(path):
    path = _checked_path(path)
    before = path.lstat()
    if _is_link(before) or not stat.S_ISREG(before.st_mode):
        raise ValueError("Invalid input")
    flags = os.O_RDONLY | getattr(os, "O_BINARY", 0) | getattr(os, "O_NOFOLLOW", 0)
    descriptor = os.open(path, flags)
    try:
        current = os.fstat(descriptor)
        if not stat.S_ISREG(current.st_mode) or not os.path.samestat(before, current):
            raise ValueError("Input changed")
        with os.fdopen(descriptor, "rb") as source:
            descriptor = None
            yield source
    finally:
        if descriptor is not None:
            os.close(descriptor)


def _windows_private_descriptor(path):
    # Create with an owner-only protected DACL, before any plaintext is written.
    # chmod(0600) alone does not establish a private Windows ACL.
    from ctypes import wintypes
    import msvcrt

    kernel = ctypes.WinDLL("kernel32", use_last_error=True)
    security = ctypes.WinDLL("advapi32", use_last_error=True)
    kernel.GetCurrentProcess.restype = wintypes.HANDLE
    kernel.CloseHandle.argtypes = [wintypes.HANDLE]
    kernel.LocalFree.argtypes = [ctypes.c_void_p]
    kernel.LocalFree.restype = ctypes.c_void_p
    security.OpenProcessToken.argtypes = [wintypes.HANDLE, wintypes.DWORD, ctypes.POINTER(wintypes.HANDLE)]
    security.GetTokenInformation.argtypes = [wintypes.HANDLE, wintypes.DWORD, ctypes.c_void_p, wintypes.DWORD, ctypes.POINTER(wintypes.DWORD)]
    security.ConvertSidToStringSidW.argtypes = [ctypes.c_void_p, ctypes.POINTER(wintypes.LPWSTR)]
    security.ConvertStringSecurityDescriptorToSecurityDescriptorW.argtypes = [wintypes.LPCWSTR, wintypes.DWORD, ctypes.POINTER(ctypes.c_void_p), ctypes.POINTER(wintypes.DWORD)]

    class SidAndAttributes(ctypes.Structure):
        _fields_ = [("Sid", ctypes.c_void_p), ("Attributes", wintypes.DWORD)]

    class SecurityAttributes(ctypes.Structure):
        _fields_ = [("nLength", wintypes.DWORD), ("lpSecurityDescriptor", ctypes.c_void_p), ("bInheritHandle", wintypes.BOOL)]

    token = wintypes.HANDLE()
    sid_text = wintypes.LPWSTR()
    descriptor = ctypes.c_void_p()
    handle = None
    invalid_handle = ctypes.c_void_p(-1).value
    try:
        if not security.OpenProcessToken(kernel.GetCurrentProcess(), 0x0008, ctypes.byref(token)):
            raise ctypes.WinError(ctypes.get_last_error())
        needed = wintypes.DWORD()
        security.GetTokenInformation(token, 1, None, 0, ctypes.byref(needed))
        if not needed.value:
            raise OSError("Token unavailable")
        buffer = ctypes.create_string_buffer(needed.value)
        if not security.GetTokenInformation(token, 1, buffer, needed, ctypes.byref(needed)):
            raise ctypes.WinError(ctypes.get_last_error())
        sid = ctypes.cast(buffer, ctypes.POINTER(SidAndAttributes)).contents.Sid
        if not security.ConvertSidToStringSidW(sid, ctypes.byref(sid_text)):
            raise ctypes.WinError(ctypes.get_last_error())
        sddl = "D:P(A;;FA;;;" + sid_text.value + ")"
        if not security.ConvertStringSecurityDescriptorToSecurityDescriptorW(sddl, 1, ctypes.byref(descriptor), None):
            raise ctypes.WinError(ctypes.get_last_error())
        attributes = SecurityAttributes(ctypes.sizeof(SecurityAttributes), descriptor, False)
        kernel.CreateFileW.argtypes = [wintypes.LPCWSTR, wintypes.DWORD, wintypes.DWORD,
                                      ctypes.POINTER(SecurityAttributes), wintypes.DWORD, wintypes.DWORD, wintypes.HANDLE]
        kernel.CreateFileW.restype = wintypes.HANDLE
        handle = kernel.CreateFileW(str(path), 0xC0000000, 0, ctypes.byref(attributes), 1, 0x00200080, None)
        if handle == invalid_handle:
            handle = None
            raise ctypes.WinError(ctypes.get_last_error())
        result = msvcrt.open_osfhandle(handle, os.O_RDWR | os.O_BINARY)
        handle = None  # The Python descriptor now owns the handle.
        return result
    finally:
        if handle is not None:
            kernel.CloseHandle(handle)
        if descriptor.value:
            kernel.LocalFree(descriptor)
        if sid_text:
            kernel.LocalFree(ctypes.cast(sid_text, ctypes.c_void_p))
        if token:
            kernel.CloseHandle(token)


def _windows_assert_private_input(source):
    """Check the opened file's protected DACL, not chmod's Windows mode emulation."""
    from ctypes import wintypes
    import msvcrt

    kernel = ctypes.WinDLL("kernel32", use_last_error=True)
    security = ctypes.WinDLL("advapi32", use_last_error=True)
    kernel.GetCurrentProcess.restype = wintypes.HANDLE
    kernel.CloseHandle.argtypes = [wintypes.HANDLE]
    kernel.LocalFree.argtypes = [ctypes.c_void_p]
    security.OpenProcessToken.argtypes = [wintypes.HANDLE, wintypes.DWORD, ctypes.POINTER(wintypes.HANDLE)]
    security.GetTokenInformation.argtypes = [wintypes.HANDLE, wintypes.DWORD, ctypes.c_void_p, wintypes.DWORD, ctypes.POINTER(wintypes.DWORD)]
    security.GetSecurityInfo.argtypes = [wintypes.HANDLE, ctypes.c_int, wintypes.DWORD, ctypes.c_void_p,
        ctypes.c_void_p, ctypes.POINTER(ctypes.c_void_p), ctypes.c_void_p, ctypes.POINTER(ctypes.c_void_p)]
    security.GetSecurityInfo.restype = wintypes.DWORD
    security.GetSecurityDescriptorControl.argtypes = [ctypes.c_void_p, ctypes.POINTER(wintypes.WORD), ctypes.POINTER(wintypes.DWORD)]
    security.GetAclInformation.argtypes = [ctypes.c_void_p, ctypes.c_void_p, wintypes.DWORD, wintypes.DWORD]
    security.GetAce.argtypes = [ctypes.c_void_p, wintypes.DWORD, ctypes.POINTER(ctypes.c_void_p)]
    security.EqualSid.argtypes = [ctypes.c_void_p, ctypes.c_void_p]

    class SidAndAttributes(ctypes.Structure):
        _fields_ = [("Sid", ctypes.c_void_p), ("Attributes", wintypes.DWORD)]

    class AclSizeInformation(ctypes.Structure):
        _fields_ = [("AceCount", wintypes.DWORD), ("AclBytesInUse", wintypes.DWORD), ("AclBytesFree", wintypes.DWORD)]

    token = wintypes.HANDLE()
    descriptor = ctypes.c_void_p()
    acl = ctypes.c_void_p()
    try:
        if not security.OpenProcessToken(kernel.GetCurrentProcess(), 0x0008, ctypes.byref(token)):
            raise ValueError("Private credential required")
        needed = wintypes.DWORD()
        security.GetTokenInformation(token, 1, None, 0, ctypes.byref(needed))
        if not needed.value:
            raise ValueError("Private credential required")
        user = ctypes.create_string_buffer(needed.value)
        if not security.GetTokenInformation(token, 1, user, needed, ctypes.byref(needed)):
            raise ValueError("Private credential required")
        sid = ctypes.cast(user, ctypes.POINTER(SidAndAttributes)).contents.Sid
        handle = wintypes.HANDLE(msvcrt.get_osfhandle(source.fileno()))
        if security.GetSecurityInfo(handle, 1, 4, None, None, ctypes.byref(acl), None, ctypes.byref(descriptor)) != 0 or not acl.value:
            raise ValueError("Private credential required")
        control, revision = wintypes.WORD(), wintypes.DWORD()
        if not security.GetSecurityDescriptorControl(descriptor, ctypes.byref(control), ctypes.byref(revision)) or not control.value & 0x1000:
            raise ValueError("Private credential required")
        size = AclSizeInformation()
        if not security.GetAclInformation(acl, ctypes.byref(size), ctypes.sizeof(size), 2) or not 1 <= size.AceCount <= 64:
            raise ValueError("Private credential required")
        for position in range(size.AceCount):
            ace = ctypes.c_void_p()
            if not security.GetAce(acl, position, ctypes.byref(ace)):
                raise ValueError("Private credential required")
            if ctypes.c_ubyte.from_address(ace.value).value != 0 or ctypes.c_ushort.from_address(ace.value + 2).value < 16:
                raise ValueError("Private credential required")
            if not security.EqualSid(sid, ctypes.c_void_p(ace.value + 8)):
                raise ValueError("Private credential required")
    finally:
        if descriptor.value:
            kernel.LocalFree(descriptor)
        if token:
            kernel.CloseHandle(token)


def _assert_private_input(source):
    if os.name == "nt":
        _windows_assert_private_input(source)
    else:
        info = os.fstat(source.fileno())
        if info.st_uid != os.geteuid() or info.st_mode & 0o077:
            raise ValueError("Private credential required")


@contextmanager
def _new_private_file(path):
    path = _checked_path(path)
    if os.name == "nt":
        descriptor = _windows_private_descriptor(path)
    else:
        flags = os.O_RDWR | os.O_CREAT | os.O_EXCL | getattr(os, "O_NOFOLLOW", 0)
        descriptor = os.open(path, flags, 0o600)
    created = os.fstat(descriptor)
    success = False
    try:
        with os.fdopen(descriptor, "w+b") as output:
            descriptor = None
            yield output
            output.flush()
            os.fsync(output.fileno())
        success = True
    finally:
        if descriptor is not None:
            os.close(descriptor)
        if not success:
            try:
                current = path.lstat()
                if not _is_link(current) and os.path.samestat(created, current):
                    path.unlink()
            except FileNotFoundError:
                pass


def _space(path, size):
    if shutil.disk_usage(_checked_path(path).parent).free < size + RESERVE:
        raise ValueError("Insufficient space")


def _mfa(value):
    if not isinstance(value, str):
        raise ValueError("Invalid key")
    raw = base64.b64decode(value, validate=True)
    if len(raw) != 32:
        raise ValueError("Invalid key size")
    return base64.b64encode(raw).decode("ascii")


def _validate_recovery_secrets(value):
    if not isinstance(value, dict) or set(value) not in ({"MfaEncryptionKey"}, META_FIELDS):
        raise ValueError("Invalid recovery secrets")
    _mfa(value["MfaEncryptionKey"])
    if set(value) == {"MfaEncryptionKey"}:
        return
    _mfa(value["TokenKey"])
    app_id = value["InstagramAppId"]
    secret = value["InstagramAppSecret"]
    version = value["GraphVersion"]
    if not isinstance(app_id, str) or re.fullmatch(r"[0-9]{1,100}", app_id) is None:
        raise ValueError("Invalid recovery secrets")
    if not isinstance(secret, str) or not 1 <= len(secret.encode("utf-8")) <= 1024 or any(
        character.isspace() or ord(character) < 32 or ord(character) == 127 for character in secret
    ):
        raise ValueError("Invalid recovery secrets")
    if not isinstance(version, str) or len(version) > 100 or re.fullmatch(r"v[0-9]+\.[0-9]+", version) is None:
        raise ValueError("Invalid recovery secrets")
    if value["AllowedUsernames"] != META_ALLOWED_USERNAMES:
        raise ValueError("Invalid recovery secrets")


def _read_meta_credentials(directory):
    directory = _checked_path(directory)
    info = directory.lstat()
    if _is_link(info) or not stat.S_ISDIR(info.st_mode):
        raise ValueError("Invalid credential directory")
    values = {}
    # Deliberately do not enumerate the directory or read unrelated credentials.
    for filename, field in META_CREDENTIALS.items():
        with _regular_file(directory / filename) as source:
            _assert_private_input(source)
            raw = source.read(MAX_META_CREDENTIAL + 1)
        if not raw or len(raw) > MAX_META_CREDENTIAL:
            raise ValueError("Invalid recovery secrets")
        value = raw.decode("utf-8")
        values[field] = _mfa(value.strip()) if field == "TokenKey" else value
    values["AllowedUsernames"] = META_ALLOWED_USERNAMES
    return values


def _json_bytes(value):
    return json.dumps(value, ensure_ascii=False, separators=(",", ":")).encode("utf-8")


def _unique_pairs(pairs):
    result = {}
    for key, value in pairs:
        if key in result:
            raise ValueError("Duplicate JSON property")
        result[key] = value
    return result


def _json(value):
    return json.loads(value.decode("utf-8-sig"), object_pairs_hook=_unique_pairs)


def _entry(name):
    entry = zipfile.ZipInfo(name)
    entry.create_system = 3
    entry.external_attr = (stat.S_IFREG | 0o600) << 16
    entry.compress_type = zipfile.ZIP_STORED
    return entry


def pack(dump, mfa_file, output, meta_credentials=None):
    with _regular_file(mfa_file) as source:
        encoded_key = source.read(MAX_METADATA + 1)
    if not encoded_key or len(encoded_key) > MAX_METADATA:
        raise ValueError("Invalid key file")
    key = _mfa(encoded_key.decode("ascii").strip())
    recovery = {"MfaEncryptionKey": key}
    if meta_credentials is not None:
        recovery.update(_read_meta_credentials(meta_credentials))
    _validate_recovery_secrets(recovery)
    with _regular_file(dump) as source:
        expected = os.fstat(source.fileno()).st_size
        if not 1 <= expected <= MAX_DUMP:
            raise ValueError("Invalid dump size")
        _space(output, expected + 2 * MAX_METADATA)
        with _new_private_file(output) as target:
            with zipfile.ZipFile(target, "w", allowZip64=True) as archive:
                digest = hashlib.sha256()
                length = 0
                with archive.open(_entry("database.dump"), "w", force_zip64=True) as destination:
                    while data := source.read(CHUNK):
                        length += len(data)
                        if length > expected or length > MAX_DUMP:
                            raise ValueError("Dump changed")
                        digest.update(data)
                        destination.write(data)
                if length != expected:
                    raise ValueError("Dump changed")
                manifest = {"format": FORMAT, "databaseName": DATABASE,
                            "createdAt": datetime.now(timezone.utc).isoformat(timespec="seconds").replace("+00:00", "Z"),
                            "dumpSha256": digest.hexdigest()}
                archive.writestr(_entry("manifest.json"), _json_bytes(manifest))
                archive.writestr(_entry("restore-secrets.json"), _json_bytes(recovery))


def _metadata(archive, name):
    with archive.open(name) as source:
        value = source.read(MAX_METADATA + 1)
    if not value or len(value) > MAX_METADATA:
        raise ValueError("Invalid metadata size")
    return _json(value)


def _manifest(value):
    if not isinstance(value, dict) or value.get("format") != FORMAT or value.get("databaseName") != DATABASE:
        raise ValueError("Invalid manifest")
    digest = value.get("dumpSha256")
    created = value.get("createdAt")
    if not isinstance(digest, str) or re.fullmatch(r"[A-Fa-f0-9]{64}", digest) is None or not isinstance(created, str):
        raise ValueError("Invalid manifest fields")
    instant = datetime.fromisoformat(created)
    if instant.tzinfo is None or instant.utcoffset() != timedelta(0):
        raise ValueError("Manifest timestamp must be UTC")
    return digest.lower()


def verify(archive_path, dump_output):
    with _regular_file(archive_path) as source:
        with zipfile.ZipFile(source, "r") as archive:
            entries = archive.infolist()
            names = [entry.filename for entry in entries]
            if len(entries) != 3 or len(set(names)) != 3 or set(names) != set(NAMES):
                raise ValueError("Unexpected entries")
            for entry in entries:
                limit = MAX_DUMP if entry.filename == "database.dump" else MAX_METADATA
                kind = stat.S_IFMT(entry.external_attr >> 16)
                if not 1 <= entry.file_size <= limit or entry.is_dir() or kind not in (0, stat.S_IFREG):
                    raise ValueError("Invalid archive entry")
                if entry.flag_bits & 1 or entry.compress_type not in (zipfile.ZIP_STORED, zipfile.ZIP_DEFLATED):
                    raise ValueError("Unsupported archive entry")
            expected = _manifest(_metadata(archive, "manifest.json"))
            secrets = _metadata(archive, "restore-secrets.json")
            _validate_recovery_secrets(secrets)
            dump_size = archive.getinfo("database.dump").file_size
            _space(dump_output, dump_size)
            with _new_private_file(dump_output) as target:
                digest = hashlib.sha256()
                length = 0
                with archive.open("database.dump") as dump:
                    while data := dump.read(CHUNK):
                        length += len(data)
                        if length > dump_size or length > MAX_DUMP:
                            raise ValueError("Dump too large")
                        digest.update(data)
                        target.write(data)
                if length != dump_size or digest.hexdigest() != expected:
                    raise ValueError("Dump integrity mismatch")


class QuietParser(argparse.ArgumentParser):
    def error(self, message):
        self.exit(2, "Comando de pacote portavel invalido. Use --help.\n")


def main(argv=None):
    parser = QuietParser(description="Pacote privado da apresentacao Linux; nao imprime chaves.")
    actions = parser.add_subparsers(dest="action", required=True, parser_class=QuietParser)
    create = actions.add_parser("pack")
    create.add_argument("--dump", required=True)
    create.add_argument("--mfa-file", required=True)
    create.add_argument("--output", required=True)
    create.add_argument("--meta-credentials")
    check = actions.add_parser("verify")
    check.add_argument("--zip", required=True)
    check.add_argument("--dump-output", required=True)
    args = parser.parse_args(argv)
    try:
        if args.action == "pack":
            pack(args.dump, args.mfa_file, args.output, args.meta_credentials)
            print("UNIFEF_PORTABLE_PACKAGE_PACKED_OK")
        else:
            verify(args.zip, args.dump_output)
            print("UNIFEF_PORTABLE_PACKAGE_VERIFIED_OK")
        return 0
    except KeyboardInterrupt:
        print("Operacao interrompida. Nenhum arquivo existente foi substituido.", file=sys.stderr)
        return 130
    except Exception:
        print("Pacote invalido ou destino indisponivel. Nenhum arquivo existente foi substituido.", file=sys.stderr)
        return 1


if __name__ == "__main__":
    sys.exit(main())
