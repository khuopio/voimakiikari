# Releasing the Android app

Beta APKs are published as GitHub releases by `.github/workflows/release.yml`. Pushing a tag builds the app, signs it with the release key, and attaches the APK and its SHA-256 checksum to a new release with generated notes.

## Tags and versions

| Tag | versionName | versionCode | Release type |
| --- | --- | --- | --- |
| `v0.2.0-beta.1` | 0.2.0-beta.1 | 20001 | pre-release |
| `v0.2.0-beta.2` | 0.2.0-beta.2 | 20002 | pre-release |
| `v0.2.0` | 0.2.0 | 20099 | latest release |
| `v1.0.0-beta.1` | 1.0.0-beta.1 | 1000001 | pre-release |

`versionCode = major × 1,000,000 + minor × 10,000 + patch × 100 + beta number` (99 for a final release), computed by `.github/scripts/version-from-tag.sh`. Every later tag gets a higher code, so Android installs it as an update. Minor and patch go up to 99, beta numbers 1 to 98. Any other tag format fails the workflow.

To release, tag a commit on `main` and push the tag:

```bash
git checkout main && git pull
git tag v0.1.0-beta.1
git push origin v0.1.0-beta.1
```

To check the signing secrets without releasing, run the **Android release** workflow by hand (Actions → Android release → Run workflow) and tick **Only check the signing secrets**. It prints the keystore's size and SHA-256, which you can compare with `Get-FileHash voimakiikari-release.jks` (PowerShell) or `sha256sum`, and says whether the password opens it. Spaces, CR and LF around the secrets are trimmed, since Windows terminals tend to add them. If a release run fails, fix the cause and re-run the failed job from the Actions page; the tag stays the same. From a phone (or without git): open the repository's **Actions** tab, pick **Android release**, tap **Run workflow**, keep the branch `main`, leave the tag box empty and run it. The workflow finds the newest release tag and uses the next beta number (after `v0.1.0-beta.5` comes `v0.1.0-beta.6`; after a final `v0.2.0` comes `v0.2.1-beta.1`), builds and signs the APK, then creates the tag and the release itself. The run's summary shows the tag it chose. To start a new version, such as `v0.2.0-beta.1` or the final `v0.2.0`, type that tag in the box instead. The GitHub mobile app and the mobile website both offer **Run workflow**.

A release made first on the GitHub web page with a new tag also works: the tag starts the workflow, which adds the APK and checksum to that release. A release made in the GitHub web page first would make the workflow's own `gh release create` fail.

## The release key (one-time setup)

Android only installs an update if it is signed with the same key as the installed app, so all releases must use one key, kept for the app's lifetime. It lives only in GitHub secrets and in your own backup, never in the repository (`*.jks` is git-ignored).

1. Create the key on your own computer (keytool comes with any JDK). PKCS12 uses one password for the store and the key; it asks for it twice:

   ```bash
   keytool -genkeypair -v \
     -keystore voimakiikari-release.jks -storetype PKCS12 \
     -alias voimakiikari -keyalg RSA -keysize 4096 -validity 10000 \
     -dname "CN=Voimakiikari"
   ```

2. Store the keystore file and its password in your password manager. If the key is lost, users must uninstall the app to install a new build signed with another key.

3. Add the four secrets with the GitHub CLI (each `gh secret set` without `--body` asks for the value, so the password does not land in your shell history):

   ```bash
   # Linux
   base64 -w0 voimakiikari-release.jks | gh secret set VOIMAKIIKARI_KEYSTORE_BASE64 --repo khuopio/voimakiikari
   # macOS
   base64 -i voimakiikari-release.jks | gh secret set VOIMAKIIKARI_KEYSTORE_BASE64 --repo khuopio/voimakiikari

   gh secret set VOIMAKIIKARI_KEYSTORE_PASSWORD --repo khuopio/voimakiikari
   gh secret set VOIMAKIIKARI_KEY_PASSWORD --repo khuopio/voimakiikari   # the same password
   gh secret set VOIMAKIIKARI_KEY_ALIAS --repo khuopio/voimakiikari --body voimakiikari
   ```

   On Windows PowerShell there is no `base64` command, and piping a binary file through PowerShell corrupts it. Use this instead, in the folder with the keystore:

   ```powershell
   keytool -list -keystore voimakiikari-release.jks   # checks the password; should list "voimakiikari"
   $b64 = [Convert]::ToBase64String([IO.File]::ReadAllBytes("$PWD\voimakiikari-release.jks"))
   gh secret set VOIMAKIIKARI_KEYSTORE_BASE64 --repo khuopio/voimakiikari --body $b64
   gh secret set VOIMAKIIKARI_KEYSTORE_PASSWORD --repo khuopio/voimakiikari   # type the password at the prompt
   gh secret set VOIMAKIIKARI_KEY_PASSWORD --repo khuopio/voimakiikari        # the same password
   gh secret set VOIMAKIIKARI_KEY_ALIAS --repo khuopio/voimakiikari --body voimakiikari
   ```

4. Delete the local `.jks` copy outside your backup if you like; CI no longer needs it.

The workflow writes the keystore to the runner's temp folder only for the build, checks the signature with `apksigner`, and deletes the file afterwards. Forked pull requests never see the secrets, and the workflow runs only on tags pushed to this repository.

## Building a signed release locally

```bash
export VOIMAKIIKARI_KEYSTORE=/path/to/voimakiikari-release.jks
export VOIMAKIIKARI_KEYSTORE_PASSWORD=... VOIMAKIIKARI_KEY_PASSWORD=... VOIMAKIIKARI_KEY_ALIAS=voimakiikari
cd android && ./gradlew :app:assembleRelease -Pvoimakiikari.versionName=0.1.0-beta.1 -Pvoimakiikari.versionCode=1001
```

Without `VOIMAKIIKARI_KEYSTORE` the release APK is built unsigned.

## Later: Google Play and developer verification

- Google is rolling out Android developer verification: certified devices in some countries already require apps from verified developers, with a global rollout from 2027. Registering this app (there is a free tier for hobbyists, and a registry for open-source apps) keeps the APK installable for everyone. See https://developer.android.com/developer-verification.
- The same key can serve as the Play upload key if the app later goes to Google Play.
