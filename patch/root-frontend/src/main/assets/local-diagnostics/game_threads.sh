#!/system/bin/sh
# Only the fixed mainland-China Honor of Kings package. No arbitrary packages or paths.
printf '=== 王者荣耀 thread snapshot ===\n'
printf 'uid='; id -u
pids="$(pidof com.tencent.tmgp.sgame 2>/dev/null)"
if [ -z "$pids" ]; then
    printf 'Game process not running (com.tencent.tmgp.sgame).\n'
    exit 0
fi
count=0
for pid in $pids; do
    case "$pid" in ''|*[!0-9]*) continue ;; esac
    [ -d "/proc/$pid/task" ] || continue
    printf '\nPID %s\n' "$pid"
    for task in /proc/"$pid"/task/[0-9]*; do
        [ -d "$task" ] || continue
        tid="${task##*/}"
        case "$tid" in ''|*[!0-9]*) continue ;; esac
        if [ "$count" -ge 120 ]; then
            printf '\nSnapshot stopped at 120 threads; not a complete list.\n'
            exit 0
        fi
        count=$((count + 1))
        printf '\nTID %s name=' "$tid"
        cat "$task/comm" 2>/dev/null || printf 'unavailable\n'
        if [ -r "$task/status" ]; then
            grep -E '^(State|Cpus_allowed_list|voluntary_ctxt_switches|nonvoluntary_ctxt_switches):' "$task/status" 2>/dev/null || :
        fi
        if [ -r "$task/sched" ]; then
            grep -E '^(policy|prio|nr_switches)[[:space:]]*:' "$task/sched" 2>/dev/null || :
        fi
        # /proc/TID/stat's comm can contain spaces/parentheses. Remove the prefix through
        # the last ") " before counting the remaining fields (original fields 39-41).
        if [ -r "$task/stat" ]; then
            awk '{ sub(/^.*\) /, ""); if (NF >= 39) printf "last_cpu: %s\nrt_priority: %s\nsched_policy: %s\n", $37, $38, $39 }' "$task/stat" 2>/dev/null || :
        fi
    done
done
printf '\nThreads shown: %s\n' "$count"
