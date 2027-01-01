#!/bin/sh
# Builds everything for Linux into pc/build/dist. Needs: JDK 21 (Temurin), fakeroot, rpm, dpkg-deb.
set -eu
cd "$(dirname "$0")"
version=$(sed -n 's/^geckorium.version=//p' gradle.properties | tr -d '\r')
arch=$(uname -m)
./gradlew "$@" :desktop:createDistributable :desktop:packageDeb :desktop:packageRpm :cli:bundle
mkdir -p build/dist
out=desktop/build/compose/binaries/main

# jpackage writes the package names of the computer that builds, for example
# libasound2t64. Other releases do not have these names, so write our own list.
work=$(mktemp -d)
dpkg-deb -R "$out"/deb/*.deb "$work/deb"
sed -i 's/^Depends:.*/Depends: libc6, libx11-6, libxext6, libxi6, libxrender1, libxtst6, libfontconfig1, libfreetype6, libgl1, xdg-utils/' "$work/deb/DEBIAN/control"
# Its scripts call xdg-desktop-menu, which fails without a desktop. A plain file in
# the right folder does the same, and the package manager removes it again.
rm -f "$work/deb/DEBIAN/postinst" "$work/deb/DEBIAN/prerm" "$work/deb/DEBIAN/preinst" "$work/deb/DEBIAN/postrm"
mkdir -p "$work/deb/usr/share/applications"
mv "$work"/deb/opt/geckorium/lib/*.desktop "$work/deb/usr/share/applications/geckorium.desktop"
fakeroot dpkg-deb -b "$work/deb" "build/dist/geckorium-$version-$arch.deb" >/dev/null
rm -r "${work:?}"
cp "$out"/rpm/*.rpm "build/dist/geckorium-$version-$arch.rpm"
# For every other distribution: unpack it anywhere.
tar -C "$out/app" -czf "build/dist/geckorium-$version-linux-$arch.tar.gz" Geckorium
tar -C cli/build/bundle -czf "build/dist/geckorium-cli-$version-linux-$arch.tar.gz" geckorium
ls -l build/dist
