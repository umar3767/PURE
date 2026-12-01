# Stable APK signing (owner action required)
Do not commit a signing key, password or base64 key data, or send it to a chat. The owner retains a secure backup. A lost key prevents installing updates over the signed app.
On Windows with JDK keytool, in a directory outside the repository:

```powershell
keytool -genkeypair -v -storetype PKCS12 -keystore pure-release.p12 -alias pure -keyalg RSA -keysize 3072 -validity 10000
keytool -list -v -storetype PKCS12 -keystore pure-release.p12 -alias pure
```
Enter the password interactively. Keep the SHA256 certificate fingerprint (not SHA1).
With authenticated GitHub CLI, from the same directory:

```powershell
[Convert]::ToBase64String([IO.File]::ReadAllBytes((Resolve-Path .\pure-release.p12).Path)) | gh secret set PURE_KEYSTORE_B64 --repo umar3767/PURE
gh secret set PURE_KEYSTORE_PASSWORD --repo umar3767/PURE
gh variable set PURE_CERT_SHA256 --repo umar3767/PURE
```
The last two commands accept input interactively (password, then SHA256 fingerprint respectively). Alternatively use repository Settings > Secrets and variables > Actions. Never paste the key into a public issue or workflow. Make a private offline backup. Trigger PURE Android workflow manually on main. Signed artifact is produced only if all settings exist, alignment and tests pass, and the APK fingerprint matches the owner-specified fingerprint. The app-release build is non-debuggable; debug candidate is for testing only, not the stable distribution. First installation of signed APK may require removing the older debug PURE (not Telegram); subsequent builds using this exact key preserve app data. Verify a second signed build installs over the first before declaring signing complete.

RC6: the installed ephemeral CI debug key cannot be recovered from an APK certificate. No supported Android update can switch to a different certificate while retaining data unless the original signing key is available. Configure the owner key once, install the signed APK once, then use signed updates only. Keep applicationId unchanged and versionCode increasing. Never publish a shared debug private key.
