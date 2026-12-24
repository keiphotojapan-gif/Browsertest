# Direct-source baseline

This branch materializes the 4.4 WebKit application from
071bc77221fde65e393da67654b19d6a076d5798, without intentionally
changing its UI, features, package identifier, or engine dependency.

Normal builds use the tracked app and Gradle sources directly.
Old ZIP and migration scripts remain available in stable/4.4.
The unverified native GPU experiment remains in next/5.0-gpu
and is not mixed into this baseline.

Build: bash gradlew --no-daemon :app:testDebugUnitTest :app:assembleRelease -PglassPreviewSigning=true -PglassAbi=arm64-v8a
