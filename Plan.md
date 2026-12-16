# Make Your Phone Yours — Architecture & Implementation Plan

> **Scope:** v1 establishes the extensible multi-module Android toolkit shell and delivers **Feature 1: App & Web Blocker**. Future features (such as **Feature 2: Custom News Portal WebView**) are accounted for in the architecture so they plug in cleanly later, and are explicitly out of scope for v1 implementation.

---

## 1. Product Vision & Goals

- **App Name:** Make Your Phone Yours (`com.makeyourphoneyours`)
- **Distribution:** Personal use only (sideloaded APK). Because it is not distributed through Google Play, it can freely leverage Android's `AccessibilityService`, `QUERY_ALL_PACKAGES`, and system overlays without Play Store policy restrictions.
- **Primary Goal (Feature 1 — App & Web Blocker):** Eliminate mindless time spent on social media apps and websites using strict daily budgets, per-day schedules, timely cutoff warnings, and active waiting friction whenever the user tries to relax a limit in a weak moment.
- **Extensibility Goal:** Build the application from day one as a modular **Feature Hub** where independent personal tools live in isolated Gradle feature modules and register themselves dynamically into the Home screen and navigation graph.

---

## 2. Confirmed Requirements Summary

| Area | Decision |
| --- | --- |
| **Distribution & Platform** | Personal sideloaded APK; Native Kotlin + Jetpack Compose (Material 3 Dynamic Color); `minSdk = 30` (Android 11+), `targetSdk = 35` |
| **Project Structure** | Multi-module Gradle architecture (`:app`, `:core:*`, `:feature:blocker`) |
| **Top-Level Navigation** | Feature Hub Home screen displaying modular `AppFeature` status cards; tapping a card opens that feature |
| **Targets & Grouping** | Supports **both** individual app/website timers **and** shared groups (e.g., Instagram app + `instagram.com`, or an "All Social Media" pool) |
| **Timer Values** | `15m` to `12h` in 15-minute increments, plus `0m (Always Blocked)` and `No Limit` |
| **Daily Window** | Local `00:00:00` to `23:59:59`, resetting automatically at midnight |
| **Per-Day Scheduling** | Default `"Same every day"`, with a toggle for custom per-day limits (Mon–Sun) |
| **Tracking Mechanism** | `AccessibilityService`-only foreground tracking (no `UsageStats` / `Usage Access` prompt, no local VPN conflict). Counting starts from rule creation consistently for both apps and websites |
| **Website Blocking** | `AccessibilityService` URL-bar extraction across major Android browsers (Chrome, Brave, Firefox, Edge, Samsung Internet, etc.) |
| **Patience Gate (Wait Friction)** | Active on-screen countdown (default `2m`, configurable `30s`–`2m`). Leaving the screen/app or locking the phone resets the countdown |
| **Asymmetric Rules** | **Tightening is instant** (new rules, lower limits, adding targets, longer wait time). **Loosening requires the Patience Gate** (higher limits, removing targets, pausing/deleting rules, shorter wait time) |
| **Self-Control Guard** | **Opt-in toggle** (off by default). When enabled, opening Android Settings to disable Accessibility, force-stop, or uninstall this app triggers the Patience Gate, granting a 5-minute temporary unlock window upon completion |
| **Warnings & Enforcement** | Heads-up notifications at `5m` and `1m` remaining; full-screen `"Time's Up"` block screen; smart `GLOBAL_ACTION_BACK` for blocked websites so unblocked browser tabs remain usable |
| **Usage Visibility** | Today's live progress bars + lightweight 7-day daily usage history per rule |

---

## 3. Tech Stack & Dependencies

- **Language:** Kotlin (2.x) with Kotlin Coroutines & `Flow`
- **UI:** Jetpack Compose (Compose BOM) + Material 3 (`dynamicDarkColorScheme` / `dynamicLightColorScheme`), Navigation Compose
- **DI:** Hilt (`@HiltAndroidApp`, `@AndroidEntryPoint`, `@IntoSet` multibinding for `AppFeature` registry)
- **Persistence:**
  - Room (with KSP) for structured rules, schedules, targets, and daily usage logs
  - Jetpack DataStore (Preferences) for lightweight settings (`patienceGateSeconds`, `selfControlGuardEnabled`)
