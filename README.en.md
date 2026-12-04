# HomeTV Cleaner

Safe debloating for Android TV and Google TV over ADB: removes ads and
telemetry without turning the TV into a brick.

*Русская версия: [README.md](README.md)*

## Why

Android TVs ship with advertising shelves, "recommendations" and telemetry.
They are disabled the standard way, via `pm disable-user` — and that is where
the trap is. At boot Android looks for an app declaring `category.HOME`.
If none is left, the system cannot reach the launcher and stays on the boot
splash forever. ADB does not come up in that state, recovery is unreachable,
and the only fix is a USB reflash.

## How this tool is different

Every change is verified, and what is verified is **who will actually open when
you press HOME** (`cmd package resolve-activity`) — not the list of candidates.
On firmware that pins its launcher through a *persistent preferred activity*,
that distinction is the whole point: the candidate list lies, the resolver does
not.

Rules baked into the code:

1. **HOME candidates are untouchable.** A package declaring HOME is never
   disabled, even if it is missing from the deny list.
2. **One package, one check.** After every disable the effective HOME is
   recalculated. If it changed or disappeared — `pm enable` that package and
   stop.
3. **Stock launchers are never disabled automatically.** In no mode. That is
   exactly the operation that bricks devices.
4. **Cleaning requires a verified launcher swap.** Until a post-reboot check
   confirms the new launcher survived, the Clean button stays locked.
5. **The build checks itself.** The activity from the manifest must exist in
   `classes.dex`, otherwise the APK is not produced.

## Verified / not verified

Verified: the logic runs on the JVM against a fake TV speaking the real ADB
protocol — **14 checks, all passing**: report, HOME detection through
`resolve-activity`, cleaning, rollback, automatic rollback on HOME loss,
and refusal to clean when HOME is not the new launcher.

Not verified: real TVs of different brands. The ADB protocol comes from
[dadb](https://github.com/mobile-dev-inc/dadb), used in CI with real devices,
but each TV has its own firmware. Always start with "Report" — it changes
nothing.

## Quick start

1. On the TV: Settings → Developer options → **Network debugging**.
2. Phone and TV on the same Wi-Fi.
3. Install the APK from [Releases](../../releases).
4. Enter the TV IP (`192.168.0.195`), port `5555`, press Connect and allow
   the prompt on the TV.
5. "Report" — look at what is there, changes nothing.
6. "1. Install Projectivy + set as HOME".
7. Reboot the TV, reconnect, "2. Check HOME after reboot".
8. Only if that check passed — "3. Clean".
9. Undo everything: "Roll back everything".

> Code-based pairing (Android 11 wireless debugging) is intentionally not
> implemented: dadb has no such API. Use the classic network-debugging port
> 5555, or `adb` from a computer.

## Build

No Gradle: `aapt2` → `javac` (R.java) → `kotlinc` → `d8` → `zipalign` →
`apksigner`.

```bash
export ANDROID_HOME=$HOME/Android/Sdk
bash tools/fetch-deps.sh
bash build.sh
```

Needs JDK 17, Android SDK (build-tools + a platform), and the Kotlin compiler
(`KOTLINC=/path/to/kotlinc`, or `kotlinc` on PATH). On Windows use
`build.ps1` instead. CI builds and tests every push, and attaches the APK to
every `v*` tag.

## Safety

Read [docs/SAFETY.md](docs/SAFETY.md) before swapping the launcher. Keep a
firmware image on a FAT32 stick before touching anything.

## License

MIT — see [LICENSE](LICENSE). Third-party: dadb, okio, kotlin-stdlib
(Apache-2.0). Projectivy Launcher is not bundled; the app downloads its
release from GitHub at the user's request.
