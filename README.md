# RunPlan

A free, rules-based training plan and pace coach for Android, with a Galaxy Watch (Wear OS) display.

- **Plan:** answer six questions (recent race, goal, how hilly the race is, race day, run days, weekly km). You get a periodised plan of Base, Build, Peak and Taper, with training paces from the Daniels VDOT model. With hill sessions on, hill sprints replace some strides in Base and hill repeats replace some intervals in Build (more often for a hillier race); hills are run by effort, with no pace alerts. A hill session goes: 10 min easy, jog to the hill and tap Next, then for each rep a 10-second countdown, the rep, 10 s rest at the top, and jog back down, tapping Next at the bottom to start the next countdown.
- **Run:** a 5-second countdown, then the phone records GPS and talks you through each step ("Rep 2 of 5, 5 minutes at 5:03 to 5:13"). It warns "speed up" or "ease off" when you leave the target band. Easy running has only a limit (no faster than marathon pace), with reminders spaced further apart each time. It announces kilometre splits on easy and long runs, "one minute" or "200 metres left in the workout" near the end, and finishes with "Workout complete", the last lap and a summary.
- **Watch:** shows the step, target band, current pace and time left. It buzzes on step changes and when you go off pace, and can start, pause and skip steps.
- **History:** step-by-step results against target, and a map of each run with the route coloured by pace zone (OpenStreetMap tiles, no API key). Exports: GPX, TCX (one lap per step), steps CSV and raw GPS CSV.
- **Strava (free):** Upload to Strava saves the run to Downloads as a TCX (each step a lap, with a rep-by-rep description in the file) and opens Strava's web uploader. No API app or subscription needed.

## Install

1. Get `runplan-phone.apk` and `runplan-watch.apk` from the **Latest build** release, or from the Actions run artifacts.
2. **Phone:** open the APK and allow installs from your browser or file manager.
3. **Watch** (Galaxy Watch 4 or later, Wear OS 3+):
   1. On the watch, go to Settings, then About watch, then Software information, and tap Software version 5 times. This turns on Developer options.
   2. In Developer options, turn on ADB debugging and Wireless debugging. Note the IP and port it shows.
   3. From a computer with [platform-tools](https://developer.android.com/tools/releases/platform-tools), pair and install:
      ```
      adb pair <ip>:<pairing-port>        # enter the code shown on the watch
      adb connect <ip>:<port>
      adb install runplan-watch.apk
      ```
   Updates install over the old version, because both apps are signed with the shared key in `keystore/`.

## Strava

Strava's API needs a paid subscription to create an app, so RunPlan uses the free web uploader instead. On a run's summary, tap **Upload to Strava**: the TCX goes to Downloads and https://www.strava.com/upload/select opens. Choose the file there. If the page shows Strava's mobile site, switch the browser to **Desktop site**.

## Use

Before a run, open RunPlan on the watch. On the phone, tap **Start run**, wait for "Ready", then press Start on the phone or the watch.

## Build

The project uses Gradle 8.11, AGP 8.7, Kotlin 2.1 and Compose. CI builds on every push to `main`. To build locally:

```
gradle :core:test :app:assembleDirectDebug :wear:assembleDirectDebug
```

There are two versions of each app. `direct` is the one on the GitHub release: it updates itself and is signed with the shared key. `play` is for Google Play: a different app id, no self-updater, and signed with a private upload key that only CI has (`gradle :app:bundlePlayRelease :wear:bundlePlayRelease`). Both can be on one phone at once.

| Module | What it is |
|---|---|
| `core` | Pure Kotlin. VDOT, plan builder, run step engine and cues, GPS odometer, watch wire format. Unit-tested on the JVM. |
| `app` | Phone app: Compose UI, foreground GPS service, text-to-speech, JSON storage, exports. |
| `wear` | Wear OS display and controls over the Wearable Data Layer. |

The plan rules mirror `runplan.py`, the Python CLI this started from.

## Notes

- The signing key in `keystore/` is shared and public. That's fine for personal sideloading. The Google Play version never uses it.
- Fonts: Barlow and Barlow Condensed, SIL Open Font License (see `FONTS-OFL.txt`).
