# Deutsch Lernen — Native Android

Native Kotlin + Jetpack Compose project. Incremental port; not yet feature-complete or build-verified.

## Current milestone
- Firebase Email/Password sign-in and registration
- Native Google Sign-in intent flow (requires configured OAuth web client ID)
- Firebase password reset and email-account password change
- User profile editor using the same fields as the website profile
- Settings: language preference, daily/streak notification preferences, subscription display, logout
- Guest dashboard (no progress writes)
- Firestore `users` and `publicProfiles` sync constrained to existing rules
- Website-matched dark/gold/teal palette

## Firebase setup
1. In Firebase project `deutsch-lernen-bd`, register a separate Android app with package `com.deutsch.lernen`.
2. Download its `google-services.json` and place it at `app/google-services.json`.
3. Enable Email/Password and Google providers in Firebase Authentication.
4. Configure Google OAuth and ensure the generated `default_web_client_id` is present.
5. Add SHA-1 and SHA-256 fingerprints for the signing key used for testing; the supplied file alone does not confirm those fingerprints are configured.
6. Do not change the existing website app registration, Firestore rules, or Netlify deployment.

## Security
- Never put Claude API secrets in the APK; Writing Lab must call a secured backend.
- No service-account key or Cloudinary secret is included.
- The client does not modify privileged fields (`role`, `plan`, `banned`, referral/payment provider fields).
- Guest mode is read-only. Do not save XP, scores, mastered words, or streaks for guests.
- Subscription values are displayed only; payment/plan changes remain backend/admin controlled.

## Build
Requires JDK 17, Android SDK 35, Gradle 8.9+.
`./gradlew assembleDebug`

Native modules now cover Vocabulary, Quiz, Grammatik, Hören, Lesen, Sprechen, Aussprache, Schreiben, Lernreise, Prüfung and Rangliste. See NATIVE_PORT_STATUS.md for what is still pending (Freunde/Chat, notifications) and for the Firestore rules changes to deploy.

## Native vocabulary milestone
Dashboard **Vokabelquiz** opens the full A1–C2 vocabulary (10 400 words, bundled as JSON assets generated from the website data). Levels -> 20-word sub-levels with the website's 70% unlock rule -> flashcards with pronunciation. Signed-in progress is saved as `masteredVocabIds` + 5 XP per new word (same as the website); guests browse read-only.

## Firebase configuration applied
- Firebase project: `deutsch-lernen-bd`
- Android package/application ID: `com.deutsch.lernen` (matched to the uploaded Firebase registration)
- `app/google-services.json` included.
- Google OAuth web client entry is present in the supplied config; actual sign-in still requires Firebase provider setup and matching signing-certificate fingerprints.
- Client-side account creation does not write privileged `role`, `plan`, or `banned` fields; those remain server/rules controlled.

## Website changes
`website-changes/` holds the Firestore rules, Cloud Function and two pages that belong to the website repo. See `website-changes/DEPLOY.md`.