- **Build Configuration:** Kotlin DSL (`build.gradle.kts`) + Gradle Version Catalog (`gradle/libs.versions.toml`)
- **Testing:** JUnit 5, MockK, Kotlinx Coroutines Test, Turbine (Flow testing), Room in-memory testing, Compose UI Test

---

## 4. Multi-Module Architecture & Future Extensibility

### Why Feature-Owned Databases Keep `:core` Lean
Rather than placing every feature's Room entities inside a monolithic `:core:database` module, **each feature module owns its own Room database** (e.g., `BlockerDatabase` inside `:feature:blocker`).
- Adding Feature 2 (`:feature:news`) or Feature 3 later requires **zero changes** to `:feature:blocker` or `:core` database schemas/migrations.
- Each feature stays independently testable, and `:core` remains strictly focused on shared primitives (`TimeProvider`, UI components, and the `AppFeature` contract).

### Module Dependency Graph

```mermaid
flowchart TD
    app[":app\n(MainActivity, Hub Home, NavHost, Global Settings)"]
    coreApi[":core:feature-api\n(AppFeature interface, FeatureMeta)"]
    coreUi[":core:ui\n(Material 3 Theme, Shared Components, Formatters)"]
    coreCommon[":core:common\n(TimeProvider, DispatcherProvider, DomainNormalizer)"]
    featBlocker[":feature:blocker\n(Blocker UI, Room DB, DataStore,\nAccessibilityService, BlockedActivity, PatienceGate)"]
    featNews[":feature:news (Future Milestone)\n(Custom News Portal WebView)"]

    app --> coreApi
    app --> coreUi
    app --> coreCommon
    app --> featBlocker
    app -.-> featNews

    featBlocker --> coreApi
    featBlocker --> coreUi
    featBlocker --> coreCommon

    featNews -.-> coreApi
    featNews -.-> coreUi
    featNews -.-> coreCommon
```

### `AppFeature` Contract (`:core:feature-api`)

Every feature implements `AppFeature` and binds it into Hilt's `Set<AppFeature>` via `@Binds @IntoSet`:

```kotlin
interface AppFeature {
    val id: String
    val title: String
    val subtitle: String
    val icon: ImageVector
    val rootRoute: String
    val sortOrder: Int

    @Composable
    fun DashboardCard(
        onOpenFeature: () -> Unit,
        modifier: Modifier = Modifier
    )

    fun NavGraphBuilder.registerGraph(navController: NavHostController)
}
```

When `:feature:news` is built later, it simply implements `AppFeature`, binds it `@IntoSet`, and `:app` adds `implementation(project(":feature:news"))`—the Feature Hub Home screen and `NavHost` pick it up automatically without modifying `:feature:blocker`.

---

## 5. Data Model & Persistence (`:feature:blocker`)

### Room Schema (`BlockerDatabase`)

1. **`BlockRuleEntity`** (`block_rules`)
   - `id: Long` (PK, autoGenerate)
   - `name: String` (e.g., `"Instagram"`, `"Social Media Pool"`)
   - `isEnabled: Boolean`
   - `useCustomDailySchedule: Boolean` (default `false` → `"Same every day"`)
   - `defaultLimitMinutes: Int` (`0 = Always Blocked`, `15..720` in 15m steps, `-1 = No Limit`)
   - `createdAtEpochMs: Long`
   - `updatedAtEpochMs: Long`

2. **`RuleDayScheduleEntity`** (`rule_day_schedules`)
   - `ruleId: Long` (FK → `BlockRuleEntity.id` `ON DELETE CASCADE`)
   - `dayOfWeek: Int` (`1..7`, ISO-8601 Monday=1 .. Sunday=7)
   - `limitMinutes: Int` (`0`, `15..720` step 15, or `-1`)
   - **Primary Key:** `(ruleId, dayOfWeek)`

