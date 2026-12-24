#!/usr/bin/env bash
# Installe le prototype dans l'émulateur, le lance et affiche son journal.
# usage : essai.sh <urls séparées par des virgules> [maj] [eteint] [lot]
set -euo pipefail
cd "$(dirname "$0")"
P=io.github.pgii33.sillon.proto
adb wait-for-device
until [ "$(adb shell getprop sys.boot_completed | tr -d '\r')" = 1 ]; do sleep 2; done
# Le Wi-Fi virtuel ne se connecte pas toujours seul.
until adb shell ping -c1 -W2 youtube.com >/dev/null 2>&1; do
  adb shell cmd wifi connect-network AndroidWifi open >/dev/null; sleep 5
done
adb install -r -g build/outputs/apk/debug/ytdlp-android-x86_64-debug.apk >/dev/null
adb logcat -c
adb shell input keyevent KEYCODE_WAKEUP
maj=false; eteint=false; lot=false
for a in "${@:2}"; do case $a in maj) maj=true ;; eteint) eteint=true ;; lot) lot=true ;; esac; done
adb shell am start -n $P/proto.Ecran --es urls "'$1'" --ez maj $maj --ez lot $lot >/dev/null
if $eteint; then sleep 2; adb shell input keyevent KEYCODE_SLEEP; fi
max=0
for _ in $(seq 240); do
  m=$(adb shell "ps -A -o RSS,NAME,ARGS" | awk '/libpython|libffmpeg|libqjs|sillon.proto/{s+=$1} END{print int(s/1024)}')
  [ "$m" -gt "$max" ] && max=$m
  adb logcat -d -s PROTO:I | grep -qE 'FINI|ECHEC' && break
  sleep 1
done
adb logcat -d -s PROTO:I -v raw
echo "MEMOIRE max (appli + yt-dlp) : $max Mo"
