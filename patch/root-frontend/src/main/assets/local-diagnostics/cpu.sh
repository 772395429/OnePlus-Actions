#!/system/bin/sh
# Fixed read-only diagnostic. No input, network, writes, or app-private files.
printf '=== CPU / kernel diagnostics ===\n'
printf 'uid='; id -u
printf 'android='; getprop ro.build.version.release
printf 'kernel='; uname -r
printf 'online CPUs: '; cat /sys/devices/system/cpu/online 2>/dev/null || printf 'unavailable\n'
printf 'possible CPUs: '; cat /sys/devices/system/cpu/possible 2>/dev/null || printf 'unavailable\n'
for policy in /sys/devices/system/cpu/cpufreq/policy*; do
    [ -d "$policy" ] || continue
    printf '\n[%s]\n' "${policy##*/}"
    for field in affected_cpus related_cpus scaling_governor scaling_cur_freq scaling_min_freq scaling_max_freq cpuinfo_min_freq cpuinfo_max_freq; do
        [ -r "$policy/$field" ] || continue
        printf '%s: ' "$field"
        cat "$policy/$field" 2>/dev/null || printf 'unavailable\n'
    done
done
printf '\n=== Load average ===\n'
cat /proc/loadavg 2>/dev/null || printf 'unavailable\n'
