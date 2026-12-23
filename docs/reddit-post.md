I wanted my Fitbit Air to buzz when my phone rings, so I've written an app for it, and it's now in a closed beta on Google Play that anyone can join. Air Alerts makes your Fitbit Air buzz for phone calls and notifications.

The short version: it keeps buzzing while a call rings, buzzes once for each notification, and has rules for which callers, contacts, apps and words buzz and which stay quiet.

It's unofficial. I'm not affiliated with Google or Fitbit, and a Fitbit Air or Google Health update could stop it working until I catch up.

[Join the testers group first](https://groups.google.com/g/air-alerts-testers) · [Source on GitHub](https://github.com/mwilky/air-alerts) · [Screenshots](https://github.com/mwilky/air-alerts#readme)

**How to join the beta**

1. Join the [Air Alerts testers group](https://groups.google.com/g/air-alerts-testers) with the Google account you use for the Play Store. Anyone can join. It's only there to give test access, and you won't get emails from other members.
2. [Opt in to the test](https://play.google.com/apps/testing/com.mwilky.airalerts), on the web or on your phone. It can take a few minutes after joining the group before that page works.
3. Install it from [Google Play](https://play.google.com/store/apps/details?id=com.mwilky.airalerts).

If you can, please stay opted in for at least 14 days. Google needs a group of testers for 14 days before I can make the app public, so that's the biggest help. Bugs and feedback are welcome on [GitHub issues](https://github.com/mwilky/air-alerts/issues).

Everything is free for 30 days. After that the buzzes stop until you unlock it with a one-off purchase on Google Play, and that's it for good: no subscription, no ads, no accounts, no analytics. Your rules and settings are kept while it's locked. The app doesn't even have the internet permission, so nothing leaves your phone except Bluetooth messages to your Fitbit Air.

**Calls**

* Keeps buzzing while a call rings, every 1, 1.5 or 2 seconds, whichever you pick on the Settings tab. Stops as soon as you answer or decline, or the call is missed (a minute at most).
* Works for normal calls and app calls like WhatsApp. Calls you make don't buzz.
* Starred contacts always buzz. Separate switches for everyone else in your contacts and for unknown numbers.
* Caller rules: pick a contact and set them to buzz or stay quiet.

**Notifications**

* One buzz for each notification that makes a sound or vibrates your phone. Silent ones and ongoing ones (music, downloads) don't buzz.
* If messages arrive while a buzz is going out they share the next one, so a busy group chat doesn't buzz over and over.
* Starred contacts always buzz, whatever the app.
* Contact rules, matched by the sender's name in any app. So a WhatsApp message from one person can buzz, or stay quiet.
* App rules: any app set to buzz or stay quiet, with recently notified apps pinned at the top of the app picker and an option to show system apps.
* Text rules: buzz or stay quiet by words in the title, the message or either one, in any app or just one. Several words with commas between them ("urgent, ASAP") and any one is enough, and you can reorder text rules to control priority. I use one to keep Gmail emails with "Promotion" in the title quiet.
* The order is text rule, then contact rule, then favourites, then app rule, then a catch-all switch for everything else.

**Settings**

* Buzz patterns: separate defaults for calls and notifications, each with a Try button to feel what you've picked — Quick (two short taps close together, the default), Repeat (the quick buzz twice with a short pause between) or Long (one long pulse then a short one).
* While a call rings: how often a ringing call buzzes again, every 1, 1.5 or 2 seconds.
* Wait between buzzes: off to start with. Pick 1, 5 or 15 minutes and, after a buzz, the same chat won't buzz again until that time has passed. Each chat has its own wait, apps that aren't chats have one for the whole app, and calls always buzz. The notifications still arrive on your phone.
* Do Not Disturb: anything it silences on your phone doesn't buzz your Fitbit Air, and the people and apps it lets through still do. You can turn that off.
* Phone in use: turn it on and nothing buzzes, calls included, while your phone is unlocked with the screen on, since you're already looking at it. A call on a locked phone still buzzes.
* Quiet hours: nothing buzzes between the times you set. They can run overnight, differ at weekends, or be set day by day.
* Tap any rule to give it its own buzz pattern, so you can tell who it is by feel, and its own answer for Do Not Disturb, Phone in use and quiet hours: always buzz, or stay quiet whenever Do Not Disturb is on, while your phone is in use or during its own hours. Notification rules can have their own wait between buzzes too.
* Backup: export all your settings and rules to a JSON file and import them back on a new phone or after reinstalling.
* Settings also includes background battery guidance, version info, privacy policy, support and open-source licences.

**Other bits**

* Calls and Notifications each have their own on/off switch. Both start off.
* A chip on Home shows your Fitbit Air's state and battery (highlighting in red with a low-battery card below 20%). Tap it for when it last buzzed, a Test buzz button and a Pause buzzes button.
* Pause buzzes for 30 minutes, 1 hour, 3 hours, until morning (following your quiet hours end time, or 07:00) or until you resume. Test buzz still works, a card on Home says until when with Change and Resume buttons, and a timed pause ends by itself.
* There's a Quick Settings tile for it too: tap to open the pause sheet over the shade and pick how long, tap again while paused to resume, or long-press to open Air Alerts.
* A Buzzes tab with a Test buzz button (using your default notification pattern), each step of the last buzz with how long it took, a list of recent buzzes and misses, and a Skipped view showing calls and notifications that didn't buzz and why — tap any skipped alert to add or edit a rule for that app.
* Setup walks you through the permissions and finishes with a test buzz.

**How it works (and the catch)**

* The Fitbit Air has no buzz command for other apps, and it has one secure Bluetooth channel, which Google Health uses.
* For each buzz I borrow that channel for a few seconds, change the band's buzz-strength setting and change it back (the band buzzes when that setting changes), then hand the channel back to Google Health, which carries on syncing as normal.
* Each buzz pattern is made from those changes. The setting ends where it started, so nothing is changed permanently.
* The catch is the delay: a buzz usually lands two to seven seconds after the notification. Fine for calls and messages, not instant. If Google Health happens to be using the channel at that moment, Air Alerts retries once automatically after a short pause.
* It never scans for devices. It only connects to the Fitbit Air that's already paired.

**Requirements**

* An Android phone on Android 12 or later, with Bluetooth Low Energy.
* A Fitbit Air already paired with the phone through Google Health. Google Health stays installed and keeps its pairing.
* Permissions: Nearby devices (to reach the band, no location), notification access (to see calls and notifications arrive, nothing of their content is stored), and Contacts if you want favourites and unknown numbers handled separately. Contacts is optional.

It's open source under GPL-3.0: [github.com/mwilky/air-alerts](https://github.com/mwilky/air-alerts). The Bluetooth side is a Kotlin port of Fitbit's own open-source Golden Gate stack, with protocol details from ThoreKoritzius's fitbit-air project. It's a beta, so if a buzz goes missing, the reason shown on the Buzzes tab is the most useful thing you can tell me. Happy to answer questions or take suggestions.
