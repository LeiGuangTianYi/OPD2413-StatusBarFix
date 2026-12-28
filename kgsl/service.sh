#!/system/bin/sh
# SPDX-License-Identifier: GPL-3.0-or-later
# 适配对象：a709560839/StatusBarMonitor（作者 jj, GPLv3）
# Read-only Adreno telemetry for the OPD2413 monitor. No system or vendor files are modified.
MODDIR=/data/adb/modules/opd2413_sbm_gpu
cd "$MODDIR" || exit 1
umask 077
exec 9>>collector.lock
/data/adb/ksu/bin/busybox flock -n 9 || exit 0
GPU=/sys/class/kgsl/kgsl-3d0
PANEL=/sys/class/backlight/panel0-backlight/brightness
while [ "$(getprop sys.boot_completed)" != 1 ]; do
    [ ! -e disable ] && [ ! -e remove ] || exit 0
    sleep 2
done
[ "$(getprop ro.product.model)" = OPD2413 ] || exit 0
while [ -f module.prop ] && [ ! -e disable ] && [ ! -e remove ]; do
    if [ ! -r "$GPU/gpu_busy_percentage" ] || [ ! -r "$GPU/clock_mhz" ]; then sleep 3; continue; fi
    light=1
    if [ -r "$PANEL" ]; then read -r light < "$PANEL" || light=1; fi
    if [ "$light" = 0 ]; then sleep 3; continue; fi
    if read -r t rest < /proc/uptime && read -r freq rest < "$GPU/clock_mhz" && read -r busy rest < "$GPU/gpu_busy_percentage"; then
        busy=${busy%\%}
        case "$freq:$busy" in *[!0-9:]*|:*|*:) ;; *)
            if [ "$freq" -le 3000 ] && [ "$busy" -le 100 ]; then
                /system/bin/setprop debug.sbm.gpu "${t%.*},$freq,$busy"
            fi
        ;; esac
    fi
    sleep 1
done
