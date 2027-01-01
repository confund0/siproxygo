# Builds SiproxyGo from source: the XMPP library siproxygo-lib at LIB_TAG (Go, gomobile),
# then the APK (Gradle).
#
# Needs: git, Go, JDK 25, the Android SDK with the NDK (ANDROID_HOME, ANDROID_NDK_HOME).
#
#   make aar      libs/bisat.aar from siproxygo-lib LIB_TAG
#   make apk      the release APK (build/outputs/apk/release/); signed when
#                 SIPROXYGO_RELEASE_KEYSTORE and SIPROXYGO_RELEASE_STORE_PASSWORD are set
#   make debug    the debug APK (build/outputs/apk/debug/)
#   make test     the unit tests
#
# LIB_DIR may point at an existing checkout of siproxygo-lib at LIB_TAG; else it is cloned.

LIB_REPO ?= https://github.com/confund0/siproxygo-lib.git
LIB_TAG  ?= v0.6.0
LIB_DIR  ?= build/siproxygo-lib

GOBIN := $(abspath build/gobin)
export GOBIN
export GOFLAGS := -trimpath
export PATH := $(GOBIN):$(PATH)

.PHONY: aar apk debug test

aar: libs/bisat.aar

libs/bisat.aar:
	@[ -d "$(LIB_DIR)" ] || git clone --depth 1 --branch "$(LIB_TAG)" "$(LIB_REPO)" "$(LIB_DIR)"
	cd "$(LIB_DIR)" && go install golang.org/x/mobile/cmd/gomobile golang.org/x/mobile/cmd/gobind
	cd "$(LIB_DIR)" && gomobile bind -target android/arm64 -androidapi 26 -trimpath \
		-ldflags="-s -w" -o "$(abspath libs/bisat.aar)" ./mobile

# gradle.properties points java.io.tmpdir at build/jvm-tmp; Gradle does not make it.
apk: libs/bisat.aar
	mkdir -p build/jvm-tmp
	./gradlew assembleRelease

debug: libs/bisat.aar
	mkdir -p build/jvm-tmp
	./gradlew assembleDebug

test: libs/bisat.aar
	mkdir -p build/jvm-tmp
	./gradlew testDebugUnitTest
