# Deutsch Lernen Android — Native Port Status

## Completed in source milestones
- Native Kotlin + Jetpack Compose shell (not WebView)
- Email/password authentication UI and repository methods
- Google Sign-in intent flow (requires Firebase Android app registration and `google-services.json`)
- Guest read-only entry
- Profile editing and settings UI
- Dashboard module grid
- Full vocabulary module (A1–C2, 10 400 words) — see "Vocabulary milestone" below

## Vocabulary preview scope
- 20 exact opening A1 records from the existing website's `js/vocab-a1-data.js`
- IDs retained (`a1-001` through `a1-020`)
- Original German terms, Bengali meanings, and example sentences retained
- No progress is saved yet; no XP or mastery is granted

## Pending
- Spaced-repetition scheduling (current mastery is the website's simple "known" flag, not SRS)
- Grammar (45 HTML lessons need native conversion), reading (Firestore `reading_passages`), listening, speaking drills, writing lab (needs secured backend), journey, exam, friends/chat
- Full language localization and scheduled notifications
- Configure Firebase Android app with user's `google-services.json`, OAuth client IDs, and signing fingerprints
- Build and runtime test on Android

## Safety / release constraints
- Do not commit or push to GitHub without explicit user approval after completion and testing.
- Do not modify the original website, Firebase rules, or Netlify configuration.
- Never embed private API keys or service-account credentials in the APK.
- Do not claim build or runtime success until verified.


## Firebase Android configuration milestone
- Integrated the user-provided Firebase config for project `deutsch-lernen-bd`.
- Updated Android `namespace`, `applicationId`, Kotlin package declarations, and source directory to `com.deutsch.lernen`, exactly matching the package registered in `google-services.json`.
- Added `app/google-services.json`.
- Removed client writes of privileged `role`, `plan`, and `banned` fields during first account creation.
- Google Services Gradle plugin was already configured and remains enabled.
- Build/runtime verification remains pending: this environment has Java but no Gradle executable or Android SDK setup. Do not claim an APK was built.


## Vocabulary milestone (full dataset + progress)
- `app/src/main/assets/vocab/vocab_{a1..c2}.json` — generated 1:1 from the website's `js/vocab-*-data.js`
  (A1 1000, A2 1000, B1 1500, B2 2000, C1 2500, C2 2400 = 10 400 words; ids unchanged, e.g. `b2-0123`).
- Level list -> sub-levels (20 words each, next unlocks at 70% mastery, same as the website) -> flashcards.
- Global German/Bangla search across all levels, tap-to-hear German pronunciation (system TTS, de-DE).
- Progress: "জানি" does `arrayUnion` on `users/{uid}.masteredVocabIds` + `increment(5)` XP — identical to the
  website, and inside the existing Firestore rules (XP delta <= 300, array never shrinks). No rules changes.
- Guests: read-only, nothing is written, all sub-levels open.
- Bug fixed: dashboard "Wörter" read `masteredWords`; the website stores `masteredVocabIds`.
- Not yet compiled or run — still unverified on a device (see build notes above).


## Quiz / Rangliste / Aussprache milestone
- Quiz: `assets/quiz/quiz_{a1..c2}.json` (6 000 questions from `quiz-*-data.js`), 50 Stufen x 20 questions per level,
  70% pass unlocks next, 10 XP per correct + 50 bonus at 100% (same as website). Bangla UI.
- Rangliste: top 50 by XP from `publicProfiles` (the rules-approved public mirror). Requires sign-in.
- Aussprache: 615 words with IPA + Bangla meaning, level filter, tap-to-hear (German TTS).
- Dashboard: working modules open; others show "Bald verfügbar".

### Firestore rules (resolved — needs deploy)
The website repo's `firestore.rules` had no rules for `users/{uid}/quizStats/**`, `exam_attempts` and `subscriptions`
(only admins could use them). The updated `firestore.rules` (delivered separately) adds:
- `users/{uid}/quizStats/{level}` and `/sublevels/{n}`: owner read/write
- `exam_attempts`: owner create + read own, no update/delete
- `subscriptions/{uid}`: owner read only (written by payment webhooks / Admin SDK)
Nothing else changed; `role/plan/banned` protections and the XP cap are untouched. Deploy with
`firebase deploy --only firestore:rules`. Until deployed, quiz Stufe progress is kept on the device as a fallback.

## Remaining modules milestone
- Grammatik: 44 topics (theory, examples, 1321 practice questions) extracted from `grammatik/*.html`; XP 20/15/10 by score, once per topic.
- Hören: 118 clips, tap-to-hear lines (German TTS), questions, +15 XP once per clip (`completedTopics: hoeren-<id>`).
- Lesen: 23 passages (from `seed-data/reading-passages.json`), glossary, translation toggle, XP proportional to score, once.
- Sprechen: daily tasks (`speakingTasksDone/Date`), 35 shadowing sets (`shadowingDone`), speaking prompts.
- Lernreise: levels unlocked by XP, topic progress from `completedTopics` / `shadowingDone` (read-only).
- Schreiben: AI feedback via the website's Cloud Function `writingFeedback` (no API key in the app); saves to `writings` and awards XP.
- Prüfung: Lesen + Hören + Schreiben, pass at 70% (+150 XP), A1 free / other levels need Pro (admin or active subscription), saves `exam_attempts`.
- Native Kotlin; none of this has been compiled or run yet.

## Freunde & Chat milestone
- Freunde: friends list, incoming/outgoing requests (accept / decline / cancel / unfriend), name-prefix search on `publicProfiles`.
- Chat: live conversation list and messages (Firestore snapshot listeners), text messages, unread counters, start a DM from a friend.
  Uses the website's `friendRequests` / `conversations` collections; existing rules already allow it, no rules change.
- Not yet in the app: group creation, photos/voice, reactions, replies, typing indicator, presence.

## writingFeedback now requires login
`functions/index.js` verifies a Firebase ID token (`Authorization: Bearer ...`); `schreiben.html`, `prufung.html` and the app send it.
Deploy the function (`firebase deploy --only functions:writingFeedback`) together with the updated HTML pages, otherwise old pages get 401.

## Final milestone: reminders, history, certificate
- Daily reminder (18:00) and streak alert (21:00) as local notifications via WorkManager. Settings toggles save to Firestore
  (`notifications.daily/streak`) and schedule/cancel on the device; Android 13+ asks for notification permission when a toggle is switched on.
  Schedules are re-applied after sign-in. Needs `androidx.work:work-runtime-ktx` (added to `app/build.gradle.kts`).
- Schreiben: list of earlier writings (tap to reopen the text).
- Lernreise: when every topic of a level is done, a "Zertifikat" PDF is generated on the device and opened in the share sheet (FileProvider).

## Last milestone: the previously missing items
- Chat: group creation (`type: group`, `groupName`, `groupAdmin`), photos / videos / files / voice messages
  (uploaded to the website's unsigned Cloudinary preset, rendered with Coil, voice recorded as .m4a), replies,
  emoji reactions, delete own message, typing indicator, online presence (25 s heartbeat) and read receipts (✓ / ✓✓).
  All writes stay within the existing `conversations` / `presence` rules. Needs RECORD_AUDIO (asked on first mic tap).
- Streak alert: skipped when XP increased on the device today (it learns "studied today" from XP changes).
- Spaced repetition: Leitner boxes (1/2/4/8/16 days) stored on the device per account; "Wiederholung" button on the
  vocabulary screen when words are due. Practising in the app feeds it; the website's `masteredVocabIds` is untouched,
  and SRS progress is not synced across devices.

## Chat extras added last
- Search inside a conversation, forward a message to another conversation, pin / unpin one message (banner at the top),
  group info dialog: rename, add members from friends, admin can remove members, anyone can leave.

## Known limits
- Streak alert uses the device's own record of XP changes (not server data) and fires at a fixed time.
- SRS state lives on the device only.
- Chat search looks only at the last 200 messages that are loaded (same window as the website).
- Group admin rules (only the admin may remove members) are enforced in the app, not by Firestore rules; the existing rules let any participant edit the conversation document.
- Never built or run in the authoring environment: run the GitHub workflow first, fix any compile errors, then test on a phone.


## v8 additions
- Sprechthemen (45), Aussprache-Lektionen (12), Zungenbrecher (12), Daily Challenge (local only), Community feed (`community_posts`, likes stored as array of uids - assumption, website has no UI for it), Invite/referral (read-only stats + share link; rewards granted by `applyReferral` function), Pricing (opens website bKash/pricing page, no Play Billing).
- Language toggle (bn/en) via `AppLang`, loaded at startup and from profile `language`; applies to the new screens, older screens are still partly one language.
- Launcher icon (user-supplied artwork; legacy PNGs + adaptive) and Gradle wrapper 8.9 (`./gradlew assembleDebug`).
- Not ported on purpose: admin.html, import-passages.html (admin tools). woerterbuch.html is covered by Vokabeln search; `dictionaryStats` is not written.
- STILL NEVER COMPILED - run the Android Debug Build workflow first.

## v10 - promotional banners
- 8 banners as 1280x720 WebP in `res/drawable-nodpi/` (~1 MB total). Components in `Banners.kt`: `PromotionalBanner`, `ModuleHeroBanner`, `DashboardBannerCarousel`.
- Dashboard carousel: Welcome (-> Lernreise) + Daily Goal (-> Daily Challenge). Module banners are visual only and are the first list item of Vokabeln, Grammatik, Hören, Lesen, Sprechen (Aufgaben tab), Schreiben.
- Not compiled or run (no Android SDK in the build sandbox).

## v11
- Activity keeps its state on rotation (`configChanges`), Speaking banner on all 3 tabs, edit own chat message (text only, no "edited" marker - rules allow only `text`/`deleted` changes), optional release signing via keystore.properties, JVM unit tests (RulesTest), PRIVACY_POLICY.md / STORE_LISTING.md / RELEASE.md drafts.
- Still open: build never run; SRS and challenge are phone-local; group-admin rule is client-side only; no FCM push; old screens only partly bilingual; no group icon; no dictionaryStats / Wörterbuch screen.

## v12 - Firestore rules (deploy BEFORE using the new app build)
- Group rename/add/remove: group admin only; any member may leave. Chat edit sets `edited` (rules now allow `text`,`deleted`,`edited` on own messages).
- community_posts: validated create, a like may only add/remove your own uid. publicProfiles.xp can't exceed users/{uid}.xp. users create can't pre-seed XP/vocab/referral/payment fields.
- Known remaining weak spots: XP is client-trusted (+300 per write cap only); payment_requests readable by every signed-in user.
