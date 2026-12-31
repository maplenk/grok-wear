# Using Grok Wear

[Install the app](INSTALL.md) · [Privacy](../PRIVACY.md) · [Back to Grok Wear](../README.md)

## Set up your Bot list

- **Sign in on your phone.** The watch shows a QR code; you approve the sign-in in your phone's browser. Nothing is typed on the watch. If Grok refuses the sign-in (the account, or your organisation's sign-in policy), the watch says so, with Sign in again and Try again.

- **Home.** Home shows one Bot at a time. Turn the crown or swipe up and down to browse: your Primary Bot first, then your pinned Bots, then the rest by latest activity. The buttons open the chat, the Bot list, a call and Settings; tapping the Bot's face opens the chat too. Browsing never starts a call, only a tap on the phone button does. An amber dot on the Bot list button means another Bot needs you. Prefer a list? Turn on **Settings → Home shows → Bot list**.

- **Bot list.** Your Primary Bot is at the top, then your pinned Bots as big tiles, then the rest of your roster. If you've grouped your Bots into sections in the desktop app's sidebar, the rest follow those sections, in the same order. Tap a heading to fold its Bots away. Hold a Bot and choose Hide from list to move it into a folded Hidden group at the end. Folds and hidden Bots stay on the watch; the desktop sidebar doesn't change. *(Thanks, [@hypernova256](https://github.com/hypernova256).)*

- **Pinned Bots.** Hold a Bot to pin or unpin it, or use Pin on its page. Pins are your account's own list, shared with the official apps on your phone and desktop.

