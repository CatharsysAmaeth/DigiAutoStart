"""Selection and identity helpers for private diagnostic ZIP reports."""

from __future__ import annotations

import hashlib
import json
import pathlib
import re
import uuid
import zipfile


_REPORT_TIMESTAMP = re.compile(r"^DigiAutoStart-(\d{8}-\d{6})(-encrypted)?\.zip$")


def select_report(
    names: list[str], requested: str | None = None, processed_names: set[str] | None = None
) -> str | None:
    """Select one report only; automatic selection never falls back to older ZIPs."""
    available = {name for name in names if pathlib.PurePosixPath(name).name == name and name.endswith(".zip")}
    if requested:
        if pathlib.PurePosixPath(requested).name != requested or requested not in available:
            raise ValueError(f"Requested report is not present in reports/: {requested}")
        return None if requested in (processed_names or set()) else requested

    timestamped = []
    for name in available:
        match = _REPORT_TIMESTAMP.fullmatch(name)
        if match:
            timestamped.append((match.group(1), name))
    if not timestamped:
        return None
    newest = max(timestamped)[1]
    return None if newest in (processed_names or set()) else newest


def extract_session_id(summary: str, event_lines: list[str]) -> str | None:
    """Return the one diagnostic UUID, rejecting missing/ambiguous identity only when malformed."""
    found: set[str] = set()
    for line in summary.splitlines():
        key, separator, value = line.partition("=")
        if separator and key.strip() == "diagnostic_session_id":
            _add_uuid(found, value.strip(), "device-summary.txt")
    for line_number, line in enumerate(event_lines, 1):
        if not line.strip():
            continue
        try:
            event = json.loads(line)
        except json.JSONDecodeError:
            continue  # The report parser preserves its historical best-effort JSONL handling.
        if isinstance(event, dict) and "session_id" in event:
            _add_uuid(found, str(event["session_id"]), f"events.jsonl:{line_number}")
    if len(found) > 1:
        raise ValueError("The report contains inconsistent diagnostic session UUIDs.")
    return next(iter(found), None)


def _add_uuid(found: set[str], value: str, source: str) -> None:
    if not value or value == "unassigned":
        return
    try:
        normalized = str(uuid.UUID(value))
    except (ValueError, AttributeError) as error:
        raise ValueError(f"Invalid diagnostic session UUID in {source}.") from error
    found.add(normalized)


def identity_key(session_id: str | None, archive: bytes) -> str:
    if session_id:
        return session_id
    return "legacy-sha256-" + hashlib.sha256(archive).hexdigest()


def marker_path(identity: str) -> str:
    return f"reports/processed-sessions/{identity}.json"


def reject_encrypted_entries(archive: zipfile.ZipFile) -> None:
    """Fail closed on encrypted members; report processing has no password/decryption path."""
    if any(info.flag_bits & 0x1 for info in archive.infolist()):
        raise ValueError("Encrypted ZIP entries are unsupported; use a normal ZIP report.")
