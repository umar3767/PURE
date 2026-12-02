"""Narrow source regression guards. Not a substitute for a security review."""
from pathlib import Path
import re
import subprocess

root = Path(__file__).resolve().parents[1]
tracked = subprocess.check_output(["git", "ls-files"], cwd=root, text=True).splitlines()
for name in tracked:
    p = Path(name)
    assert p.suffix.lower() not in {".jks", ".keystore", ".p12", ".apk", ".aab", ".session"}, name
    assert p.name not in {"local.properties", "secrets.properties", ".env"}, name
src = root / "app/src/main/java"
calls = []
for p in src.rglob("*.kt"):
    content = p.read_text()
    assert "-----BEGIN PRIVATE KEY-----" not in content, p.name
    assert not re.search(r'\b(?:apiHash|api_hash)\s*=\s*"[0-9a-fA-F]{32}"', content), p.name
    assert not re.search(r'\b(?:Log\.[vdiew]|println|printStackTrace)\s*\(', content), p.name
    for m in re.finditer(r'TdApi\.DeleteMessages\s*\(([^;\n]+)', content):
        calls.append((p.name, m.group(1)))
    assert not re.search(r'TdApi\.(?:DeleteChatHistory|DeleteAllCallMessages|DeleteAllMessagesBySender|DeleteChat)\s*\(', content), p.name
assert len(calls) == 1, calls
assert calls[0][0] == 'TdScanPort.kt', calls
assert 'PURE_REVOKE_TEST' not in (src / 'app/pure/cleaner/MainActivity.kt').read_text()
assert 'PURE_REVOKE_TEST' not in (src / 'app/pure/cleaner/TelegramGateway.kt').read_text()
assert all(re.search(r',\s*true\)', args) for _, args in calls), calls
manifest = (root / "app/src/main/AndroidManifest.xml").read_text()
assert 'android:allowBackup="false"' in manifest
assert 'android:usesCleartextTraffic="false"' in manifest
print("Source regression guards passed: tracked file types, hardcoded credential patterns, deletion call sites, logging, manifest.")
ui=(src/'app/pure/cleaner/MainActivity.kt').read_text()
assert 'ScrollView(' not in ui and 'NestedScrollView(' not in ui
assert 'Полная очистка' not in ui and 'PREVIEW_PRIVATE' not in ui
assert 'FLAG_SECURE' in ui
queue=(src/'app/pure/cleaner/scan/Candidate.kt').read_text()
assert 'GetChatHistory' not in queue
assert 'IN_FLIGHT' in queue and 'UNCONFIRMED' in queue
assert (root/'app/src/main/res/font/terminus.ttf').stat().st_size > 1000
print('2.0 UI, candidate-intent and local-font guards passed.')
