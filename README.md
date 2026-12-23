# Air Alerts

Call and notification buzzes for the Google Fitbit Air.

Your Fitbit Air keeps buzzing while a call rings and buzzes once for each notification, with rules for which callers, contacts, apps and words buzz and which stay quiet. Everything is free for 30 days, then a one-off purchase unlocks it for good. There are no ads, no subscription, no accounts and no analytics. The app has no internet permission at all, so nothing leaves your phone except Bluetooth messages to your Fitbit Air.

Air Alerts is unofficial. It isn't made by, or affiliated with, Google or Fitbit, and a Fitbit Air or Google Health update could stop it working.

<p align="center">
  <img src="docs/screenshots/home.png" width="15%" alt="Home on the Calls page, with the Fitbit Air status chip, call switches and caller rules" />
  <img src="docs/screenshots/notifications.png" width="15%" alt="Notifications page with favourites and the all other notifications switch" />
  <img src="docs/screenshots/rules.png" width="15%" alt="Notifications page scrolled to app rules and text rules, with condition chips on a rule" />
  <img src="docs/screenshots/settings.png" width="15%" alt="Settings tab with the buzz pattern, how often a ringing call buzzes, the wait between buzzes and the conditions" />
  <img src="docs/screenshots/buzzes.png" width="15%" alt="Buzzes tab with Test buzz, the steps of the last buzz and recent buzzes" />
  <img src="docs/screenshots/onboarding.png" width="15%" alt="First-run setup checking Nearby devices, Bluetooth and pairing" />
</p>

## Features

**Calls**
- Your Fitbit Air keeps buzzing while a call rings, every 1, 1.5 or 2 seconds as you choose on the Settings tab, and stops as soon as the call is answered, declined or missed. It stops after a minute at most.
- Works for phone calls and for calls in apps such as WhatsApp. Calls you make don't buzz.
- Favourite contacts: calls from starred contacts.
- Separate switches for all other contacts and for unknown numbers, meaning numbers that aren't saved in Contacts.
- Caller rules: pick a contact and set their calls to buzz or stay quiet.
- A caller rule is checked first, then favourites, then all other contacts or unknown numbers.

**Notifications**
- One buzz for each notification that makes a sound or vibrates your phone. Silent notifications and ongoing ones such as music and downloads don't buzz.
- Messages that arrive while a buzz is going out share the next one, so a burst of messages doesn't buzz over and over. A shared buzz uses the longest pattern among them, or the call's pattern if a call is ringing.
- Favourite contacts: notifications from starred contacts, in any app.
- Contact rules, matched by the sender's name in any app, so a WhatsApp message from one person can buzz or stay quiet.
- App rules: set any app to buzz or stay quiet. The app picker pins recently notified apps at the top and lets you include system apps.
- Text rules: set notifications to buzz or stay quiet by the words in their title, their message or either one. A rule matches when the text contains a word or is exactly that word, and case doesn't matter.
- A text rule can have several words separated by commas, such as "urgent, ASAP", and any one of them is enough.
- A text rule covers any app or just one, so Gmail emails with "Promotion" in the title can stay quiet. Text rules are checked from top to bottom and can be reordered.
- All other notifications: one switch for anything your rules don't cover.
- A text rule wins, then a contact rule, then favourites, then an app rule, then All other notifications.

