    # ----- AulaQuest practical IDE installer (shared core) -----
    # The checks and the download of the IDE image. install.sh runs them on their own and run.sh / open.sh
    # run them when this computer does not have the IDE yet, so both commands behave exactly the same.
    # This text is pasted inside the main function of both scripts: it only defines values and functions.
    IMAGE=@@IMAGE@@
    MIN_RAM=@@MIN_RAM_GB@@
    MIN_DISK=@@MIN_DISK_GB@@
    MIN_CPU=@@MIN_CPU_CORES@@
    REC_RAM=@@REC_RAM_GB@@
    REC_DISK=@@REC_DISK_GB@@
    REC_CPU=@@REC_CPU_CORES@@
    MIN_DOCKER_MAJOR=@@MIN_DOCKER_MAJOR@@
    MIN_DOCKER_MINOR=@@MIN_DOCKER_MINOR@@

    if [ -t 1 ] && [ -z "${NO_COLOR:-}" ]; then
        green=$(printf '\033[32m')
        red=$(printf '\033[31m')
        yellow=$(printf '\033[33m')
        cyan=$(printf '\033[36m')
        bold=$(printf '\033[1m')
        reset=$(printf '\033[0m')
    else
        green= red= yellow= cyan= bold= reset=
    fi

    error_codes=()
    error_titles=()
    error_fixes=()
    warnings=0
    docker_ready=0
    docker_root=
    # Docker Desktop for Linux runs its own engine inside a virtual machine, behind its own socket, next to
    # the engine of the system. The IDE cannot open its window from that virtual machine (the X11 socket does
    # not reach it), so the launcher prefers the system engine whenever it answers.
    # True when docker talks to Docker Desktop: DOCKER_HOST wins over DOCKER_CONTEXT, which wins over the
    # current context of the docker configuration. It does not run docker.
    uses_docker_desktop() {
        case "${DOCKER_HOST:-}" in
            *"/.docker/desktop/"*) return 0 ;;
            ?*) return 1 ;;
        esac
        case "${DOCKER_CONTEXT:-}" in
            desktop-linux) return 0 ;;
            ?*) return 1 ;;
        esac
        grep -q '"currentContext"[[:space:]]*:[[:space:]]*"desktop-linux"' \
            "${DOCKER_CONFIG:-$HOME/.docker}/config.json" 2>/dev/null
    }
    # Uses the system engine (or the rootless one) for the rest of the script when it answers. Otherwise
    # system_docker_err keeps what the first one that exists said, which explains the failure better than
    # Docker Desktop does.
    system_docker_err=
    use_system_docker() {
        for sock in /var/run/docker.sock "/run/user/$(id -u)/docker.sock"; do
            [ -S "$sock" ] || continue
            if sock_err=$(DOCKER_HOST="unix://$sock" docker info 2>&1 >/dev/null </dev/null); then
                export DOCKER_HOST="unix://$sock"
                return 0
            fi
            [ -n "$system_docker_err" ] || system_docker_err=${sock_err:-"cannot connect to unix://$sock"}
        done
        return 1
    }
    # When the current docker context points at an engine that is not running, uses the one that answers:
    # the system engine first, then Docker Desktop (which the docker step then explains with APP-E26).
    use_other_docker() {
        use_system_docker && return 0
        sock="$HOME/.docker/desktop/docker.sock"
        [ -S "$sock" ] && DOCKER_HOST="unix://$sock" docker info >/dev/null 2>&1 </dev/null || return 1
        export DOCKER_HOST="unix://$sock"
    }
    # Steps are numbered "[n/total]"; the script that runs the core sets the total.
    step_no=0
    step_total=5

    say() { printf '%s\n' "$*"; }
    ok() { printf '%s[OK]%s %s\n' "$green" "$reset" "$*"; }
    # A line that tells what is going on, under the current step.
    info() { printf '%s%s%s\n' "$cyan" "$*" "$reset"; }
    # A passed check prints "[OK] Detected: ..."; a failed one prints only its [X] line.
    detected() {
        if [ "$1" = ok ]; then ok "$2"; fi
    }
    warn() { warnings=$((warnings + 1)); printf '%s[!]%s %s (%s)\n' "$yellow" "$reset" "$2" "$1"; }
    add_error() {
        error_codes+=("$1")
        error_titles+=("$2")
        error_fixes+=("$3")
        printf '%s[X]%s %s  %s\n' "$red" "$reset" "$1" "$2"
    }
    step() {
        step_no=$((step_no + 1))
        [ "$step_no" -eq 1 ] || say ""
        printf '%s[%s/%s] %s%s\n' "$bold" "$step_no" "$step_total" "$1" "$reset"
    }
    print_error_blocks() {
        i=0
        while [ "$i" -lt "${#error_codes[@]}" ]; do
            say ""
            printf '%s[X] %s%s  %s\n' "$red" "${error_codes[$i]}" "$reset" "${error_titles[$i]}"
            say ""
            printf '    %s\n' @@M_LABEL_HOWTO@@
            while IFS= read -r line; do
                say "      $line"
            done <<< "${error_fixes[$i]}"
            i=$((i + 1))
        done
    }
    print_banner() {
        cat <<'BANNER'
    _         _        ___                  _     ___ ____  _____
   / \  _   _| | __ _ / _ \ _   _  ___  ___| |_  |_ _|  _ \| ____|
  / _ \| | | | |/ _` | | | | | | |/ _ \/ __| __|  | || | | |  _|
 / ___ \ |_| | | (_| | |_| | |_| |  __/\__ \ |_   | || |_| | |___
/_/   \_\__,_|_|\__,_|\__\_\\__,_|\___||___/\__| |___|____/|_____|
BANNER
        say ""
        say "$1"
        say ""
    }

    # Checks this computer and downloads the IDE image: five steps. Returns 1, after printing what to fix,
    # when a check fails or the download fails; nothing is downloaded while there are errors.
    install_ide() {
        step @@M_STEP_SYSTEM@@
        kernel=$(uname -s 2>/dev/null)
        machine=$(uname -m 2>/dev/null)
        if [ "$kernel" = Linux ] && { [ "$machine" = x86_64 ] || [ "$machine" = amd64 ]; }; then
            detected ok "$(printf '%s %s %s' @@M_LABEL_DETECTED@@ "$kernel" "$machine")"
        else
            detected bad "$(printf '%s %s %s' @@M_LABEL_DETECTED@@ "$kernel" "$machine")"
            add_error APP-E01 @@M_E01_TITLE@@ @@M_E01_FIX_LINUX@@
        fi

        step @@M_STEP_DOCKER@@
        if ! command -v docker >/dev/null 2>&1; then
            add_error APP-E03 @@M_E03_TITLE@@ @@M_E03_FIX_LINUX@@
        else
            docker_answers=1
            if ! info_err=$(docker info 2>&1 >/dev/null </dev/null); then
                use_other_docker || docker_answers=0
            fi
            # The IDE cannot show its window from Docker Desktop: only the engine of the system counts.
            if [ "$docker_answers" = 1 ] && uses_docker_desktop && ! use_system_docker; then
                docker_answers=0
            fi
            if [ "$docker_answers" = 0 ] && uses_docker_desktop && [ -z "$system_docker_err" ]; then
                # Only Docker Desktop, and no engine of the system to use instead.
                add_error APP-E26 @@M_E26_TITLE@@ @@M_E26_FIX_LINUX@@
            elif [ "$docker_answers" = 0 ]; then
                # On Docker Desktop the engine of the system is the one that matters: explain why it failed.
                if uses_docker_desktop; then info_err=$system_docker_err; fi
                case "$info_err" in
                    *"permission denied"*|*"Permission denied"*)
                        add_error APP-E05 @@M_E05_TITLE@@ @@M_E05_FIX_LINUX@@ ;;
                    *)
                        add_error APP-E04 @@M_E04_TITLE@@ @@M_E04_FIX_LINUX@@ ;;
                esac
                # What docker itself said, so whoever helps the student sees the real cause.
                last_line=$(printf '%s\n' "$info_err" | sed '/^[[:space:]]*$/d' | tail -n 1)
                [ -z "$last_line" ] || say "    docker: $last_line"
            else
                docker_ready=1
                server_version=$(docker version --format '{{.Server.Version}}' 2>/dev/null </dev/null)
                docker_root=$(docker info --format '{{.DockerRootDir}}' 2>/dev/null </dev/null)
                docker_detail=$(printf '%s Docker %s' @@M_LABEL_DETECTED@@ "$server_version")
                major=${server_version%%.*}
                rest=${server_version#*.}
                minor=${rest%%.*}
                case "$major" in ''|*[!0-9]*) major=0 ;; esac
                case "$minor" in ''|*[!0-9]*) minor=0 ;; esac
                if [ "$major" -lt "$MIN_DOCKER_MAJOR" ] || { [ "$major" -eq "$MIN_DOCKER_MAJOR" ] && [ "$minor" -lt "$MIN_DOCKER_MINOR" ]; }; then
                    detected bad "$docker_detail"
                    add_error APP-E06 @@M_E06_TITLE@@ @@M_E06_FIX_LINUX@@
                else
                    detected ok "$docker_detail"
                fi
            fi
        fi

        step @@M_STEP_DISPLAY@@
        if [ -n "${DISPLAY:-}" ] && [ -d /tmp/.X11-unix ]; then
            detected ok "$(printf '%s Display %s' @@M_LABEL_DETECTED@@ "$DISPLAY")"
        else
            add_error APP-E11 @@M_E11_TITLE@@ @@M_E11_FIX_LINUX@@
        fi

        step @@M_STEP_RESOURCES@@
        mem_kb=$(awk '/^MemTotal:/ {print $2}' /proc/meminfo 2>/dev/null)
        case "$mem_kb" in ''|*[!0-9]*) mem_kb=0 ;; esac
        ram_gb=$(( (mem_kb + 524288) / 1048576 ))
        cores=$(nproc 2>/dev/null || getconf _NPROCESSORS_ONLN 2>/dev/null)
        case "$cores" in ''|*[!0-9]*) cores=0 ;; esac
        disk_dir=$docker_root
        if [ -z "$disk_dir" ] || [ ! -d "$disk_dir" ]; then
            if [ -d /var/lib ]; then disk_dir=/var/lib; else disk_dir=/; fi
        fi
        disk_kb=$(df -Pk "$disk_dir" 2>/dev/null | awk 'NR==2 {print $4}')
        case "$disk_kb" in ''|*[!0-9]*) disk_kb=0 ;; esac
        disk_gb=$(( disk_kb / 1048576 ))
        ram_detail=$(printf '%s RAM %s GB - %s %s GB, %s %s GB' @@M_LABEL_DETECTED@@ "$ram_gb" @@M_LABEL_MINIMUM@@ "$MIN_RAM" @@M_LABEL_RECOMMENDED@@ "$REC_RAM")
        cpu_detail=$(printf '%s CPU %s - %s %s, %s %s' @@M_LABEL_DETECTED@@ "$cores" @@M_LABEL_MINIMUM@@ "$MIN_CPU" @@M_LABEL_RECOMMENDED@@ "$REC_CPU")
        disk_detail=$(printf '%s Disk %s GB - %s %s GB, %s %s GB' @@M_LABEL_DETECTED@@ "$disk_gb" @@M_LABEL_MINIMUM@@ "$MIN_DISK" @@M_LABEL_RECOMMENDED@@ "$REC_DISK")
        # The three checks print their line first and the recommendation warnings follow together.
        ram_low=0 cpu_low=0 disk_low=0
        if [ "$ram_gb" -lt "$MIN_RAM" ]; then
            add_error APP-E08 @@M_E08_TITLE@@ @@M_E08_FIX_LINUX@@
        else
            detected ok "$ram_detail"
            [ "$ram_gb" -lt "$REC_RAM" ] && ram_low=1
        fi
        if [ "$cores" -lt "$MIN_CPU" ]; then
            add_error APP-E09 @@M_E09_TITLE@@ @@M_E09_FIX_LINUX@@
        else
            detected ok "$cpu_detail"
            [ "$cores" -lt "$REC_CPU" ] && cpu_low=1
        fi
        if [ "$disk_gb" -lt "$MIN_DISK" ]; then
            add_error APP-E10 @@M_E10_TITLE@@ @@M_E10_FIX_LINUX@@
        else
            detected ok "$disk_detail"
            [ "$disk_gb" -lt "$REC_DISK" ] && disk_low=1
        fi
        [ "$ram_low" -eq 0 ] || warn APP-W01 @@M_W01_TEXT@@
        [ "$cpu_low" -eq 0 ] || warn APP-W02 @@M_W02_TEXT@@
        [ "$disk_low" -eq 0 ] || warn APP-W03 @@M_W03_TEXT@@

        # Nothing is downloaded while there are errors: the blocks below say what to fix first.
        if [ "${#error_codes[@]}" -eq 0 ]; then
            step @@M_STEP_IMAGE@@
            existing=$(docker ps -a --filter 'name=^/tpi-desktop$' --format '{{.Names}}' 2>/dev/null </dev/null)
            [ -z "$existing" ] || warn APP-W04 @@M_W04_TEXT@@
            if [ -z "$IMAGE" ]; then
                say @@M_PULL_SKIP@@
            else
                pull_log=$(mktemp 2>/dev/null || echo "/tmp/aulaquest-pull.$$")
                docker pull "$IMAGE" >"$pull_log" 2>&1 </dev/null &
                pull_pid=$!
                tick=0
                while kill -0 "$pull_pid" 2>/dev/null; do
                    if [ -t 1 ]; then
                        # docker prints no byte counts when it is not on a terminal, only one line per layer:
                        # the bar is the share of layers finished, an estimate that can pause on a big layer.
                        layers=$(grep -c 'Pulling fs layer' "$pull_log" 2>/dev/null)
                        finished=$(grep -c -E 'Pull complete|Already exists' "$pull_log" 2>/dev/null)
                        case "$layers" in ''|*[!0-9]*) layers=0 ;; esac
                        case "$finished" in ''|*[!0-9]*) finished=0 ;; esac
                        pct=0
                        [ "$layers" -gt 0 ] && pct=$(( finished * 100 / layers ))
                        [ "$pct" -gt 99 ] && pct=99
                        fill=$(( pct / 5 ))
                        bar=$(printf '%*s' "$fill" '' | tr ' ' '#')$(printf '%*s' $(( 20 - fill )) '' | tr ' ' '-')
                        case $(( tick % 4 )) in 0) spin='|' ;; 1) spin='/' ;; 2) spin='-' ;; *) spin='\' ;; esac
                        printf '\r    [%s] %3d%% %s' "$bar" "$pct" "$spin"
                    fi
                    tick=$((tick + 1))
                    sleep 0.25
                done
                wait "$pull_pid"
                pull_rc=$?
                [ -t 1 ] && printf '\r\033[K'
                if [ "$pull_rc" -eq 0 ]; then
                    ok @@M_OK_IMAGE@@
                else
                    add_error APP-E12 @@M_E12_TITLE@@ @@M_E12_FIX_LINUX@@
                    tail -n 1 "$pull_log" 2>/dev/null | sed 's/^/    docker: /'
                fi
                rm -f "$pull_log"
            fi
        fi

        if [ "${#error_codes[@]}" -gt 0 ]; then
            print_error_blocks
            say ""
            printf '%s%s%s\n' "$red" @@M_SUMMARY_FAILED@@ "$reset"
            return 1
        fi
        return 0
    }
    # ----- end of the shared core -----
