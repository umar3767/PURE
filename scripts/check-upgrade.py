"""Source-level update compatibility guard, not proof of matching APK certificates."""
from pathlib import Path
import subprocess
root=Path(__file__).resolve().parents[1]
baseline="abc3fdfe53551ea75be157997fa38e6e462865cf"
paths=[
"app/src/main/java/app/pure/cleaner/SecureStore.kt",
"app/src/main/java/app/pure/cleaner/scan/EncryptedScanStore.kt",
"app/src/main/java/app/pure/cleaner/scan/ScanEngine.kt",
"app/src/main/java/app/pure/cleaner/scan/TdScanPort.kt",
"app/src/main/java/app/pure/cleaner/TelegramGateway.kt",
"app/src/main/java/app/pure/cleaner/DeletePolicy.kt",
"app/src/main/AndroidManifest.xml"
]
for path in paths:
    before=subprocess.check_output(["git","show",baseline+":"+path],cwd=root)
    assert (root/path).read_bytes()==before, "Unexpected non-UI change: "+path
gradle=(root/"app/build.gradle.kts").read_text()
assert 'applicationId = "app.pure.cleaner"' in gradle
import re
assert int(re.search(r"versionCode\s*=\s*(\d+)",gradle).group(1))>10
print("RC5 session storage, scan/delete engine, permissions, manifest and package identity unchanged.")
