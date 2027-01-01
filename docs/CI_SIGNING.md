# Stable APK signing and in-place updates

Glyvor's CI APKs are signed with a persistent keystore so Android can install later builds as updates instead of treating them as unrelated packages.

## Important identity rules

- Keep the existing application ID: `git.artdeell.mjlaunch`.
- The CI Debug APK package remains `git.artdeell.mjlaunch.debug` because the Debug build type adds `.debug`.
- Do not change the application ID or the Debug suffix after users have installed an APK.
- CI and local builds must use the same signing keystore if they are expected to update one another.
- The Gradle `versionCode` is based on UTC seconds since 2024-01-01, so local and GitHub builds share one increasing sequence.

## Create the signing keystore

Create a PKCS12 keystore once. Keep a secure offline backup; losing this file means future APKs cannot update installations signed by it.

```bash
keytool -genkeypair -v \
  -keystore glyvor-signing.p12 \
  -storetype PKCS12 \
  -alias glyvor \
  -keyalg RSA -keysize 2048 \
  -validity 10000
```

Use the same password for the keystore and its key.

## Configure GitHub Actions

Encode the keystore as one uninterrupted Base64 string:

```bash
base64 -w 0 glyvor-signing.p12
```

In **Repository → Settings → Secrets and variables → Actions**, create these repository secrets:

- `GLYVOR_KEYSTORE_BASE64`: the Base64 output above.
- `GLYVOR_KEYSTORE_PASSWORD`: the keystore/key password.

The alias must be exactly `glyvor`. The workflow checks that alias before building and verifies the signer on the generated APKs. It fails rather than publishing an APK signed with a temporary key when the secrets are missing.

## Local builds

To make a local Debug APK update-installable over a CI APK, point Gradle at the same keystore and password:

```bash
export GLYVOR_KEYSTORE_FILE="$PWD/glyvor-signing.p12"
export GLYVOR_KEYSTORE_PASSWORD="your-keystore-password"
./gradlew :launcher:assembleFullDebug
```

Do not commit the keystore or password to Git.

## One-time migration caveat

Earlier GitHub Actions builds were signed with temporary runner-generated debug keys. The certificates from runs #40, #42, and #47 were different, and their private keys were not persisted. An APK signed by one of those old keys cannot be updated with the new persistent key; Android may require removing that old installation once before installing the first stable-signed APK. After that transition, later CI and local builds using this same keystore can update in place.

If the installed APK was originally signed with a keystore you already own, use that exact existing keystore for the two Actions secrets instead. That preserves the current installation without a one-time removal.
