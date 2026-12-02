"""Schema/identity guard; actual same-certificate device upgrade is a separate gate."""
from pathlib import Path
import re
root=Path(__file__).resolve().parents[1]
s=(root/'app/src/main/java/app/pure/cleaner/SecureStore.kt').read_text()
for marker in ['"encrypted_local"','"pure.local.v1"','fun databaseKey()', 'get("db")']:
    assert marker in s, marker
g=(root/'app/src/main/java/app/pure/cleaner/TelegramGateway.kt').read_text()
assert 'File(app.noBackupFilesDir, "tdlib")' in g
assert 'useMessageDatabase = false' in g
s=(root/'app/build.gradle.kts').read_text()
assert 'applicationId = "app.pure.cleaner"' in s
assert int(re.search(r'versionCode\s*=\s*(\d+)',s).group(1))>12
# Migration starts a new queue/checkpoint namespace without erasing RC7 state.
s=(root/'app/src/main/java/app/pure/cleaner/scan/CandidateDatabase.kt').read_text()
assert 'pure-v2.db' in s and 'noBackupFilesDir' in s and 'db.beginTransaction()' in s
assert 'scan_v1_' not in s and 'scan_v2_' not in s
print('2.0 identity/session compatibility and conservative new-format migration guards passed.')