3. **`RuleTargetEntity`** (`rule_targets`)
   - `id: Long` (PK, autoGenerate)
   - `ruleId: Long` (FK → `BlockRuleEntity.id` `ON DELETE CASCADE`)
   - `targetType: TargetType` (`APP` | `WEBSITE`)
   - `identifier: String` (Android package name e.g. `com.instagram.android`, or normalized domain e.g. `instagram.com`)
   - `displayName: String`
   - **Unique Index:** `(targetType, identifier)` — guarantees an app or website belongs to at most one rule, preventing conflicting timers.

4. **`DailyUsageEntity`** (`daily_usage`)
   - `ruleId: Long` (FK → `BlockRuleEntity.id` `ON DELETE CASCADE`)
   - `dateIso: String` (`YYYY-MM-DD` in device local timezone)
   - `usedSeconds: Int`
   - `warning5mSent: Boolean`
   - `warning1mSent: Boolean`
   - `lastUpdatedEpochMs: Long`
   - **Primary Key:** `(ruleId, dateIso)`
   - **Retention:** Retain the last 30 days locally; display the trailing 7 days in the Rule Detail history view; prune records older than 30 days at midnight rollover.

### DataStore (`BlockerSettings`)

- `patienceGateSeconds: Int` — default `120`, clamped to `30..120`
- `selfControlGuardEnabled: Boolean` — default `false`

---

## 6. Core Tracking & Blocking Engine (`BlockerAccessibilityService`)

### Required Permissions & Manifest Declarations

- `android.permission.BIND_ACCESSIBILITY_SERVICE` (user enables in Accessibility Settings; configured via `res/xml/blocker_accessibility_config.xml` with `canRetrieveWindowContent="true"`, `accessibilityEventTypes="typeWindowStateChanged|typeWindowContentChanged"`, `accessibilityFeedbackType="feedbackGeneric"`)
- `android.permission.QUERY_ALL_PACKAGES` (to list all installed launchable apps in the target picker)
- `android.permission.SYSTEM_ALERT_WINDOW` (to reliably launch `BlockedActivity` and `PatienceGateActivity` from the background service on Android 11+)
- `android.permission.POST_NOTIFICATIONS` (for 5m/1m advance warnings and optional status notifications on Android 13+)
- `android.permission.RECEIVE_BOOT_COMPLETED` (re-initialize schedule/state awareness on reboot)
- `android.permission.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` (optional onboarding step to prevent OEM task killers from stopping the service)

### Foreground Session State Machine

1. **Event Ingestion:**
   - Listens to `TYPE_WINDOW_STATE_CHANGED` (app switches, dialogs, Activities) and debounced `TYPE_WINDOW_CONTENT_CHANGED` (browser URL changes within the active window).
   - Resolves the current foreground target:
     - First checks if `packageName` matches a tracked `APP` target.
     - If `packageName` is a supported browser (or Chrome Custom Tab), extracts the URL via `BrowserUrlExtractor`, normalizes it via `DomainNormalizer`, and checks if it matches a tracked `WEBSITE` target.
2. **Monotonic Time Accounting:**
   - Uses `SystemClock.elapsedRealtime()` for elapsed active duration (immune to manual system clock changes).
   - A 1-second coroutine ticker runs **only** while an active tracked rule target is in the foreground **and** `PowerManager.isInteractive == true`.
   - Usage deltas are flushed to Room every **10 seconds**, and immediately upon: target switch, screen off, limit reached, service pause/destroy, or midnight rollover.
3. **System Broadcasts & Midnight Rollover:**
   - Registers dynamically for `Intent.ACTION_SCREEN_OFF`, `Intent.ACTION_USER_PRESENT`, and `Intent.ACTION_DATE_CHANGED`.
   - Every ticker cycle also checks `LocalDate.now()` against the active session date so `23:59:59 → 00:00:00` transitions cleanly reset into the new day's `DailyUsageEntity` even if the user is actively using a tracked app across midnight.

