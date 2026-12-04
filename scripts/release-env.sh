# Shared release metadata. Source this file from the repository root.
source release.properties
: "${BOOTSTRAP_MODELS:=0}"
export BOOTSTRAP_MODELS RELEASE_READY
export PACKAGE_ID VERSION_CODE VERSION_NAME MODEL_PACK
export SIGNER_SHA256=67c53c0e72d091de77440126a1ffcc6e6759f8c8c80ea8754bfe2be283cec70c
TAG="v$VERSION_NAME"
APK_NAME="Friday-$VERSION_NAME-arm64.apk"
ANDROID_TOOLS="$ANDROID_HOME/build-tools/35.0.0"
[[ "$VERSION_NAME" =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]]
[[ "$VERSION_CODE" =~ ^[1-9][0-9]*$ ]]
