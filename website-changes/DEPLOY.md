# Website-side changes (apply to the Deutsch-Lernen website repo, NOT part of the Android build)

Copy these files over the same paths in the website repo, then deploy in this order:

1. `firestore.rules`            -> `firebase deploy --only firestore:rules`  (do this first: the app's chat edit / group rules need it)
2. `functions/index.js`        -> `firebase deploy --only functions:writingFeedback`  (now requires a Firebase ID token)
3. `schreiben.html`, `prufung.html` -> publish on Netlify (they now send the ID token)

Steps 2 and 3 must go out together, otherwise the old pages get 401 from writingFeedback.
