#!/usr/bin/env bash
# Copies the files of the Gradle plugin that go to the Gradle Plugin Portal (jars, POM, Gradle module file) into
# one directory. Used by .github/workflows/publish-gradle-plugin.yml to attest and verify exactly these files.
#
#   scripts/collect-gradle-plugin-files.sh <version> <target directory>
set -euo pipefail

version="$1"
target="$2"
module=openapi-overlay-gradle-plugin
base="$module-$version"

mkdir -p "$target"
cp "$module/build/libs/$base.jar" "$module/build/libs/$base-sources.jar" "$module/build/libs/$base-javadoc.jar" "$target/"
cp "$module/build/publications/pluginMaven/pom-default.xml" "$target/$base.pom"
cp "$module/build/publications/pluginMaven/module.json" "$target/$base.module"
echo "Collected $(find "$target" -type f | wc -l | tr -d ' ') files into $target"
