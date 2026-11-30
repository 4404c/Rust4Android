# Design notes

Background documents from building R4A. They explain *why* some parts work the
way they do; you don't need them to use or build the app.

- [terminal-architecture.md](terminal-architecture.md) — how the built-in
  terminal runs a real PTY with BusyBox: vendored Termux modules, the JNI
  fixes, process teardown and the GPL-2.0 obligations for BusyBox. It was
  written before the terminal existed and revised after an independent
  review, so some numbers (phases, versions) are historical.

For the toolchain build itself, see [DEVIATIONS.md](../../DEVIATIONS.md).
For how the Android app is put together, see [android/README.md](../../android/README.md).