### Browser URL Extraction (`BrowserUrlExtractor`)

| Browser | Package Name | Known URL Bar View ID |
| --- | --- | --- |
| Google Chrome | `com.android.chrome` | `com.android.chrome:id/url_bar` |
| Chrome Beta / Dev / Canary | `com.chrome.beta`, `com.chrome.dev`, `com.chrome.canary` | `<pkg>:id/url_bar` |
| Brave | `com.brave.browser` | `com.brave.browser:id/url_bar` |
| Firefox | `org.mozilla.firefox` | `org.mozilla.firefox:id/mozac_browser_toolbar_url_view` |
| Microsoft Edge | `com.microsoft.emmx` | `com.microsoft.emmx:id/url_bar` |
| Samsung Internet | `com.sec.android.app.sbrowser` | `com.sec.android.app.sbrowser:id/location_bar_edit_text` |
| Opera | `com.opera.browser` | `com.opera.browser:id/url_field` |
| Vivaldi | `com.vivaldi.browser` | `com.vivaldi.browser:id/url_bar` |
| DuckDuckGo | `com.duckduckgo.mobile.android` | `com.duckduckgo.mobile.android:id/omnibarTextInput` |
| Kiwi Browser | `com.kiwibrowser.browser` | `com.kiwibrowser.browser:id/url_bar` |

- **Address Bar Focus Guard:** If the URL bar node has `isFocused == true` (the user is actively typing a search query or URL), URL extraction is skipped until focus leaves/navigation commits, preventing false blocks mid-keystroke.
- **Fallback Heuristic:** If a browser update renames a view ID or an unlisted Chromium browser is used, scan top toolbar `EditText`/`TextView` nodes matching a URL/domain pattern (excluding focused input fields).
- **Domain Normalization (`DomainNormalizer`):**
  - Strips scheme (`https://`), path, query, fragment, port, and leading `www.` / `m.` prefixes, lowercasing the host.
  - Matching rule: entering `instagram.com` matches `instagram.com` and any subdomain (`www.instagram.com`, `m.instagram.com`, `l.instagram.com`). Entering an explicit subdomain such as `music.youtube.com` matches only `music.youtube.com` (and its deeper subdomains), leaving `youtube.com` unaffected unless also added.

### Enforcement & Advance Warnings

- **Advance Warnings:**
  - When a rule's effective daily limit is `> 5m` and remaining time drops to `<= 300s` (`warning5mSent == false`), send a heads-up notification (`"5 minutes left for <Rule Name>"`) and mark `warning5mSent = true`.
  - When effective daily limit is `> 1m` and remaining time drops to `<= 60s` (`warning1mSent == false`), send a heads-up notification (`"1 minute left for <Rule Name>"`) and mark `warning1mSent = true`.
- **App Cutoff (`usedSeconds >= limitMinutes * 60` or `limitMinutes == 0`):**
  - Launch `BlockedActivity` with `FLAG_ACTIVITY_NEW_TASK | FLAG_ACTIVITY_CLEAR_TOP | FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS` (debounced e.g. 500ms to prevent launch storms).
  - `"Go Home"` executes `GLOBAL_ACTION_HOME`.
- **Website Cutoff:**
  - Trigger `performGlobalAction(GLOBAL_ACTION_BACK)` to step the browser back off the blocked URL/tab, followed immediately by launching `BlockedActivity`. When the user dismisses or returns to the browser, unblocked sites remain usable.

### Self-Control Guard (Opt-In)

- Controlled by `selfControlGuardEnabled` (default `false`).
- When enabled, if `BlockerAccessibilityService` detects Android Settings (`com.android.settings`) or Package Installer (`com.google.android.packageinstaller` / `com.android.packageinstaller`) displaying Accessibility settings or `"Make Your Phone Yours"` App Info / Uninstall controls:
  - Check in-memory `settingsUnlockUntilElapsedMs`.
  - If current `elapsedRealtime()` exceeds `settingsUnlockUntilElapsedMs`, immediately launch `PatienceGateActivity` in `SETTINGS_UNLOCK` mode.
  - Completing the countdown sets `settingsUnlockUntilElapsedMs = elapsedRealtime() + 5 * 60 * 1000L` (a **5-minute Settings unlock window**) so the user is never permanently locked out of their device settings.

