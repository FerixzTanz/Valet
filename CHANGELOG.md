# Changelog

## 1.0.1

- Adaptive drive mode now steps aside when you change drive mode on the car itself — not only from the app. Reaching
  for the car's own control while Adaptive is on (Sport to overtake, say) used to be undone within a moment, because
  Adaptive only recognised a profile picked through Valet and treated anything else as the wrong mode to correct. It
  now sees that you took control and pauses for the rest of the drive, exactly as an in-app pick does — resuming on
  the next drive, or the moment you tap Auto. A brief, unreadable drive-mode reading no longer trips the stand-down.

## 1.0.0

First public release. Valet is an independent, offline companion for the Zeekr 7X (software 2.3). It is not made or
endorsed by Zeekr, and it has no internet permission, so nothing it reads can leave the head unit.

- **Driving profiles.** Daily and Highway, plus up to two of your own, each setting drive mode, regen and steering to
  values the car confirms back. Apply one from the app, from a floating button that opens a bar of profiles over any
  screen, or automatically when you get in.
- **Adaptive drive mode.** Switches between Daily and Highway by road speed on its own, with thresholds you tune in the
  car and a hold each way so it never flip-flops. A profile you pick by hand pauses it until the next drive.
- **Sentry away from home.** Arms when you park anywhere but home. Home is kept on the device only — never where it is,
  in a report or anywhere else.
- **Left-open alert.** Chimes when you walk away from an open door or the trunk.
- **Rear climate** that follows the back seats.

Only a short, fixed list of car functions can ever be written, and location is the one sensitive permission.

## 0.4.6-alpha

- Fixed the profile bar opening behind the car's own bottom controls. With the button parked at the bottom edge, the
  bar opened straight into the car's climate and nav strip and was drawn over, leaving a thin dark sliver with the
  names hidden. The bar now lifts clear of that bottom strip when the button sits low, so it always shows in full —
  names and the Auto chip included — while still opening above the button everywhere else.
- The profile bar now follows the car's light/dark mode: a light panel with dark text by day, dark by night, instead
  of being fixed dark. The floating button also re-checks day/night on each refresh and redraws, so it won't stay
  light after the car switches to dark even if the system's change event is missed.
- The profile names in the bar are no longer dimmed — the chosen one sits on orange, the rest show in full-strength
  text.

## 0.4.5-alpha

- Adaptive drive mode. Turn it on under *Today* and Valet switches between the Daily and Highway profiles by road
  speed, with no tap: Highway engages once you hold above a set speed, and Daily returns once you hold below a lower
  one. The gap between the two, plus a short hold each way, stops it flip-flopping around a steady cruise, and sitting
  on a posted limit never triggers a switch. Defaults are Highway above 95 km/h and Daily below 80; both are tunable
  in the car in 5 km/h steps (set the lower one right down to stay in Highway through traffic). Auto-switches are
  silent — just the badge on the button.
- A profile you pick by hand pauses Adaptive for the rest of that drive, so it never fights you; it takes over again
  on your next drive. The floating button's bar now leads with an **Auto** chip — lit while Adaptive is driving, and a
  tap on it hands speed control straight back after a manual pick.
- Daily and Highway are now permanent profiles: they are the anchors Adaptive switches between, so they can't be
  renamed or removed, only their recipes changed. You can still add up to two profiles of your own on top of them.

## 0.4.4-alpha

- The floating button no longer fans the profiles out on a press-and-slide. Tap it and a horizontal bar of profiles
  opens just above it (the one the car is on is filled orange); tap a profile to set it, or tap anywhere else to close.
  Simpler to hit, and nothing overlaps.
- The left-open chime for the driver's own door now sounds after 6 seconds of sitting open, down from 8.

## 0.4.3-alpha

- The fan no longer overlaps itself. Chips were drawn at a fixed width wider than the gap between them, so they ran into
  each other; each chip is now sized to its own name and centred on its spot.
- The chips are solid instead of see-through, raised with a slight shadow, and the screen behind the fan dims a little
  while it's open, so it reads as one menu over the car's display rather than labels scattered across it.
