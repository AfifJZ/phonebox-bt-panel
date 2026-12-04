#!/system/bin/sh
# Runs on the phone (nohup), keeps trying until the package service answers, then restores Find Device,
# which MIUI's system_server needs (it crashes every ~10 s without it).
i=0
while [ $i -lt 1500 ]; do
  r=$(cmd package install-existing com.xiaomi.finddevice 2>&1)
  case "$r" in
    *installed*|*Success*) echo "$(date) ok: $r" > /data/local/tmp/fd.ok; exit 0 ;;
  esac
  i=$((i+1))
  sleep 0.2
done
echo "$(date) gave up" > /data/local/tmp/fd.ok