---

## 7. Anti-Impulse Friction ("Patience Gate") Specification

### `LooseningDetector` Rules Matrix

`LooseningDetector` compares the persisted state against the proposed state and returns either `Instant` (tightening/neutral) or `RequiresPatienceGate(reasons: List<String>)` (loosening):

| Action | Classification | Requires Patience Gate? |
| --- | --- | --- |
| Creating a brand-new rule | Tightening | No (Instant) |
| Enabling a disabled rule | Tightening | No (Instant) |
| Adding an app or website target to a rule | Tightening | No (Instant) |
| Decreasing any day's limit (`No Limit` → timed, or `60m` → `30m`, or timed → `0m`) | Tightening | No (Instant) |
| Switching `"Same every day"` ↔ `"Custom per day"` when no day's effective limit increases | Tightening / Neutral | No (Instant) |
| Increasing `patienceGateSeconds` (e.g., `60s` → `120s`) | Tightening | No (Instant) |
| Enabling `selfControlGuardEnabled` | Tightening | No (Instant) |
| **Increasing any day's limit** (`0m` → timed, `30m` → `60m`, or timed → `No Limit`) | **Loosening** | **Yes** |
| **Removing an app or website target** from a rule | **Loosening** | **Yes** |
| **Disabling / pausing an active rule** | **Loosening** | **Yes** |
| **Deleting an existing rule** | **Loosening** | **Yes** |
| **Decreasing `patienceGateSeconds`** (e.g., `120s` → `30s`) | **Loosening** | **Yes** |
| **Disabling `selfControlGuardEnabled`** | **Loosening** | **Yes** |
| **Opening protected Android Settings** while Self-Control Guard is on | **Guard Bypass** | **Yes** |

### Active Countdown UX & Lifecycle Rules

- Displays the exact pending change(s) (e.g., `"Increasing Instagram daily limit from 30m to 45m"`), calm reflection copy, and a circular progress countdown (`2:00` → `0:00`).
- Sets `WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON` while the Patience Gate is visible so screen auto-off does not accidentally abort a valid wait.
- Observes `Lifecycle.Event.ON_PAUSE` / `ON_STOP`: **leaving the screen, switching apps, or locking the phone immediately cancels and resets the countdown back to full duration**.
- Primary action while waiting: `"Cancel & Keep Limit"` (always enabled).
- `"Confirm Change"` remains disabled until the timer hits `0:00`.

---

## 8. Screen Map & User Flows

1. **Feature Hub Home Screen (`:app`)**
   - Header (`"Make Your Phone Yours"`) + global Settings button.
   - Accessibility Health alert banner if `BlockerAccessibilityService` is disabled.
   - Lazy list/grid of registered `AppFeature.DashboardCard()` entries (v1: Blocker summary showing active rules & total time remaining/used today).
2. **Permission Setup & Health Screen (`:feature:blocker`)**
   - Step-by-step live status checks & one-tap deep links to Android Settings for:
     1. Accessibility Service (`BlockerAccessibilityService`) — Required
     2. Display Over Other Apps (`SYSTEM_ALERT_WINDOW`) — Required
     3. Notifications (`POST_NOTIFICATIONS`) — Recommended (for 5m/1m warnings)
     4. Battery Optimization Exemption — Optional (with OEM guidance)
3. **Blocker Dashboard (`:feature:blocker`)**
   - Lists all rules with: Rule Name, target summary/icons, today's effective limit badge (`0m Blocked`, `30m`, `No Limit`), live progress bar (`18m / 30m used`), quick-toggle switch (toggling OFF triggers Patience Gate), and FAB (`+ Add Rule`).
   - Top bar shortcut to **Blocker Settings** (Patience Gate duration slider `30s`–`120s`, Self-Control Guard toggle).
