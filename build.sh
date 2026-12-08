#!/bin/sh
# Builds the Android keyboard: app/Skimmer.apk (see build-apk.sh).
set -eu
exec sh "$(cd "$(dirname "$0")" && pwd)/build-apk.sh"
