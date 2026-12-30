# Valet

An app for the Zeekr 7X head unit that looks after four things:

- **Drive profiles.** Up to three, each setting drive mode, regen and steering. Your default is applied in P each time you get in; any profile you pick lasts for that drive. The floating button fans the profiles out — press and slide onto one. Daily (Eco, regen High, Comfort steering) and Highway (Eco, regen Low, Sport steering) are set up to begin with.
- **Sentry away from home.** On when you shift to P, unless the car is home. If the position is unclear, it turns on.
- **Left open alert.** Doors and trunk. When you walk away from one, the outside speaker chimes slowly until it is
  closed, for one minute at most. It starts when your door has stood open for 8 seconds, another door for 20 or the
  trunk for 60, counted from the last time any door, the trunk or a seat changed, so people still getting out do not set
  it off. Whether the car is locked plays no part. As you open your door to leave, a voice names what has been open for a while. No words outside.
- **Rear climate follows the back seats.** On when any back seat is taken, off a minute after all are empty.

Experimental, for one car (right-hand drive, software 2.3). The car settings are baked in for that software; if the car
reports a different version, the drive features pause until you confirm them.

## Security

- **No internet permission**, so the app cannot send anything anywhere. Updates are installed by hand.
- Location is the only sensitive permission. Home is stored on the head unit only, is never logged, and can be deleted.
- No Zeekr account, no cloud.
- Six car settings can be changed, each to a fixed list of values: drive mode, regen, steering (level and feel), sentry,
  rear climate (`core/Target.java`). `CarLink.write` refuses anything else.
- Every change is read back. If the car does not follow after three tries, Valet says so.
- Automatic changes to drive settings and sentry happen only in P. Switching while driving needs your tap, and waits
  until you are not braking or turning; regen also waits for a light foot on the accelerator.

## First-time setup

Park, open Valet and allow location. The drive values are baked in for software 2.3, so there is nothing to record.

1. **Profiles.** Daily and Highway are ready to use. On the **Profiles** tab, edit them or add a third (up to three),
   rename them, and set which one is applied when you get in.
2. **Sentry.** Park at home and tap *Save this place as home*. There is no address to type.
3. **Left open and rear climate.** Nothing to set up; switch them on under **Today**.
4. **Floating button.** Switch it on under **Today** and allow Valet to show over other apps. To place it, tap
   *Reposition* on the Profiles tab, then drag it to an edge.

Then switch the features on under **Today**. After a car software update, the drive features pause and Today shows a
banner; check a profile applies correctly in Park, then tap to trust the new version.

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
- **nagy592**, [ZeekCommand](https://github.com/nagy592/ZeekCommand): the idea for this app, and the regen, door
  and back seat readings.

Based on Zeekr Shortcut by dts88 (https://github.com/dts88/zeekr-shortcut-car). Neither author has reviewed or
endorsed Valet. All sources and their licences are in `NOTICE.md`.

## Licence

GPL-3.0.