4. **Rule Detail & 7-Day History Screen (`:feature:blocker`)**
   - Today's detailed countdown/usage card + target chips (installed app icons + website globe badges).
   - Lightweight 7-day bar chart comparing each day's usage against that day's scheduled limit.
   - Actions: `Edit Rule`, `Enable/Disable`, `Delete Rule`.
5. **Create / Edit Rule Screen (`:feature:blocker`)**
   - Rule Name input (auto-suggested when picking a single target).
   - Multi-Target Picker: searchable list of installed user apps (excludes system clutter, shows apps already assigned to another rule as disabled/labeled) + Website domain input with live normalization preview (`instagram.com`).
   - Schedule Editor: `"Same every day"` toggle (default ON) vs Mon–Sun tabs/rows.
   - Duration Picker: quick presets + stepped slider/stepper (`0m Always Blocked`, `15m`..`12h` in 15m steps, `No Limit`).
   - Save runs `LooseningDetector`: instant save if tightening/new; routes through Patience Gate if loosening.
6. **Patience Gate Screen / `PatienceGateActivity` (`:feature:blocker`)**
   - Shared composable used both inline in Compose navigation (for rule/settings edits) and hosted in `PatienceGateActivity` (for Self-Control Guard).
7. **Blocked ("Time's Up") Screen — `BlockedActivity` (`:feature:blocker`)**
   - Shows rule name, today's usage vs limit, `"Resets at 12:00 AM"`, prominent `"Go Home"` button, and secondary `"Edit Limit"` deep link into the rule editor (which still enforces the Patience Gate).

---

## 9. Edge Cases & Mitigations

| Edge Case | Mitigation |
| --- | --- |
| **User types a blocked domain in the browser search/address bar** | Ignore URL-bar text while `AccessibilityNodeInfo.isFocused == true`; only track/block once navigation commits and focus leaves the omnibox. |
| **Midnight rollover while using a tracked app/site** | Every 1s tick compares `LocalDate.now()` to the session's `dateIso`; on rollover, flushes the previous day's final seconds and starts fresh at `0s` for the new day. |
| **Removing the last target from an existing rule** | Validation prevents saving a rule with 0 targets; prompts to delete the rule instead (which passes through the Patience Gate). |
| **System clock tampering** | Session elapsed time uses monotonic `SystemClock.elapsedRealtime()`, not wall-clock deltas. |
| **Browser update changes URL-bar resource ID** | Primary lookup uses known ID table; fallback scans visible toolbar text nodes matching domain syntax when a browser package is active. |
| **Split-screen or Picture-in-Picture** | Inspect all active interactive windows via `AccessibilityService.getWindows()` (API 30+) rather than only `rootInActiveWindow` when checking foreground tracked targets. |
| **OEM aggressive background killing (Xiaomi, Samsung, OnePlus)** | Provide an in-app Battery Optimization exemption shortcut and OEM-specific autostart/lock-in-recents instructions on the Permission Health screen. |

---

## 10. Phased Implementation Plan & Verification Checklist

### Phase 1: Project Scaffold, Multi-Module Gradle Setup & Feature Hub Shell
- [ ] Initialize Android Gradle project (`minSdk = 30`, `targetSdk = 35`, Kotlin, Compose BOM, Hilt, Room, DataStore, `gradle/libs.versions.toml`).
- [ ] Create modules `:app`, `:core:feature-api`, `:core:ui`, `:core:common`, and `:feature:blocker` (stubbed `BlockerFeature` bound `@IntoSet`).
- [ ] Implement Material 3 Dynamic Color theme, `AppFeature` interface, Feature Hub Home screen, and top-level `NavHost`.
- **Verify:** `./gradlew assembleDebug` succeeds; launching on an emulator/device displays the Feature Hub Home screen with the Blocker card and navigates into the placeholder Blocker screen.

