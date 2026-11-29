import hashlib
import ast
import io
import json
import pathlib
import unittest
import uuid
import zipfile
from types import SimpleNamespace

from tools.report_selection import (
    extract_session_id,
    identity_key,
    marker_path,
    reject_encrypted_entries,
    select_report,
)


SESSION = "550e8400-e29b-41d4-a716-446655440000"


class ReportSelectionTests(unittest.TestCase):
    def test_runtime_parser_does_not_invoke_static_decompilers(self):
        parser = pathlib.Path(__file__).parents[1] / "parse_private_diagnostic_report.py"
        module = ast.parse(parser.read_text(encoding="utf-8"))
        calls = [
            node.func.id for node in ast.walk(module)
            if isinstance(node, ast.Call) and isinstance(node.func, ast.Name)
        ]
        self.assertNotIn("run_hermes", calls)
        self.assertNotIn("run_jadx", calls)

    def test_selects_single_newest_timestamped_report(self):
        self.assertEqual(
            select_report([
                "DigiAutoStart-20261127-120000.zip",
                "DigiAutoStart-20261128-235236.zip",
                "README.md",
            ]),
            "DigiAutoStart-20261128-235236.zip",
        )

    def test_processed_newest_does_not_fall_back_to_older_report(self):
        names = ["DigiAutoStart-20261127-120000.zip", "DigiAutoStart-20261128-235236.zip"]
        self.assertIsNone(select_report(names, processed_names={names[-1]}))

    def test_newest_encrypted_filename_blocks_older_unencrypted_fallback(self):
        names = ["DigiAutoStart-20261127-120000.zip", "DigiAutoStart-20261128-235236-encrypted.zip"]
        self.assertEqual(select_report(names), names[-1])

    def test_explicit_historical_report_selection(self):
        names = ["DigiAutoStart-20261127-120000.zip", "DigiAutoStart-20261128-235236.zip"]
        self.assertEqual(select_report(names, names[0]), names[0])

    def test_rejects_path_traversal_and_missing_explicit_report(self):
        with self.assertRaises(ValueError):
            select_report(["DigiAutoStart-20261128-235236.zip"], "../report.zip")
        with self.assertRaises(ValueError):
            select_report([], "missing.zip")

    def test_session_uuid_is_taken_from_summary_and_events(self):
        event = json.dumps({"session_id": SESSION})
        self.assertEqual(extract_session_id(f"diagnostic_session_id={SESSION}\n", [event]), SESSION)

    def test_inconsistent_session_uuids_are_rejected(self):
        other = str(uuid.uuid4())
        with self.assertRaisesRegex(ValueError, "inconsistent"):
            extract_session_id(f"diagnostic_session_id={SESSION}\n", [json.dumps({"session_id": other})])

    def test_legacy_identity_uses_archive_sha256(self):
        archive = b"legacy zip content"
        self.assertEqual(identity_key(None, archive), "legacy-sha256-" + hashlib.sha256(archive).hexdigest())

    def test_uuid_identity_and_private_marker_path(self):
        self.assertEqual(identity_key(SESSION, b"ignored"), SESSION)
        self.assertEqual(marker_path(SESSION), f"reports/processed-sessions/{SESSION}.json")

    def test_plain_zip_is_accepted_and_encrypted_member_is_rejected(self):
        stream = io.BytesIO()
        with zipfile.ZipFile(stream, "w", compression=zipfile.ZIP_DEFLATED) as archive:
            archive.writestr("events.jsonl", '{"session_id":"' + SESSION + '"}\n')
            archive.writestr("device-summary.txt", "diagnostic_session_id=" + SESSION + "\n")
        with zipfile.ZipFile(io.BytesIO(stream.getvalue())) as archive:
            reject_encrypted_entries(archive)

        encrypted_member = SimpleNamespace(flag_bits=0x1)
        encrypted_archive = SimpleNamespace(infolist=lambda: [encrypted_member])
        with self.assertRaisesRegex(ValueError, "Encrypted ZIP"):
            reject_encrypted_entries(encrypted_archive)


if __name__ == "__main__":
    unittest.main()