- **Watch colors.** The default theme uses white controls on black. On Wear OS 6, turn on **Settings → Watch colors** to match your watch face. Grok Wear falls back to its default theme if the colors make text hard to read. The curved clock, edge scrolling and bottom action follow Wear OS conventions. Thanks to [@hypernova256](https://github.com/hypernova256) for the Material 3 design.

## Start a call

- **Talk.** One tap starts a hands-free voice conversation. The Bot hears you through the watch microphone and answers through the watch speaker, with captions that follow along. Speak over it to interrupt. The Bot's face shows it listening, thinking and talking. When it speaks, its words appear as captions and stay; scroll back to read the whole call. Turn captions off in Settings to keep the big face. Mute, hang up and the audio output (watch, headset) are at the bottom. The Bot's voice follows the watch's media volume (call volume with a headset). Turn on Silent replies in Settings for captions only, each sentence up long enough to read: the voice still plays, at zero volume, from the next call. Or turn on Match watch sound for captions only while the watch is on vibrate or mute; flipping the watch's sound during a call takes effect at once, and the call screen switches between the big face and captions to match. When a call ends, a summary shows how long it ran and whether its transcript reached the Bot's chat, with Call again and the call's transcript to read right away. The Bot's page keeps it, under Last call, until your next call.

- **Crown volume.** During a call, turning the crown (or pressing the side keys) changes the Bot's voice volume (media volume on the watch speaker, call volume with a headset), with an arc on the edge of the screen. Outside a call it scrolls as before. Muting a call keeps its timer running and the Bot's face moving. *(Thanks, [@luinbytes](https://github.com/luinbytes).)*

- **Microphone.** If the Bot doesn't hear you through the watch (some OnePlus and OPPO watches record calls very quietly), pick Voice recognition or Plain mic in Settings → Microphone. Grok Wear boosts them when you speak quietly. They can't cancel echo, so the microphone is off while the Bot speaks on the watch speaker: tap the Bot's face to interrupt. With a headset you can still speak over it. If the microphone you picked hears nothing at all, the call switches back to Call audio by itself. *(Thanks, [@PWBotes](https://github.com/PWBotes).)*

- **Wrist down.** On watches that keep the screen on, a call stays visible, dimmed: the Bot's outline, its name and "In call" or "Muted". The tap that wakes the watch never hangs up.

- **No time limit.** A call lasts as long as you like. One where nobody has spoken for ten minutes ends by itself, to spare the battery.

- **The Bot's own voice.** Calls use the voice, speed and language chosen for each Bot. Change them in Settings on the watch or in the official apps; the choice is saved to your account, so it's the same everywhere.

- **Shared conversation.** Each Bot's page shows its recent chat. During a call the Bot can look up your chats, as in the official apps, and the call's transcript is saved back to the Bot's history.

- **Follow-up in chat.** When you hang up, the Bot gets the same end-of-call note the official apps send, plus anything you asked for on the call. It can then finish the job in its chat on your phone or desktop.

- **Tasks during calls.** Like the official apps, the Bot can look things up and hand tasks to its main agent while you talk ("check my inbox"); results follow in its chat. Work that finishes while you're still on the call reaches the call, and the Bot tells you then, as in the official apps.

## Messages and alerts

- **Text messages.** Tap Message on a Bot's page, then pick a quick reply (Yes, No, Thanks!, Tell me more and others), dictate, type or draw. You review the text before it goes, and the chat shows Sending…, then Sent, then the Bot's reply. If the connection drops mid-send, the watch asks Grok whether the message arrived, as the phone app does, and shows Sent or Not sent. A message Grok never got is never sent again on its own: tap it to send it again. Prefer the newest message at the top? Turn on Newest first in Settings.

- **Live updates.** While the app is open, new messages, unread counts and "Working…" appear as they happen, from the same live feed the official apps use. As in the official apps, a Bot with unread follow-up threads counts as unread.

- **Reply alerts.** After sending a message you can leave the app: the watch buzzes when the Bot replies, and tapping the alert opens that chat. If the Bot goes on working after that first reply ("Starting on it now"), the watch buzzes once more when it's done. It follows the work for two hours; if it's still going then, the watch buzzes with the Bot's latest progress instead. After the first ten minutes it only checks now and then, so that buzz can come some minutes late, or later still if the watch is asleep or offline. Reply on the alert opens the watch's keyboard and quick replies, then the review screen, so nothing is sent until you confirm; Mark as read clears it on your other devices too; Call calls that Bot once the watch is unlocked. Bots you muted in Grok Bot don't alert the watch either. If you read that chat on your phone first, the alert goes away on its own, as the phone's notifications do, whenever the watch is listening for updates (app open, or waiting for another reply). You choose whether to turn them on right after signing in, and can switch them on or off any time in Settings.

- **Bots that run on Grok's servers.** Since Grok Bot 1.25 some Bots run on Grok's own servers rather than a sandbox. The watch reads, messages and calls them the way the phone app does: messages go straight to Grok, their unread counts, previews and "Working…" come from Grok's own live feed, and calls are saved to their history. If your Grok Bot gateway can't be reached, those Bots still load from Grok's servers, as in the phone app.

## Questions and approvals

- **Needs you.** When a Bot is waiting for your answer, such as a question or a request for your OK, Home shows an amber dot beside its name, and an amber dot on the Bot list button when it's another Bot. The Bot list says "Needs you" under its name, or shows the dot on its pinned tile.

- **Quick questions.** When a Bot asks you something with ready answers ("Allow" or "Don't allow"), its chat shows them as buttons: one tap answers, or pick several and tap Done when more than one applies, and ✕ dismisses the question. Your answer shows at once and, if Grok turns it down, the buttons come back. A waiting reply alert buzzes with the question. When the Bot then needs your phone itself (to read your phone's calendar, say), the chat says to answer on your phone.

- **Requests for your OK.** When a Bot asks for your OK, its chat shows the whole request with Allow and Deny, or asks you to answer a very long one on your phone, and a waiting reply alert shows it too. "Always allow" sets a standing rule, so it stays on your phone.

- **Publish an app.** Ask a Bot to build an app. When it's ready to publish, its chat shows a card with the app's name and who will be able to open it: only you, your team, or anyone. An update goes to whoever can open the app now, which can also be people you added to it or your whole organization. The button says so too (Publish privately, Publish to team, Publish to organization, Publish publicly), and nothing is published until you tap it. The first time publishing terms apply, the card offers Read the terms: scroll through the full terms on the watch, then tap Agree and publish at the end. The card also says if the app gets a database, which may cost extra, or opens only from your team's approved networks. The card then follows the publish, and once the app is live, Open shows its link as a code to scan and can open it on your phone. One approved a while ago says Approved; Open checks whether it's up. To change who can open it or its name, or add secrets, use your phone. Publishing depends on your Grok Bot account; if it isn't available there, the card or your Bot says so.

- **Bot phone calls.** When a Bot places a phone call for you, its chat shows the call as it happens, with End call and, when Grok offers it, Take over. If the person on the call asks something only you can answer, the chat shows the question with a countdown: Send dictates, types or draws your answer (with the Bot's suggestion one tap away), or Skip. If a reply alert is waiting for that Bot, the watch buzzes with the question.

## Watch shortcuts

- **Tile and complication.** The Grok Wear complication on your watch face calls a Bot in one tap: your Primary Bot, the Bot you called last, or any Bot you choose when you add it. Add the Grok Wear Tile beside your watch face: Talk calls your Primary Bot (once the watch is unlocked, like the assistant button), up to two pinned Bots open with a tap, and All Bots opens the list. It shows what the app last loaded and redraws when your Bots or pins change. *(Thanks, [@hypernova256](https://github.com/hypernova256).)*
- **Needs you on the watch face.** A second complication, Needs you, shows the face of a Bot waiting for your answer with an amber dot, or how many are waiting; a tap opens that chat and never starts a call. It knows what Grok Wear last saw: it updates while the app is open or waiting for a reply, not when the app is closed.

- **Assistant button.** Hold the watch's assistant button (on a Galaxy Watch, the Home key; on a Pixel Watch, the crown) to call your main Bot, as the official app's assistant does on phones. It costs no battery and keeps no microphone open. You're offered it right after signing in, and it's in Settings; turning it on makes Grok Wear the watch's digital assistant in place of the current one.

## Updates and troubleshooting

- **New versions.** Once a day, the watch checks GitHub for a newer Grok Wear. When one is out, Settings on Home gets a blue dot, and the Bot list and Settings say so, with a QR code to its download page. You can turn this off in Settings.
- **Language.** Grok Wear follows the watch's language: English or Simplified Chinese. Anything not translated yet shows in English.
- **Screenshots.** Grok Wear blocks screenshots, recordings and casting, and hides itself in recent apps, so your chats stay private. To allow them, turn on **Settings → Screenshots**. Turn it off again when you're done: until then, any of those can show your chats. The sign-in screen always stays blocked.

- **Out of usage.** When Grok says you've run out of usage, the chat and reply alerts say so, with when it resets, instead of waiting for a reply that won't come. A notice Grok gave while the watch was offline shows up once it reconnects.

- **When Grok refuses your account,** the watch asks why, as the official apps do: a team that no longer applies is dropped, a rejected sign-in is renewed once, and otherwise Needs attention says what's wrong (a plan or free trial needed, a team admin to ask, privacy mode, setup to finish) with a QR code to Grok's page for it, and Sign in again. If Grok says the app's version is too old, the watch asks Grok's update server for the current one and carries on, so a Grok update doesn't need a new Grok Wear.

- **When the Bot list is slow or stuck,** it shows how long it has been loading and over which network, and a failure says why. If the watch can't reach Grok (say it's offline, or switching between Wi-Fi and your phone), it says so and tries again by itself. Details shows the recent attempts, with Report a problem one tap away. Nothing is sent from the watch.

- **Report a problem.** A stuck Bot list, a call that stopped or dropped, and a sign-in problem each have a Report a problem button, also in Settings. It shows a QR code. Scan it with your phone to write an email to the developer, or open a new GitHub issue, with your watch model, the app version, the latest error and where in the app it happened, and a short log of recent Bot list loads and calls filled in. (Mail apps on Wear OS don't accept a drafted email from other apps, so it's sent from the phone.) **Send logs**, off by default and off again each time, uploads the full recent log to the developer's Sentry project when you turn it on and tap Send, and adds a Log ID to your message. Never chats, Bot names or account details. See [PRIVACY.md](../PRIVACY.md).
