# Version History & Feature Changelog

Below is the detailed history of features, bug fixes, and improvements grouped by their specific application versions. The versions strictly reflect the changes made in the `app/build.gradle` file (`versionName` & `versionCode`) and map directly to the exact Git commits merged between each version bump.

---

## 🚀 Version 1.1.9 (Upcoming / Unreleased)
**Version Code: 19**

### New Features & Enhancements
- **App Version Tracking:** Added "App Info API" for tracking version information, enforcing updates, and recommending new application versions on the dashboard.
- **Sync & Logging System:** Added a background sync channel. 
- **Remote Telemetry:** Integrated remote log issue fixes and log file upload from the hub. Added notification and remote log integration.
- **Database & UI:** Cleared DB and added some topics along with associated UI changes.

---

## 📦 Version 1.1.8
**Version Code: 18**

### Bug Fixes
- **Video Playback:** Explicitly handled "video cut" logic during video playback.
- **Packaging:** Excluded AIDL files (`**/*.aidl`) during packaging options in `build.gradle` to avoid conflicts.

---

## 📦 Version 1.1.7
**Version Code: 17**

### General
- Version bump for deploying the new application to the App Store.

*(Note: Version numbers skipped 1.1.6 directly jumping to 1.1.7)*

---

## 📦 Version 1.1.5
**Version Code: 15**

### Bug Fixes
- **Zoom/Live Sessions:** Resolved scroll issues in the live session tab permanently.
- **PDF Viewer:** Resolved PDF spacing and layout issues.
- **General Fixes:** General bug fixes applied for stability.

---

## 📦 Version 1.1.4
**Version Code: 14**

### New Features & Enhancements
- **Video Progress Logic:** Added a feature to show the completion tick only after **75% actual watch time** (ignoring seek/drag). If a user attends a live session, the tick shows immediately. Hid the progress section on the course home screen.
- **Assignments:** Updated assignment UI. The specific assignment/unit name is now dynamically displayed in due-date messages (e.g., "Unit 1 due in 5 days"). Click events for unsupported assignment content now appropriately handled from the home tab.
- **Notifications & Deep Linking:** Fixed the 1-click functionality in mobile notifications. Deep links now redirect users straight to the Zoom join meeting screen. Announcement and notification redirections completed.
- **Dashboard Navigation:** Dashboard cards now dynamically redirect users to relevant sections (e.g., clicking “Badges Earned” redirects to the “My Achievements” page). Added a scroll bar.
- **Profile UI:** Added the user's profile picture directly to the bottom navigation bar. Replaced the "Student" label with "User" across the Leaderboard.
- **Leaderboard:** Changed the University API in the leaderboard.
- **Component Support:** Added support for **Feedback blocks** in courses.
- **Downloads:** Disabled the "Wi-Fi only" default configuration for downloads. Improved the download UI.
- **Wishlist:** Finalized "Wish List" working capabilities.
- **Course Home:** Removed empty green tags from course homes ("welcome back").

### Bug Fixes
- **Images & Responsiveness:** Fixed an issue where course banner images were getting stretched and distorted on mobile. They now maintain a responsive `3.5:1` aspect ratio (four screens impacted: Dashboard banner, My Courses, Course Detail, Course Home). Resolved profile image cropping issues (specifically for Samsung devices). Fixed download image rendering issues.
- **UI Tweaks:** Resolved keyboard overlapping issues, tag scrolling issues, and made resume blocks fully visible. Made long course names fully visible without truncation. Fixed Edit Profile bugs and loading issues on the Progress tab.

---

## 📦 Version 1.1.1
**Version Code: 11**

### Enhancements
- **UI Tweaks:** Added bold font weights for assignment due dates to improve readability. 

---

## 📦 Version 1.1.0
**Version Code: 10**

### New Features & Enhancements
- **Discovery Enhancement:** Significantly updated the Discovery UI and enhanced the "Explore Courses" section.

### Bug Fixes
- **Video Player:** Fixed video player issue where player status wasn't correctly updating on pause. Fixed video full-screen issues.
- **Crash Fixes:** Repaired the "Mark Complete" block bugs causing crashes. General filter logic repairs and crash resolutions. Fixed dark theme UI inconsistencies. Removed "full profile" restrictive conditions.

---

## 📦 Version 1.0.9
**Version Code: 9**

### Build Improvements
- **Firebase Crashlytics:** Enabled `mappingFileUploadEnabled true` in the release build to improve crash report readability.

---

## 📦 Version 1.0.8
**Version Code: 8**

### New Features
- **Zoom PIP:** Added Picture-in-Picture (PIP) mode for Zoom meetings, allowing users to minimize the stream while using other parts of the app.

### Bug Fixes & Build Options
- **Orientation:** Fixed global screen rotation issues.
- **Build Optimization:** Added `shrinkResources true` to the release build configuration to reduce APK/AAB size.

---

## 📦 Version 1.0.7 & 1.0.6
**Version Code: 7 & 6**

### New Features & Enhancements
- **Deep Linking:** Added comprehensive deep-link support across the app (Course content, Dashboard, Profile, Login, Password Reset).
- **WebViews:** Added secure WebViews with full access and popup support for external content/forms.
- **Course Registration:** Added a dynamic course registration flow with automatic form pre-filling based on API responses. Added an "Others" option to college selection dropdowns.
- **XBlock Support:** Added widespread support for multiple OpenEdX block types, including SCORM blocks and PDF completion functionality.
- **Crash Reporting:** Integrated Bugsee for live crash reporting and analytics.
- **Terminology:** Replaced "Sign in" with "Log in" everywhere to match web parity. Added an exit dialog to Zoom meetings.

---

## 🏗 Initial Releases (1.0.0 - 1.0.5)
*Base releases extending the open-source OpenEdX App framework.*

- **Authentication:** Added OTP (WhatsApp/SMS) verification and API integration. Integrated Social Login (Google). Removed mobile number requirement from standard email signup.
- **Dashboard & Courses:** Built the custom Dashboard UI with horizontal carousels. Added Achievements, Wishlist, and Recommendations APIs and screens. Added Course Announcements directly to the Course Home screen.
- **Zoom & Live Sessions:** Added native Zoom Meeting SDK integration. Added the Live Sessions tab and attention popups.
- **Leaderboard & Gamification:** Built the Leaderboard UI and integrated backend APIs to show top learners.
- **Profile & Settings:** Completely redesigned the profile screen with new redirections (Logout, Share, Settings).
- **Analytics:** Added Segment SDK and Braze integration for user analytics.