**Settings**
- The Settings tab has two sections, Buzz and Conditions. Both set defaults that apply to every rule.
- Buzz patterns: pick separate defaults for calls and for notifications, each with its own Try button. Quick is two short taps close together (the default), Repeat is the quick buzz twice with a short pause between, and Long is one long pulse then a short one.
- While a call rings: a ringing call buzzes every 1 s (to start with), 1.5 s or 2 s until it's answered or stops ringing.
- Wait between buzzes, off to start with: pick 1 min, 5 min or 15 min and, after a buzz, the same chat won't buzz again until that time has passed. Each chat, one-to-one or group, has its own wait, and apps that aren't chats have one wait for the whole app. Calls always buzz.
- A notification held back by the wait still arrives on your phone as normal. Only the buzz is skipped. This is separate from messages sharing a buzz while one is going out, which happens whatever the wait is.
- Conditions are Do Not Disturb, Phone in use and quiet hours.
- Do Not Disturb, on to start with: anything Do Not Disturb silences on your phone doesn't buzz your Fitbit Air. People and apps that Do Not Disturb lets through still buzz. Turn it off and Do Not Disturb doesn't affect buzzes.
- Phone in use, off to start with: nothing buzzes while your phone is unlocked with the screen on, because you're already looking at it. That includes calls. A call on a locked phone still buzzes.
- Quiet hours, off to start with: nothing buzzes between the times you set. The hours can run overnight.
- Quiet hours can be the same every day, differ at weekends (weekend days follow your region) or be set for each day, and any day can have none.
- Tap any rule or switch on the Calls or Notifications page, including favourites, all other contacts, unknown numbers and all other notifications, to give it its own buzz pattern and conditions.
- For the buzz pattern, a rule can follow the Settings tab or use Quick, Repeat or Long.
- For the wait between buzzes, a notification rule or switch can follow the Settings tab or use Off, 1 min, 5 min or 15 min. Caller rules and the call switches don't have one, as calls always buzz.
- For Do Not Disturb, a rule can follow the Settings tab, always buzz even in Do Not Disturb, or stay quiet whenever Do Not Disturb is on, even for things it lets through.
- For Phone in use, a rule can follow the Settings tab, always buzz even while your phone is in use, or stay quiet while your phone is in use even if the Settings switch is off.
- For quiet hours, a rule can follow the Settings tab, always buzz even in quiet hours, or stay quiet during its own hours.
- Rules with their own buzz pattern, wait or conditions show small chips under them saying so, such as Waits 5 min or Buzzes every time. The switch on each row sets whether it buzzes or stays quiet.
- Background battery check on Settings links straight to App info so phones with aggressive battery savers don't pause buzzes.
- Backup on Settings: export all your settings and rules to a JSON file and import them back when switching phones or reinstalling. No storage permissions needed.
- About section on Settings with the app version, privacy policy, support email and open-source licences.

**Home**
- Calls and Notifications pages, each with its own on/off switch. Both start off, and rules are kept while a page is off.
- A status chip beside the Calls and Notifications switcher shows your Fitbit Air's state and battery level. Tap it for a status card with when it last buzzed, the battery level, a Test buzz button, which uses your default notification buzz pattern, and a Pause buzzes button under it.
- The battery level is read whenever you open Home, at most once a minute, by borrowing the band's channel for a few seconds. When your Fitbit Air drops below 20% (and isn't charging), the battery badge highlights in red and a low-battery card appears on Home.
- If something is stopping buzzes, such as Bluetooth being off, a permission being revoked or no Fitbit Air being paired, a card on Home says what and how to fix it.
- Pause buzzes: pause for 30 minutes, 1 hour, 3 hours, until morning (your quiet hours end time, or 07:00) or until you resume. While buzzes are paused, calls and notifications don't buzz your Fitbit Air. Test buzz and the Try buttons on Settings still work.
- A Buzzes paused card at the top of Home says until when, with Change and Resume buttons, and the status chip shows Paused. A timed pause ends by itself.
- A Pause buzzes Quick Settings tile: tapping it opens the pause sheet over the shade so you can pick a duration, tapping while paused resumes straight away, and long-pressing opens Air Alerts.

**Buzzes**
- A Test buzz button that sends one buzz, with your default notification pattern, to check everything is working.
- Each step of the last buzz, whether it was a test, a call or a notification, with how long it took: connected to your Fitbit Air, your Fitbit Air answered, secure connection set up, buzz sent and confirmed, connection given back to Google Health.
- A list of recent buzzes and misses, with the reason for each miss.
- A **Skipped** view beside **Buzzed** showing recent calls and notifications that didn't buzz and why (such as Do Not Disturb, Phone in use, quiet hours, wait between buzzes, pause, or a quiet rule). Tap a skipped entry to add or adjust an app rule or turn a switch back on.

**Setup**
- First-run setup walks through Nearby devices, Bluetooth, pairing, notification access and the optional Contacts permission, then finishes with a test buzz.

**What a buzz is like**
- Quick, Repeat or Long, whichever pattern you've picked. Quick is two short taps close together. The buzz strength you set in Google Health is kept.
- It usually lands two to seven seconds after the notification, because each buzz has to borrow the band's one secure channel from Google Health first (see How it works).

## Requirements

- An Android phone running Android 12 (API 31) or later, with Bluetooth Low Energy. Buzzes have been tested on a Pixel 11 Pro; other phones and older Android versions haven't been tried with a Fitbit Air yet.
- If buzzes stop, check the phone's battery settings let Air Alerts run in the background. Some phone makers' battery savers stop apps like this one.
- A Google Fitbit Air already paired with the phone through Google Health. Google Health stays installed, keeps its pairing and keeps syncing as normal.
- Bluetooth on, and your Fitbit Air within reach of the phone.

## Permissions

