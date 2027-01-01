#!/bin/bash
# JitPack's install step (jitpack.yml): installs the released AAR into the local Maven repository, where JitPack
# picks it up. JitPack sets GROUP, ARTIFACT and VERSION (the tag). Nothing is compiled.
set -euo pipefail
REPO=saitawngpha/TinyASRAndroid
GROUP="${GROUP:-com.github.saitawngpha}"
ARTIFACT="${ARTIFACT:-TinyASRAndroid}"
VERSION="${VERSION:?JitPack sets VERSION}"
WORK="$(mktemp -d)"

AAR_URL="https://github.com/$REPO/releases/download/$VERSION/tinyasr-$VERSION.aar"
POM_URL="https://raw.githubusercontent.com/$REPO/maven/com/saitawngpha/tinyasr/$VERSION/tinyasr-$VERSION.pom"
curl -fsSL -o "$WORK/tinyasr.aar" "$AAR_URL" \
  || { echo "No release $VERSION with tinyasr-$VERSION.aar: run Actions → Release with version $VERSION first."; exit 1; }
curl -fsSL -o "$WORK/release.pom" "$POM_URL"

# Check the download against the checksum the Release workflow published.
EXPECTED="$(curl -fsSL "$AAR_URL.sha256" | tr -d '[:space:]')"
ACTUAL="$( (sha256sum "$WORK/tinyasr.aar" 2>/dev/null || shasum -a 256 "$WORK/tinyasr.aar") | cut -d' ' -f1)"
[ "$EXPECTED" = "$ACTUAL" ] || { echo "checksum mismatch: $ACTUAL, release says $EXPECTED"; exit 1; }

# Same POM (dependencies included) under JitPack's coordinates. No Gradle module metadata is published on JitPack,
# so the marker that points Gradle to it goes.
sed -e "s#<groupId>com.saitawngpha</groupId>#<groupId>$GROUP</groupId>#" \
    -e "s#<artifactId>tinyasr</artifactId>#<artifactId>$ARTIFACT</artifactId>#" \
    -e '/published-with-gradle-metadata/d' \
    "$WORK/release.pom" > "$WORK/tinyasr.pom"
grep -q "<groupId>$GROUP</groupId>" "$WORK/tinyasr.pom"

mvn -B -q install:install-file -Dfile="$WORK/tinyasr.aar" -DpomFile="$WORK/tinyasr.pom" \
  -DgroupId="$GROUP" -DartifactId="$ARTIFACT" -Dversion="$VERSION" -Dpackaging=aar
echo "installed $GROUP:$ARTIFACT:$VERSION"
