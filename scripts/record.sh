#!/bin/bash
mkdir -p out
adb install -r MyTV.apk
adb shell wm size
adb shell am start -n com.mytv/.MainActivity
sleep 45
k(){ adb shell input keyevent $1; sleep ${2:-1.5}; }
shot(){ adb exec-out screencap -p > out/$1.png; }
adb shell screenrecord --time-limit 170 --size 1920x1080 --bit-rate 10000000 /sdcard/r.mp4 &
RP=$!
shot s01_home
sleep 10; shot s02_home_later
sleep 4
# down to channel rows
for i in 1 2 3; do k 20 2; done; shot s03_rows
for i in 1 2 3; do k 20 2; done; shot s04_rows2
k 23 4; shot s05_after_open
for i in 1 2 3; do k 20 2; done; shot s06_detail
k 4 3; shot s07_back
# to rail and news
k 21 1.5; shot s08_rail
k 20 1.5; k 20 1.5; shot s09_news_or_next
k 23 3; shot s10_pressed
sleep 6; shot s11_news
for i in 1 2; do k 22 2; done; shot s12_news2
wait $RP
adb pull /sdcard/r.mp4 out/r.mp4
adb logcat -d -t 300 > out/log.txt