- Fixed the stale "it snaps to the nearer edge" line under *Move the button* — the button has stayed where you drop it
  since 0.4.1.

## 0.4.2-alpha

- The button now measures the whole panel, not the app's content area, so it can sit flush against the bottom edge like
  Veil's moon instead of stopping short.
- The profile fan now opens on an arc that always points into the screen and rotates near a corner, so every profile
  stays on screen. Fixes the case where the second (and third) profile fell off the bottom and never appeared.
- The fan is easier to read: larger chips, and the profile the car is on now is highlighted the moment you press, so
  you can see where you are before you slide.

## 0.4.1-alpha

- The floating button now matches Veil's exactly: it starts bottom-right like the moon, and when you reposition it, it
  stays wherever you drop it instead of snapping to a corner — so it can sit in the middle. Kept on screen, nothing more.
- Dropped the faded look; the button is full strength at rest, grey on the default profile and orange on another, the
  same as Veil.

## 0.4.0-alpha

- Profiles replace the fixed Daily/Highway pair. Up to three, each with its own name, drive mode, regen and steering.
  One is the default, applied in P each time you get in; any you pick lasts for that drive. Edit them on the new
  **Profiles** tab, where you also add, remove, rename and set the default. Daily and Highway are there to start with.
- The floating button fans the profiles out when you press it; slide onto one and let go to set it, let go on the button
  to cancel. Moving it is now a deliberate step: tap *Reposition* on the Profiles tab, then drag; it still snaps to the
  nearer edge. Grey on the default profile, orange on any other.
- The in-app tests and recording are gone. The settings they confirmed are baked in for software 2.3, so every feature
  works as soon as you switch it on. If the car reports a different software version, the drive features pause and Today
  shows a banner; confirm a profile applies correctly and tap to trust the new version.

## 0.3.4-alpha

- The floating button now behaves like Veil's: a tap switches, and to move it you press and hold until it grows, then
  drag. A stray swipe no longer moves it. On release it snaps to the nearer side of the screen, so it always sits tidily
  against an edge; slide it up or down along that edge.

## 0.3.3-alpha

- Left open looks only at whether the doors and trunk are closed. Everything about locking is gone: the check after
  locking, its test, and the still unlocked reminder.

## 0.3.2-alpha

- A softer, lower chime, every two seconds instead of three.
- The still unlocked reminder works everywhere, home included, and no longer needs home saved.

## 0.3.1-alpha

- The chime outside is now slow and steady, every three seconds until the door is closed, for one minute at most.
- Your own door counts as forgotten after 8 seconds instead of 15.
- Two chimes if the car is still unlocked a minute after everybody got out. Needs home saved; not at home, not while a
  back seat is taken, and it has its own switch on the Left open page.

## 0.3.0-alpha

- Left open now covers the four doors and the trunk only. Windows, front trunk and charge port are no longer watched.
- Locking is the main check: two chimes if something is still open. The trunk gets ten seconds to finish closing.
- Without locking, it chimes only for something forgotten: your door open for 15 seconds, another door for 20 or
  the trunk for 60, counted from the last movement, so passengers getting out do not set it off. Before, it chimed four seconds after the driver's door closed.
- The voice inside mentions only what has been open for 20 seconds, not passengers getting out.
- To do in the car: open and close each passenger door once, so that Valet knows its reading works.

## 0.2.1-alpha

- The floating button now looks like Veil's: small and round, orange in Highway, grey in Daily. The name shows beside
  it for a moment after a change.
- dts88 and nagy592 are credited on the About page and in the README.

## 0.2.0-alpha

- Steering joins the presets after its own test: Comfort for Daily, Sport for Highway.
- The rear climate test stays on for 30 seconds and asks whether air is blowing. The old test switched it back after
  half a second, so it proved nothing. Rear climate needs this new test before it can be switched on.
- If nothing blows, Valet can record what the car's own rear climate button changes.
- Switching presets is no longer announced. Valet speaks only when a switch did not work.

## 0.1.0-alpha

- First version: drive presets, sentry away from home, left open alert, rear climate, floating switch button.
- Setup checks for each feature, and a report without positions.
- Steering is recorded only, not changed.
