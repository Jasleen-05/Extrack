# Extrack

An Android Studio MVP for quick daily expense logging and budget tracking. The app keeps a local SQLite cache for a responsive interface and syncs each signed-in user's profile, budgets, categories, and expenses to that user's Cloud Firestore records.

## Current features

- Dashboard with today's remaining spend, monthly spend, and monthly remaining.
- Monthly and category limits, with a flexible daily allowance calculated from the remaining monthly budget.
- Rent, bill subcategories, and individual subscription plans can be configured to repeat monthly until changed; daily Travel can be set for every day or weekdays only.
- A configurable weekend boost, defaulting to 25% more flexible allowance on Saturdays and Sundays while keeping the monthly cap intact.
- Fast expense entry: amount, one-tap category, optional merchant/note, and quick amount buttons.
- Tap a recent expense to edit its amount, category, or note, or delete it with confirmation.
- Separate categories for Rent, Mobile recharge, and Blinkit, alongside groceries and the other everyday categories.
- Expandable Bills & utilities and Subscriptions groups, with custom categories available at the root and inside either group.
- Recent expenses and category progress bars.
- Optional daily spend reminder around 9 AM, with Android notification permission requested only when the user enables it.
- Firebase Authentication email/password sign-in and registration.
- A separate profile page with editable name, verification status, account ID, monthly spending summary, and sign-out.
- Per-user Firestore storage for profile details, budgets, categories, expenses, and recurring expense schedules.
- One-time import of existing local spending data into a new Firebase account when the account email matches the saved local profile.
- Local persistence across app restarts, with Firestore's Android offline cache queuing writes while offline.

## Open in Android Studio

Open this `Extrack` folder as an existing project. The project uses Kotlin with XML layouts and a Gradle wrapper. Android Studio will sync the Gradle project and install any missing Android SDK components.

## Firebase setup

1. Create a Firebase project in the Firebase Console.
2. Add an Android app with package name `com.extrack.app`.
3. Download `google-services.json` and put it in this project's `app/` folder.
4. In Firebase Authentication, enable the Email/Password provider.
5. Create a Cloud Firestore database.
6. Publish the rules from `firestore.rules` in the Firestore Rules tab.
7. Sync the project in Android Studio, then run it on the phone.

Until `app/google-services.json` is added, the project can compile but Firebase sign-in will display a setup message. Never use open Firestore rules for deployment; the included rules scope reads and writes to the signed-in user's UID.