### Phase 2: Blocker Data Layer, Domain Logic & Unit Tests
- [ ] Implement `BlockerDatabase` entities, DAOs, foreign keys, unique `(targetType, identifier)` index, and `BlockerRepository`.
- [ ] Implement `BlockerSettingsDataStore` (`patienceGateSeconds`, `selfControlGuardEnabled`).
- [ ] Implement `DomainNormalizer`, `ScheduleResolver` (resolving effective limit for `DayOfWeek` + `LocalDate` rollover), and `LooseningDetector`.
- **Verify:** `./gradlew :feature:blocker:testDebugUnitTest :core:common:testDebugUnitTest` passes unit tests covering domain normalization, 15m/0m/unlimited schedule resolution, midnight rollover math, Room DAO constraints, and every tightening/loosening rule in `LooseningDetector`.

### Phase 3: Blocker UI, Rule Editor, 7-Day History & Lifecycle-Aware Patience Gate
- [ ] Build Permission Setup & Health screen.
- [ ] Build Blocker Dashboard with live `Flow`-backed progress bars and Blocker Settings screen.
- [ ] Build Rule Detail screen with 7-day usage vs limit bar chart.
- [ ] Build Create/Edit Rule screen (installed app picker via `PackageManager`, website domain input, daily vs custom Mon–Sun schedule editor).
- [ ] Build lifecycle-aware Patience Gate composable (`FLAG_KEEP_SCREEN_ON`, `ON_PAUSE`/`ON_STOP` auto-reset) wired to `LooseningDetector`.
- **Verify:** Instrumented/Compose UI tests + manual walkthrough verify rule creation is instant, loosening triggers the Patience Gate, backgrounding/locking resets the countdown, and 7-day history renders accurately.

### Phase 4: `BlockerAccessibilityService`, Browser URL Tracking, Warnings & Cutoff Enforcement
- [ ] Implement `BlockerAccessibilityService` foreground session tracker using `elapsedRealtime()` and 10s/event-driven Room flushes.
- [ ] Implement `BrowserUrlExtractor` across major browsers + focus guard.
- [ ] Implement 5m & 1m heads-up notification alerts (`NotificationHelper`) and `BlockedActivity` (with `GLOBAL_ACTION_HOME` and smart `GLOBAL_ACTION_BACK` for websites).
- [ ] Implement midnight rollover & `ACTION_DATE_CHANGED` / `ACTION_SCREEN_OFF` / `ACTION_USER_PRESENT` receivers.
- **Verify:** Real-device/emulator E2E verification:
  - App target counts down only while screen is on and app is in foreground, notifies at 5m & 1m, and blocks at cutoff.
  - Website target in Chrome/Firefox/Brave counts down on the blocked domain, pauses on unblocked domains, triggers `BACK` + `BlockedActivity` at cutoff, and leaves other tabs usable.
  - Typing a blocked domain in the address bar does not trigger a false block while focused.
  - Crossing midnight (or simulated date rollover via `Clock` / device date) resets daily usage cleanly.

### Phase 5: Optional Self-Control Guard & End-to-End Hardening
- [ ] Implement `PatienceGateActivity` and Settings/PackageInstaller detection in `BlockerAccessibilityService` gated by `selfControlGuardEnabled`.
- [ ] Implement 5-minute temporary unlock window (`settingsUnlockUntilElapsedMs`).
- [ ] Verify reboot persistence (`RECEIVE_BOOT_COMPLETED`), battery optimization prompt, and full regression suite (`./gradlew testDebugUnitTest lintDebug`).

### Future Milestone (Out of Scope for v1): Feature 2 — Custom News Portal WebView (`:feature:news`)
- Add `:feature:news` depending only on `:core:feature-api`, `:core:ui`, `:core:common`.
- Implement `NewsFeature : AppFeature` with `@Binds @IntoSet`, a Compose `WebView` screen, and its own Preferences/Room storage if needed.
- Add `implementation(project(":feature:news"))` to `:app/build.gradle.kts`—zero edits required in `:feature:blocker`.
