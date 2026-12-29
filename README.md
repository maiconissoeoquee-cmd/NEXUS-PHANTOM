# NEXUS PHANTOM

Android app prototype for a live cyber-mask camera preview and a local robotic voice monitor.

## Implemented in this repository

- Front-camera preview using CameraX.
- On-device face detection using the bundled ML Kit face-detection model.
- An opaque black cyber mask overlay with red eye slits and red circuit details.
- Face-box smoothing to reduce visible jitter.
- Expanded and mini preview sizes, plus a hide/show preview control.
- Microphone capture and real-time local audio monitoring with low-pass filtering, amplitude modulation and soft saturation.
- Voice-effect intensity slider.
- Runtime camera and microphone permission prompts.
- No network permission is declared; face detection is local to the device.

## Important limits

The voice processor currently captures the microphone and plays the modified signal back inside NEXUS PHANTOM. It does **not** install a virtual microphone or replace the microphone used by WhatsApp, Instagram, Discord, or other apps.

The camera mask is currently rendered inside the PHANTOM camera preview. A normal third-party Android app cannot expose a system-wide virtual camera to arbitrary apps. Android system-camera access is reserved for privileged/system-signed apps. Therefore external-call video/audio injection is not claimed as implemented.

The current mask is a 2D tracked faceplate, not a 3D model. It hides the detected face area in this app's preview; it is not yet a video export or call filter.

## Build

GitHub Actions builds a debug APK on every push to main and supports manual runs:

1. Open the repository's Actions tab.
2. Open the latest Android APK run.
3. Download the nexus-phantom-debug artifact.
4. Extract the ZIP and install app-debug.apk.

The debug APK uses application ID com.nexus.phantom.debug.

## Device permissions and use

1. Install and open NEXUS PHANTOM.
2. Grant camera access. The front camera preview starts while the app is open.
3. Center the face in the preview; the black/red faceplate should track the detected face.
4. Use MODO MINI to shrink the preview or OCULTAR PRÉVIA to hide it while the camera analysis remains active.
5. Grant microphone access and tap TESTAR VOZ ROBÓTICA to hear the processed microphone locally.
6. Use wired or Bluetooth headphones during voice testing to avoid acoustic feedback.

## Compatibility

- Minimum Android: API 23.
- Target SDK: 35.
- Designed to build with Java 17 and Gradle 8.11.1.
- Physical-device validation is still required, especially for camera crop alignment and audio behavior on individual devices.

## Privacy

The app requests only camera and microphone permissions. It does not declare Internet access and does not upload camera or microphone data.
