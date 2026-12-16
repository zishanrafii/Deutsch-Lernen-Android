# Release checklist
1. Get a green **Android Debug Build** (GitHub Actions) and test on a phone.
2. Firebase console → Authentication → add the SHA-1/SHA-256 of the debug key and of your release key (needed for Google Sign-In), then download a fresh `google-services.json` if it changes.
3. Create a keystore (`keytool -genkeypair -v -keystore release.jks -alias deutsch -keyalg RSA -keysize 2048 -validity 10000`), keep it and its passwords safe, create `keystore.properties` (see app/build.gradle.kts). Never commit either.
4. Raise `versionCode`/`versionName`, build an App Bundle: `./gradlew bundleRelease`.
5. Optionally enable R8 (`isMinifyEnabled = true`) only after testing a release build on a phone.
6. Publish PRIVACY_POLICY.md at a public URL, fill the Play Console listing from STORE_LISTING.md, upload the .aab.
