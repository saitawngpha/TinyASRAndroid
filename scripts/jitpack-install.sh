#!/bin/bash
# JitPack's install step (jitpack.yml): installs the released AAR into the local Maven repository, where JitPack
# picks it up. JitPack sets GROUP, ARTIFACT and VERSION (the tag). Nothing is compiled.
set -euo pipefail
REPO=saitawngpha/TinyASRAndroid
GROUP="${GROUP:-com.github.saitawngpha}"
ARTIFACT="${ARTIFACT:-TinyASRAndroid}"
VERSION="${VERSION:?JitPack sets VERSION}"
WORK="$(mktemp -d)"

# A release tag gets its own AAR. A commit or branch build (e.g. main-SNAPSHOT) gets the latest release's AAR,
# since only releases have one.
RELEASE="$VERSION"
if ! [[ "$VERSION" =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]]; then
  RELEASE="$(curl -fsSI "https://github.com/$REPO/releases/latest" | tr -d '\r' | sed -n 's#^[Ll]ocation: .*/releases/tag/##p')"
  [ -n "$RELEASE" ] || { echo "no GitHub release yet"; exit 1; }
  echo "$VERSION is not a release: using the latest release, $RELEASE"
fi

AAR_URL="https://github.com/$REPO/releases/download/$RELEASE/tinyasr-$RELEASE.aar"
POM_URL="https://raw.githubusercontent.com/$REPO/maven/com/saitawngpha/tinyasr/$RELEASE/tinyasr-$RELEASE.pom"
curl -fsSL -o "$WORK/tinyasr.aar" "$AAR_URL" \
  || { echo "No release $RELEASE with tinyasr-$RELEASE.aar: run Actions → Release with version $RELEASE first."; exit 1; }
curl -fsSL -o "$WORK/release.pom" "$POM_URL"

# Check the download against the checksum the Release workflow published.
EXPECTED="$(curl -fsSL "$AAR_URL.sha256" | tr -d '[:space:]')"
ACTUAL="$( (sha256sum "$WORK/tinyasr.aar" 2>/dev/null || shasum -a 256 "$WORK/tinyasr.aar") | cut -d' ' -f1)"
[ "$EXPECTED" = "$ACTUAL" ] || { echo "checksum mismatch: $ACTUAL, release says $EXPECTED"; exit 1; }

# Same POM (dependencies included) under JitPack's coordinates. No Gradle module metadata is published on JitPack,
# so the marker that points Gradle to it goes.
sed -e "s#<groupId>com.saitawngpha</groupId>#<groupId>$GROUP</groupId>#" \
    -e "s#<artifactId>tinyasr</artifactId>#<artifactId>$ARTIFACT</artifactId>#" \
    -e "s#<version>$RELEASE</version>#<version>$VERSION</version>#" \
    -e '/published-with-gradle-metadata/d' \
    "$WORK/release.pom" > "$WORK/tinyasr.pom"
grep -q "<groupId>$GROUP</groupId>" "$WORK/tinyasr.pom"

# Run from the temporary folder: a pom.xml in the current folder would make Maven treat it as a project.
(cd "$WORK" && mvn -B install:install-file -Dfile=tinyasr.aar -DpomFile=tinyasr.pom \
  -DgroupId="$GROUP" -DartifactId="$ARTIFACT" -Dversion="$VERSION" -Dpackaging=aar)
ls -l "$HOME/.m2/repository/${GROUP//.//}/$ARTIFACT/$VERSION/" || true

# JitPack reads the group, artifact and version from a pom.xml in the project folder to find the installed files in
# ~/.m2, and expects the artifacts in the project folder too.
cp "$WORK/tinyasr.pom" pom.xml
cp "$WORK/tinyasr.aar" "$ARTIFACT-$VERSION.aar"
echo "installed $GROUP:$ARTIFACT:$VERSION (from release $RELEASE)"
