# Argo GPS Android

Android app for GPS fare tracking, trip history, tariff settings, and live Sharelok friend locations. A foreground location service keeps location updates active when the screen is off. The supplied Argo GPS image is the app icon.

## App features

- Start and finish a fare-meter trip, with distance, elapsed time, average speed, a route map, and configurable base/per-kilometer fares.
- Save completed trips, view their recorded routes, and delete them from local history.
- Share the device's six-digit code and current location through Firebase Realtime Database at `/shares/{sixDigitCode}`.
- Look up a friend's six-digit code, view friends on an OpenStreetMap map, and open a friend's location in a maps app.

## Firebase setup

1. In Firebase Console, enable **Authentication → Sign-in method → Anonymous**.
2. Find the project's Web API Key in **Project settings → General**.
3. Add this line to the root `local.properties` (do not commit that file):

   ```properties
   FIREBASE_WEB_API_KEY=your_web_api_key
   ```

4. Publish `database.rules.json` from **Realtime Database → Rules**. These rules require Firebase authentication and only let the anonymous account that first created a share code update that record. Authenticated users can read presence records to support sharing by code.
5. Open the project in Android Studio and run the `app` configuration on an Android device. Start a trip from the app and allow precise location and notifications.

The app uses the configured Realtime Database URL. Location updates are sent every five seconds while the foreground service is active; the latest share record includes coordinates, GPS accuracy, fare distance, trip duration, and update time. API keys are not checked into source control.

## Build and download an APK with GitHub Actions

1. In the repository, open **Settings → Secrets and variables → Actions → New repository secret**.
2. Name the secret `FIREBASE_WEB_API_KEY` and set its value to the Firebase project's Web API Key.
3. Open **Actions → Build Android APK → Run workflow**.
4. When the workflow succeeds, download the `Argo-GPS-debug` artifact from its run page, extract the ZIP, and install `app-debug.apk` on the Android device. Allow installation from that browser or file manager if Android prompts you.

The build workflow does not run until manually triggered, so it will not start without the API-key secret.

## Location behavior

Tracking continues with the screen off and while the app is backgrounded, as long as the Android foreground-service notification remains active and the user has not force-stopped the app. Android can still stop services under extreme battery or vendor restrictions. Excluded inaccurate fixes and implausible GPS jumps do not add to the fare distance.

The app stores settings, friends, and trip history locally on the device. The provided Argo GPS image is used as the application icon.
