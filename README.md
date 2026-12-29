# Valet

An app for the Zeekr 7X head unit that looks after four things:

- **Drive presets.** Daily (Eco, regen High, steering Comfort) each time you get in. Highway (Eco, regen Low, steering Sport) with one tap, for one drive.
- **Sentry away from home.** On when you shift to P, unless the car is home. If the position is unclear, it turns on.
- **Left open alert.** Doors and trunk. When you walk away from one, the outside speaker chimes slowly until it is
  closed, for one minute at most. It starts when your door has stood open for 8 seconds, another door for 20 or the
  trunk for 60, counted from the last time any door, the trunk or a seat changed, so people still getting out do not set
  it off; or soon after the car locks. Two chimes also tell you that the car is still unlocked a minute after everybody
  got out, away from home. As you open your door to leave, a voice names what has been open for a while. No words outside.
- **Rear climate follows the back seats.** On when any back seat is taken, off a minute after all are empty.

Experimental, for one car (right-hand drive, software 2.3). Nothing here has been proven on that car until its setup
check has passed there.

## Security

- **No internet permission**, so the app cannot send anything anywhere. Updates are installed by hand.
- Location is the only sensitive permission. Home is stored on the head unit only, is never logged, and can be deleted.
- No Zeekr account, no cloud.
- Five car settings can be changed, each to a fixed list of values: drive mode, regen, steering, sentry, rear climate
  (`core/Target.java`). `CarLink.write` refuses anything else.
- Every change is read back. If the car does not follow after three tries, Valet says so.
- Automatic changes to drive settings and sentry happen only in P. Switching while driving needs your tap, and waits
  until you are not braking or turning; regen also waits for a light foot on the accelerator.

## First-time setup

Park, open Valet and allow location. Every feature stays off until its check has passed.

1. **Drive presets.** Choose Eco, Comfort, regen Low and regen High in the car's menu, one at a time, tapping Record
   after each. Then run both tests and confirm what the car's menu shows.
2. **Steering.** Under Drive presets, run the test and confirm what the car's menu shows. Until then presets leave steering alone.
3. **Sentry.** Park at home, tap *Save this place as home*, then run the test. There is no address to type.
4. **Left open.** Open and close each door and the trunk once. Play both sounds and run the locking test.
5. **Rear climate.** Press on a back seat until it reads Taken, let go, then run the test and feel for air in the back.
6. **Report.** Save or photograph it.

Then switch the features on under **Today**. After a car software update, drive presets pause until step 1 is repeated.

Not certain yet: whether the head unit starts Valet by itself after a full restart. If the features seem quiet, open
Valet once.

## Build

JDK 17 or newer and the Android SDK (platform 36): `./gradlew :app:testDebugUnitTest :app:assembleRelease`.

Release builds are signed with your own key, never one from this repository. Set these in the environment, in
`local.properties`, or as GitHub Actions secrets: `VALET_KEYSTORE` (a path; in Actions `VALET_KEYSTORE_BASE64`),
`VALET_KEYSTORE_PASSWORD`, `VALET_KEY_ALIAS`, `VALET_KEY_PASSWORD`. Without them the release APK is unsigned and cannot
be installed. Keep the key: an update signed with another one means uninstalling and doing setup again.

## Credits

Valet exists because of two people who worked out how the car can be read and controlled, and shared it:

- **dts88**, [Zeekr Shortcut](https://github.com/dts88/zeekr-shortcut-car): sentry, rear climate, the outside speaker,
  and the habit of reading back every change.
- **nagy592**, [ZeekCommand](https://github.com/nagy592/ZeekCommand): the idea for this app, and the regen, door,
  lock and back seat readings.

Based on Zeekr Shortcut by dts88 (https://github.com/dts88/zeekr-shortcut-car). Neither author has reviewed or
endorsed Valet. All sources and their licences are in `NOTICE.md`.

## Licence

GPL-3.0.
