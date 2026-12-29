# PeerZap

Direct, fast, effortless nearby file sharing for Android — rewritten as a native Kotlin app.

PeerZap discovers other devices on the local network (UDP beacon, mDNS browse for stock
Quick Share senders, and Wi-Fi Direct), sends and receives files over TCP with an
accept/decline step, keeps a transfer alive until it finishes when the UI goes away,
and carries a built-in file manager with twelve categories.

The UI is built with Jetpack Compose in the PebbleTube design system (Pebble): OneGitSans,
the sage palette (light, dark and pitch black), flat cards, pills, sheets and the sliding
tab bar.

## Build

```
./gradlew :app:assembleRelease
```

The APK lands at `app/build/outputs/apk/release/app-release.apk`. GitHub Actions builds it
on every push (`.github/workflows/build-apk.yml`) and uploads it as the `PeerZap-apk`
artifact.

## Layout

| Path | What is there |
|---|---|
| `app/src/main/java/com/peerzap/PeerZap.kt` | The state holder: engine lifecycle, observable state, every action the screens call |
| `app/src/main/java/com/peerzap/ui/` | Compose UI: theme, components, the four screens and the panel |
| `app/src/main/java/com/peerzap/*.java` | Ported to Kotlin: discovery, transfer, file manager, notifications, updater, Quick Share protocol |
| `app/src/main/java/com/peerzap/qs/` | The Quick Share wire protocol (frames, crypto, sender, receiver) |

## Credits

The Pebble design system (palette, type scale, components) comes from
[PebbleTube](https://github.com/SwitchToWork/PebbleTube) (Convx Project, GPL-3.0).
