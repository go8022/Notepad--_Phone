# Notepad-- Phone Draft

Ad-free Android notepad prototype inspired by the desktop Notepad-- idea: keep the default notepad feeling fast and plain, then add practical editing tools.

## Current Draft Features

- Plain text editor with no network or ad permissions
- Auto-saved local draft
- Open text files through Android's document picker
- Save/export through Android's document creator
- Find and replace panel
- Undo/redo stacks
- Word wrap toggle
- Monospace editor option
- Live line, word, character, and cursor position status
- Share current text to other Android apps

## Build

This workspace is configured for the local Android SDK:

```powershell
$env:JAVA_HOME='C:\Program Files\Android\Android Studio\jbr'
& "$env:USERPROFILE\.gradle\wrapper\dists\gradle-9.0.0-bin\d6wjpkvcgsg3oed0qlfss3wgl\gradle-9.0.0\bin\gradle.bat" assembleDebug
```

The debug APK is created at:

```text
app/build/outputs/apk/debug/app-debug.apk
```