| Permission | Why |
|---|---|
| Nearby devices | Connect over Bluetooth to the Fitbit Air that's already paired with the phone. Air Alerts never scans for devices and doesn't use location |
| Notification access | See calls and notifications as they arrive, and know when a call stops ringing |
| Contacts (optional) | Tell starred favourites and saved contacts from unknown numbers. Only names are looked up, on the phone |

There is no internet permission, so the app can't send anything anywhere; the only thing that leaves the phone is Bluetooth messages to your Fitbit Air. No phone-state or call-log permission is used: calls are recognised from the calling app's own notification. Notification content isn't stored. Only the app's name, the time and the outcome (buzzed, missed or skipped and why) are kept for the Buzzes list, and the sender or caller's name and the notification's title and message are compared with your rules on the phone, then discarded. Settings, rules, the last 30 buzzes, the last 30 skipped alerts, the steps of the last buzz, the last battery reading, the date the free trial started and whether the app is unlocked are stored on the phone only, and uninstalling removes them all. See [PRIVACY_POLICY.md](PRIVACY_POLICY.md) for the full policy.

## How it works

The Fitbit Air has no buzz command for other apps, and it has one secure Bluetooth channel, which Google Health uses. So for each buzz Air Alerts:

1. Borrows that channel for a few seconds. It only ever connects to the Fitbit Air that's already paired, and never scans.
2. Changes the band's buzz-strength setting, then changes it back. The band buzzes each time that setting changes, and each buzz pattern is made from those changes. The setting ends where it started, so nothing is changed permanently.
3. Hands the channel back to Google Health, which carries on syncing as normal.

That borrowing is why a buzz usually lands two to seven seconds after the notification. If Google Health happens to be using the channel at that exact moment, Air Alerts automatically retries once after a short pause; the Buzzes tab lists any remaining miss with its reason.

Under the hood, `band/` is a pure-Kotlin port of Fitbit's Golden Gate stack: GATT, then Gattlink, IPv4/UDP, DTLS 1.2 with a pre-shared key (the phone is the server) and finally CoAP, where the band's `/settings` resource holds the buzz strength. Whatever happens during a buzz (success, failure, timeout, cancellation), the channel is handed back and the app's Bluetooth connection is closed.

A notification listener sees calls and notifications as they arrive and checks each against your rules. A ringing call repeats the buzz every 1, 1.5 or 2 seconds, as set on the Settings tab, until its notification changes or goes, for a minute at most.

## Building

Standard Android Gradle project with a single `:app` module. Open in Android Studio or run:

```bash
./gradlew assembleDebug
```

```bash
./gradlew testDebugUnitTest
```

Anything that touches the band needs a physical Android phone and a Fitbit Air.

## Join the beta

Air Alerts is in a closed beta on Google Play, so you need to join the test before you can install it.

1. Join the [Air Alerts testers group](https://groups.google.com/g/air-alerts-testers) with the Google account you use for the Play Store. Anyone can join. The group is only there to give test access, and you won't get emails from other members.
2. [Opt in to the test](https://play.google.com/apps/testing/com.mwilky.airalerts), on the web or on your phone. It can take a few minutes after joining the group before this page works.
3. Install Air Alerts from [Google Play](https://play.google.com/store/apps/details?id=com.mwilky.airalerts).

Please stay opted in for at least 14 days if you can. Google needs a group of testers for 14 days before the app can go public. Feedback and bugs are welcome on [GitHub issues](https://github.com/mwilky/air-alerts/issues).

## Pricing

Air Alerts is in a closed beta on [Google Play](https://play.google.com/store/apps/details?id=com.mwilky.airalerts) (see Join the beta). Everything works free for 30 days, counted from the first time you open the app. After that, every buzz stops (calls, notifications and Test buzz) until a one-off purchase through Google Play unlocks it for good. There is no subscription and there are no ads. Your rules, conditions and settings are kept while it's locked, and buzzes start again as soon as you unlock.

## Credits

- The Bluetooth stack is a Kotlin port of Fitbit's [Golden Gate](https://github.com/Fitbit/golden-gate), used under the Apache License 2.0.
- Fitbit Air protocol details come from the open-source [fitbit-air](https://github.com/ThoreKoritzius/fitbit-air) project by ThoreKoritzius, under the MIT licence.
- DTLS is provided by [Bouncy Castle](https://www.bouncycastle.org/).

## Disclaimer

Air Alerts is an unofficial app. It isn't made by, endorsed by or affiliated with Google or Fitbit; Fitbit Air, Google Health and Pixel are trademarks of Google LLC. It is provided as is, without warranty of any kind. You use it at your own risk: the developer isn't responsible for any damage to your phone, your Fitbit Air or anything else.

## Licence

GPL-3.0. See [LICENSE](LICENSE).
