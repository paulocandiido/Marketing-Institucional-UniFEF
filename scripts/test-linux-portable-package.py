"""Synthetic ZIP and filesystem checks; never reads real backups or credentials."""
import base64
import csv
import ctypes
import hashlib
import importlib.util
import json
import os
from pathlib import Path
import stat
import subprocess
import sys
import tempfile
import unittest
from unittest import mock
import warnings
import zipfile

MODULE = Path(__file__).resolve().parents[1] / "deployment/linux/portable-package.py"
spec = importlib.util.spec_from_file_location("linux_portable_package", MODULE)
portable = importlib.util.module_from_spec(spec)
spec.loader.exec_module(portable)


class PortablePackageTest(unittest.TestCase):
    def setUp(self):
        self.directory = tempfile.TemporaryDirectory(prefix="unifef-portable-synthetic-")
        self.root = Path(self.directory.name)
        self.dump = self.root / "source.dump"
        self.payload = bytes(range(256)) * 6000
        self.dump.write_bytes(self.payload)
        self.key = base64.b64encode(bytes(range(32))).decode("ascii")
        self.mfa = self.root / "synthetic.key"
        self.mfa.write_text(self.key + "\n", encoding="ascii")
        self.archive = self.root / "package.zip"
        self.output = self.root / "recovered.dump"

    def tearDown(self):
        self.directory.cleanup()

    def pack(self):
        portable.pack(self.dump, self.mfa, self.archive)

    def meta_values(self):
        return {"MKOP_META_TOKEN_KEY": base64.b64encode(bytes(reversed(range(32)))).decode("ascii"),
                "MKOP_META_INSTAGRAM_APP_ID": "1234567890123456",
                "MKOP_META_INSTAGRAM_APP_SECRET": "synthetic-meta-secret-A9-only-fixture",
                "MKOP_META_GRAPH_VERSION": "v24.0"}

    def meta_secrets(self):
        values = self.meta_values()
        return {"MfaEncryptionKey": self.key, "AllowedUsernames": "curso.sistemas,instituicaofef",
                **{field: values[filename] for filename, field in portable.META_CREDENTIALS.items()}}

    def new_meta(self, name="meta", values=None):
        directory = self.root / name
        directory.mkdir()
        for filename, value in (self.meta_values() if values is None else values).items():
            with portable._new_private_file(directory / filename) as target:
                target.write(value.encode("utf-8"))
        return directory

    def rewrite(self, mutate):
        self.pack()
        with zipfile.ZipFile(self.archive) as source:
            entries = [(entry.filename, source.read(entry)) for entry in source.infolist()]
        self.archive.unlink()
        with warnings.catch_warnings():
            warnings.simplefilter("ignore", UserWarning)
            with zipfile.ZipFile(self.archive, "w") as target:
                for name, payload in mutate(entries):
                    target.writestr(name, payload)

    def rejected(self):
        with self.assertRaises(Exception):
            portable.verify(self.archive, self.output)
        self.assertFalse(self.output.exists())

    def test_round_trip_and_contract(self):
        self.pack()
        with zipfile.ZipFile(self.archive) as source:
            self.assertEqual(source.namelist(), list(portable.NAMES))
            manifest = json.loads(source.read("manifest.json"))
            self.assertEqual(manifest["format"], "UNIFEF-PORTABLE-1")
            self.assertEqual(manifest["databaseName"], "mkoperation_staging")
            self.assertTrue(manifest["createdAt"].endswith("Z"))
            self.assertEqual(manifest["dumpSha256"], hashlib.sha256(self.payload).hexdigest())
            self.assertEqual(json.loads(source.read("restore-secrets.json")), {"MfaEncryptionKey": self.key})
        portable.verify(self.archive, self.output)
        self.assertEqual(self.output.read_bytes(), self.payload)
        self.assertEqual(set(path.name for path in self.root.iterdir()),
                         {"source.dump", "synthetic.key", "package.zip", "recovered.dump"})

    def test_hash_mismatch_removes_partial_output(self):
        self.rewrite(lambda entries: [(name, b"different" if name == "database.dump" else value) for name, value in entries])
        self.rejected()

    def test_additional_entry_is_rejected(self):
        self.rewrite(lambda entries: entries + [("unexpected.json", b"{}")])
        self.rejected()

    def test_missing_entry_is_rejected(self):
        self.rewrite(lambda entries: entries[:2])
        self.rejected()

    def test_duplicate_entry_is_rejected(self):
        self.rewrite(lambda entries: [entries[0], entries[1], entries[1]])
        self.rejected()

    def test_traversal_is_rejected(self):
        self.rewrite(lambda entries: [entries[0], entries[1], ("../escape.json", entries[2][1])])
        self.rejected()
        self.assertFalse((self.root.parent / "escape.json").exists())

    def test_wrong_database_and_invalid_timestamp_are_rejected(self):
        for name, value in [("databaseName", "mkoperation"), ("createdAt", "2026-11-07T12:00:00"),
                            ("dumpSha256", 12), ("format", "other")]:
            with self.subTest(name=name):
                if self.archive.exists():
                    self.archive.unlink()
                def mutate(entries):
                    result = []
                    for entry_name, payload in entries:
                        if entry_name == "manifest.json":
                            data = json.loads(payload); data[name] = value
                            payload = json.dumps(data).encode("utf-8")
                        result.append((entry_name, payload))
                    return result
                self.rewrite(mutate)
                self.rejected()

    def test_wrong_missing_or_additional_mfa_fields_are_rejected(self):
        for secret in [{}, {"MfaEncryptionKey": "invalid"},
                       {"MfaEncryptionKey": base64.b64encode(b"short").decode()},
                       {"MfaEncryptionKey": 12}, {"MfaEncryptionKey": self.key, "TokenKey": self.key}]:
            with self.subTest(kind=type(secret).__name__):
                if self.archive.exists():
                    self.archive.unlink()
                self.rewrite(lambda entries: [(name, json.dumps(secret).encode() if name == "restore-secrets.json" else value)
                                               for name, value in entries])
                self.rejected()

    def test_existing_output_and_existing_archive_are_preserved(self):
        self.pack()
        self.output.write_bytes(b"preserve-output")
        before = self.archive.read_bytes()
        with self.assertRaises(Exception):
            portable.verify(self.archive, self.output)
        self.assertEqual(self.output.read_bytes(), b"preserve-output")
        with self.assertRaises(Exception):
            self.pack()
        self.assertEqual(self.archive.read_bytes(), before)

    def test_symlink_and_reparse_parent_are_rejected_before_creation(self):
        # Simulate the native lstat result without requiring symlink privileges.
        original = Path.lstat
        symlink_info = type("LinkInfo", (), {"st_mode": stat.S_IFLNK | 0o777})()
        def linked(path):
            return symlink_info if path == self.mfa else original(path)
        with mock.patch.object(Path, "lstat", linked):
            with self.assertRaises(Exception):
                self.pack()
        self.assertFalse(self.archive.exists())
        def linked_parent(path):
            return symlink_info if path == self.root else original(path)
        with mock.patch.object(Path, "lstat", linked_parent):
            with self.assertRaises(Exception):
                portable.pack(self.dump, self.mfa, self.archive)
        self.assertFalse(self.archive.exists())
        if os.name == "nt":
            info = type("ReparseInfo", (), {"st_mode": stat.S_IFDIR | 0o700,
                                          "st_file_attributes": stat.FILE_ATTRIBUTE_REPARSE_POINT})()
            self.assertTrue(portable._is_link(info))

    def test_invalid_key_and_empty_dump_create_no_package(self):
        self.mfa.write_text("not-base64", encoding="ascii")
        with self.assertRaises(Exception):
            self.pack()
        self.assertFalse(self.archive.exists())
        self.mfa.write_text(self.key, encoding="ascii")
        self.dump.write_bytes(b"")
        with self.assertRaises(Exception):
            self.pack()
        self.assertFalse(self.archive.exists())

    def test_symlink_archive_entry_is_rejected(self):
        self.pack()
        with zipfile.ZipFile(self.archive) as source:
            entries = [(entry.filename, source.read(entry)) for entry in source.infolist()]
        self.archive.unlink()
        with zipfile.ZipFile(self.archive, "w") as target:
            for name, value in entries:
                info = zipfile.ZipInfo(name)
                info.create_system = 3
                info.external_attr = (stat.S_IFLNK | 0o777) << 16
                target.writestr(info, value)
        self.rejected()

    def test_metadata_limit_and_duplicate_json_property_are_rejected(self):
        self.rewrite(lambda entries: [(name, b" " * (portable.MAX_METADATA + 1) if name == "manifest.json" else value)
                                      for name, value in entries])
        self.rejected()
        self.archive.unlink()
        malformed = ('{"MfaEncryptionKey":"' + self.key + '","MfaEncryptionKey":"' + self.key + '"}').encode()
        self.rewrite(lambda entries: [(name, malformed if name == "restore-secrets.json" else value) for name, value in entries])
        self.rejected()

    def test_cli_never_echoes_key_or_traceback(self):
        result = subprocess.run([sys.executable, "-B", str(MODULE), "pack", "--dump", str(self.dump),
                                 "--mfa-file", str(self.mfa), "--output", str(self.archive)], capture_output=True, text=True)
        self.assertEqual(result.returncode, 0)
        self.assertEqual(result.stdout.strip(), "UNIFEF_PORTABLE_PACKAGE_PACKED_OK")
        self.assertNotIn(self.key, result.stdout + result.stderr)
        bad = subprocess.run([sys.executable, "-B", str(MODULE), "verify", "--zip", str(self.archive),
                              "--dump-output", str(self.dump)], capture_output=True, text=True)
        self.assertNotEqual(bad.returncode, 0)
        self.assertNotIn(self.key, bad.stdout + bad.stderr)
        self.assertNotIn("Traceback", bad.stdout + bad.stderr)
        syntax = subprocess.run([sys.executable, "-B", str(MODULE), "--secret", self.key], capture_output=True, text=True)
        self.assertNotEqual(syntax.returncode, 0)
        self.assertNotIn(self.key, syntax.stdout + syntax.stderr)

    def test_meta_pack_round_trip_reads_only_the_four_explicit_files(self):
        directory = self.new_meta()
        for name in ["MKOP_META_REDIRECT_URI", "MKOP_DB_PASSWORD", "MKOP_BOOTSTRAP_PASSWORD"]:
            (directory / name).write_text("must-not-be-read", encoding="ascii")
        original = portable._regular_file
        with mock.patch.object(portable, "_regular_file", side_effect=original) as reader:
            portable.pack(self.dump, self.mfa, self.archive, directory)
        inputs = {Path(call.args[0]).name for call in reader.call_args_list}
        self.assertEqual(inputs, {self.dump.name, self.mfa.name, *portable.META_CREDENTIALS})
        with zipfile.ZipFile(self.archive) as source:
            self.assertEqual(source.namelist(), list(portable.NAMES))
            self.assertEqual(json.loads(source.read("restore-secrets.json")), self.meta_secrets())
        portable.verify(self.archive, self.output)
        self.assertEqual(self.output.read_bytes(), self.payload)
        self.assertFalse((self.root / "restore-secrets.json").exists())

    def test_meta_fields_are_optional_only_as_a_complete_group(self):
        complete = self.meta_secrets()
        for missing in complete:
            with self.subTest(missing=missing):
                if self.archive.exists():
                    self.archive.unlink()
                partial = {name: value for name, value in complete.items() if name != missing}
                self.rewrite(lambda entries: [(name, json.dumps(partial).encode() if name == "restore-secrets.json" else value)
                                               for name, value in entries])
                self.rejected()

    def test_meta_rejects_third_profile_or_modified_allowlist(self):
        for allowed in ["curso.sistemas,instituicaofef,other", "instituicaofef,curso.sistemas", "@curso.sistemas,instituicaofef", "curso.sistemas"]:
            with self.subTest(variant=allowed):
                if self.archive.exists():
                    self.archive.unlink()
                value = self.meta_secrets(); value["AllowedUsernames"] = allowed
                self.rewrite(lambda entries: [(name, json.dumps(value).encode() if name == "restore-secrets.json" else payload)
                                               for name, payload in entries])
                self.rejected()

    def test_meta_rejects_invalid_key_id_version_and_secret(self):
        changes = [("TokenKey", base64.b64encode(b"short").decode()), ("TokenKey", "not-base64"),
                   ("InstagramAppId", "123x"), ("InstagramAppId", "1" * 101),
                   ("InstagramAppSecret", ""), ("InstagramAppSecret", "   "),
                   ("InstagramAppSecret", "fixture\r\nsecret"), ("InstagramAppSecret", "x" * 1025),
                   ("InstagramAppSecret", 12), ("GraphVersion", "24.0"), ("GraphVersion", "v24"),
                   ("GraphVersion", "v" + "1" * 100 + ".0")]
        for name, invalid in changes:
            with self.subTest(field=name):
                if self.archive.exists():
                    self.archive.unlink()
                value = self.meta_secrets(); value[name] = invalid
                self.rewrite(lambda entries: [(entry, json.dumps(value).encode() if entry == "restore-secrets.json" else payload)
                                               for entry, payload in entries])
                self.rejected()

    def test_meta_rejects_non_private_credential_and_missing_file(self):
        directory = self.new_meta()
        path = directory / "MKOP_META_INSTAGRAM_APP_SECRET"
        path.unlink()
        path.write_text(self.meta_values()[path.name], encoding="ascii")
        if os.name != "nt":
            path.chmod(0o644)
        with self.assertRaises(Exception):
            portable.pack(self.dump, self.mfa, self.archive, directory)
        self.assertFalse(self.archive.exists())
        path.unlink()
        with self.assertRaises(Exception):
            portable.pack(self.dump, self.mfa, self.archive, directory)
        self.assertFalse(self.archive.exists())

    def test_meta_rejects_credential_symlink_and_directory_symlink(self):
        directory = self.new_meta()
        original = Path.lstat
        link = type("LinkInfo", (), {"st_mode": stat.S_IFLNK | 0o777})()
        for linked_path in [directory, directory / "MKOP_META_TOKEN_KEY"]:
            def linked(path):
                return link if path == linked_path else original(path)
            with mock.patch.object(Path, "lstat", linked):
                with self.assertRaises(Exception):
                    portable.pack(self.dump, self.mfa, self.archive, directory)
            self.assertFalse(self.archive.exists())

    def test_meta_pack_validates_values_before_creating_archive(self):
        for position, (field, value) in enumerate([("MKOP_META_TOKEN_KEY", "invalid"),
                ("MKOP_META_INSTAGRAM_APP_ID", "not-digits"),
                ("MKOP_META_INSTAGRAM_APP_SECRET", "fixture\nsecret"),
                ("MKOP_META_GRAPH_VERSION", "v24")]):
            values = self.meta_values(); values[field] = value
            directory = self.new_meta("invalid-meta-" + str(position), values)
            with self.assertRaises(Exception):
                portable.pack(self.dump, self.mfa, self.archive, directory)
            self.assertFalse(self.archive.exists())

    def test_meta_cli_and_failures_never_echo_secrets(self):
        directory = self.new_meta()
        command = [sys.executable, "-B", str(MODULE), "pack", "--dump", str(self.dump),
                   "--mfa-file", str(self.mfa), "--output", str(self.archive), "--meta-credentials", str(directory)]
        result = subprocess.run(command, capture_output=True, text=True)
        self.assertEqual(result.returncode, 0)
        self.assertEqual(result.stdout.strip(), "UNIFEF_PORTABLE_PACKAGE_PACKED_OK")
        self.archive.unlink()
        path = directory / "MKOP_META_GRAPH_VERSION"
        path.unlink()
        with portable._new_private_file(path) as target:
            target.write(b"invalid-graph-version")
        invalid = subprocess.run(command, capture_output=True, text=True)
        self.assertNotEqual(invalid.returncode, 0)
        self.assertFalse(self.archive.exists())
        for value in [self.key, *self.meta_values().values()]:
            self.assertNotIn(value, result.stdout + result.stderr + invalid.stdout + invalid.stderr)
        self.assertNotIn("Traceback", invalid.stdout + invalid.stderr)

    def test_new_files_are_private(self):
        self.pack()
        portable.verify(self.archive, self.output)
        if os.name == "nt":
            # Native ACL inspection avoids depending on PowerShell module loading.
            from ctypes import wintypes
            identity = subprocess.run(["whoami.exe", "/user", "/fo", "csv", "/nh"], capture_output=True, text=True, check=True)
            current_sid = list(csv.reader(identity.stdout.splitlines()))[0][1]
            security = ctypes.WinDLL("advapi32", use_last_error=True)
            kernel = ctypes.WinDLL("kernel32", use_last_error=True)
            kernel.LocalFree.argtypes = [ctypes.c_void_p]
            security.GetNamedSecurityInfoW.argtypes = [wintypes.LPCWSTR, ctypes.c_int, wintypes.DWORD,
                ctypes.c_void_p, ctypes.c_void_p, ctypes.c_void_p, ctypes.c_void_p, ctypes.POINTER(ctypes.c_void_p)]
            security.GetNamedSecurityInfoW.restype = wintypes.DWORD
            security.ConvertSecurityDescriptorToStringSecurityDescriptorW.argtypes = [ctypes.c_void_p,
                wintypes.DWORD, wintypes.DWORD, ctypes.POINTER(wintypes.LPWSTR), ctypes.c_void_p]
            for path in (self.archive, self.output):
                descriptor = ctypes.c_void_p()
                sddl = wintypes.LPWSTR()
                try:
                    self.assertEqual(security.GetNamedSecurityInfoW(str(path), 1, 4, None, None, None, None,
                                     ctypes.byref(descriptor)), 0)
                    self.assertTrue(security.ConvertSecurityDescriptorToStringSecurityDescriptorW(
                        descriptor, 1, 4, ctypes.byref(sddl), None))
                    self.assertEqual(sddl.value, "D:P(A;;FA;;;" + current_sid + ")")
                finally:
                    if sddl:
                        kernel.LocalFree(ctypes.cast(sddl, ctypes.c_void_p))
                    if descriptor.value:
                        kernel.LocalFree(descriptor)
        else:
            self.assertEqual(self.archive.stat().st_mode & 0o077, 0)
            self.assertEqual(self.output.stat().st_mode & 0o077, 0)


if __name__ == "__main__":
    unittest.main()
