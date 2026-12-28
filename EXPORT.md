# YiClean with SD range export

Based on [YiClean v2.0.1](https://github.com/bonuxq/YiClean/tree/v2.0.1), commit c76406a2f57e269d5563cb68100030ddd44d65c2.

## Video quality

HD is the default for this camera. It requests quality 1, which delivered 1920×1080 in testing. SD requests quality 2, which delivered 640×360. Use the quality button below the preview before exporting. Both modes use the same camera audio. The archive is stored on the microSD card in both cases.

## Save a clip

1. Open a camera in portrait mode. For archived footage, select the date and tap a recording in **microSD Archive**.
2. Tap **Record** to start a manual clip. Tap **Stop** to save. Leave playback at 1× and avoid seeking while recording.
3. For an automatic clip, select the date and tap **Download range**. The dates and times use the time zone displayed in the dialog. You can enter 103500 for 10:35:00. An earlier end time selects the next day.
4. Keep YiClean open until the clip finishes. **Stop and save** keeps the portion already received. On recent Android versions, look in **Movies/YiClean**.

The camera supplies the compressed video and AAC audio. The player can stay muted. No phone microphone or screen recording is needed. The recorder writes compatible camera packets into MP4 without re-encoding. It starts at the first available decodable keyframe at or after the requested time. The end time is exclusive. A camera that supplies no compatible audio may produce a video-only clip.

The camera streams its archive at playback speed. An interruption, a gap in the archive or a network stall can result in a partial clip. Check the duration before relying on an export. A direct copy of the complete SD filesystem is outside this feature.

## Build and installation

See README.md for the upstream project and the native library setup. This source archive excludes the proprietary libraries, signing files and local data. Use the Android SDK with platform 36, a compatible JDK, and the original camera app's ARM64 package. Run the following from the project directory.

    python3 scripts/extract_p2p_libs.py /path/to/split_config.arm64_v8a.apk
    ./gradlew testDebugUnitTest assembleRelease

For a signed release, use the signing properties described in README.md. The provided ARM64 APK is a private build signed locally. Android requires the same signing key to update it in place. Switching back to an upstream release requires uninstalling the private build and signing in again.
