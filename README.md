# God of War: Chains of Olympus — Android shell

An Android landscape launcher/control-shell project. The user supplies their own legally obtained PSP game image.

## Current milestone
- Native Android app scaffold (Kotlin, API 23+).
- SAF document picker for a user-owned ISO/CSO/PBP image.
- PSP-style on-screen control layout: analog, D-pad, L/R, face buttons, Start and Select.
- Drag-and-drop layout editor with local position persistence.
- GitHub Actions debug APK build.

## Important
This initial milestone is **not yet a playable PSP emulator**. Selecting an image stores persistent read access, but gameplay requires integrating the PPSSPP emulator core and its Android native build. No copyrighted game image or emulator BIOS is bundled.

## Build
Push to `main` or run the workflow manually under Actions. The debug APK is published as a workflow artifact.

