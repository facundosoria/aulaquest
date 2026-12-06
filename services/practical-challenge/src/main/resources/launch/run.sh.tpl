#!/usr/bin/env bash
# AulaQuest practical IDE launcher for Linux (bash).
# When this computer does not have the IDE yet, or the course published a new version, it first runs the
# same checks and download as the installer. Then it starts the IDE, which keeps running in the background,
# so the terminal is free as soon as it is up.
# Everything is inside a function, so a truncated download runs nothing.
main() {
@@INSTALL_CORE@@

    # Printed after an error that stops before the code of the web page is used (empty without a code).
    note_code_not_used=@@NOTE_CODE_NOT_USED@@
    # Printed when the IDE stops after it was started, and once it is up (empty without a code).
    note_new_code=@@NOTE_NEW_CODE@@
    # Printed before a download, which can outlast the code of the web page (empty without a code).
    note_code_expiry=@@NOTE_CODE_EXPIRY@@

    # Stops the launcher on an error (code, title, steps): what to fix, the summary and the note about the
    # code (4th argument), then the exit status (5th, default 1). The error is the last thing the launcher
    # does, so it goes straight to its block instead of a [X] line first.
    stop_launch() {
        error_codes+=("$1")
        error_titles+=("$2")
        error_fixes+=("$3")
        print_error_blocks
        say ""
        printf '%s%s%s\n' "$red" @@M_SUMMARY_LAUNCH_FAILED@@ "$reset"
        [ -z "$4" ] || say "$4"
        exit "${5:-1}"
    }

    print_banner @@M_LAUNCH_SUBTITLE@@

    set -- \
@@ARGS@@
    image=${!#}

    # The IDE is installed when Docker answers and already has this exact image: it is pinned by digest, so
    # a new version of the course is another image and goes through the installer too. A local image id
    # cannot be downloaded, so it counts as installed.
    # On Docker Desktop the IDE cannot open its window: the system engine is used when it answers, and
    # otherwise the installer below stops with APP-E26.
    installed=0
    if [ "$(uname -s 2>/dev/null)" = Linux ] && command -v docker >/dev/null 2>&1 \
            && { ! uses_docker_desktop || use_system_docker; }; then
        case "$image" in
            *@*) docker image inspect "$image" >/dev/null 2>&1 </dev/null && installed=1 ;;
            *) installed=1 ;;
        esac
    fi

    if [ "$installed" = 0 ]; then
        # The five steps of the installer, then the start.
        step_total=6
        if command -v docker >/dev/null 2>&1 && docker info >/dev/null 2>&1 </dev/null; then
            info @@M_LABEL_INSTALLING@@
            [ -z "$note_code_expiry" ] || info "$note_code_expiry"
            say ""
        fi
        if ! install_ide; then
            [ -z "$note_code_not_used" ] || say "$note_code_not_used"
            exit 1
        fi
    else
        # The installer already checked the display; an installed IDE checks it here.
        step_total=2
        step @@M_STEP_DISPLAY@@
        if [ -n "${DISPLAY:-}" ] && [ -d /tmp/.X11-unix ]; then
            detected ok "$(printf '%s Display %s' @@M_LABEL_DETECTED@@ "$DISPLAY")"
        else
            stop_launch APP-E11 @@M_E11_TITLE@@ @@M_E11_FIX_LINUX@@ "$note_code_not_used"
        fi
    fi

    # The reviewer launcher asks for its code and ticket here, after the install (empty in the others).
@@CODE_PROMPT@@    step @@M_STEP_START@@
    existing=$(docker ps -a --filter 'name=^/tpi-desktop$' --format '{{.Names}}' 2>/dev/null </dev/null)
    if [ -n "$existing" ]; then
        stop_launch APP-E14 @@M_E14_TITLE@@ @@M_E14_FIX_LINUX@@ "$note_code_not_used"
    fi
    # The output of docker is kept only to explain an early stop; without a temporary file it is dropped.
    log=$(mktemp "${TMPDIR:-/tmp}/tpi-desktop.XXXXXX" 2>/dev/null) || log=
    trap '[ -z "$log" ] || rm -f "$log"' EXIT HUP INT TERM
    # The IDE runs as uid 1000 without the X cookie of the session, so the X server lets it in only by its
    # local user. When that is the user running this launcher nothing new is allowed: it is the same user.
    if [ "$(id -u 2>/dev/null)" = 1000 ] && command -v xhost >/dev/null 2>&1; then
        xhost "+SI:localuser:$(id -un)" >/dev/null 2>&1 </dev/null || true
    fi
    if command -v setsid >/dev/null 2>&1; then
        nohup setsid docker "$@" </dev/null >"${log:-/dev/null}" 2>&1 &
    else
        nohup docker "$@" </dev/null >"${log:-/dev/null}" 2>&1 &
    fi
    pid=$!
    # An IDE that stops inside this window failed to start; one that is still running is up.
    limit=$(( @@WAIT_SECONDS@@ * 4 ))
    tick=0
    while [ "$tick" -lt "$limit" ] && kill -0 "$pid" 2>/dev/null; do
        if [ -t 1 ]; then
            case $(( tick % 4 )) in 0) spin='|' ;; 1) spin='/' ;; 2) spin='-' ;; *) spin='\' ;; esac
            printf '\r    %s %s %ss' "$spin" @@M_LABEL_WAITING@@ "$(( tick / 4 ))"
        fi
        tick=$((tick + 1))
        sleep 0.25
    done
    [ -t 1 ] && printf '\r\033[K'
    if kill -0 "$pid" 2>/dev/null; then
        ok @@M_OK_STARTED@@
        info @@M_HINT_STOP@@
        info @@M_HINT_NO_WINDOW@@
        info @@M_HINT_XHOST_LINUX@@
        [ -z "$note_new_code" ] || info "$note_new_code"
        exit 0
    fi
    wait "$pid"
    code=$?
    inuse=0
    if [ -n "$log" ]; then
        tail -n 20 "$log" 2>/dev/null | sed '/^[[:space:]]*$/d; s/^/    docker: /'
        if grep 'is already in use' "$log" >/dev/null 2>&1; then inuse=1; fi
        # The window of the IDE could not reach the screen: the X server refused it or was not found.
        if [ "$code" != 0 ] && grep -E 'Authorization required|Missing X server|cannot open display' "$log" >/dev/null 2>&1; then
            code=3
        fi
    elif [ "$code" = 125 ]; then
        # Without the output of docker, a name taken after the check above is told apart by asking again.
        existing=$(docker ps -a --filter 'name=^/tpi-desktop$' --format '{{.Names}}' 2>/dev/null </dev/null)
        [ -z "$existing" ] || inuse=1
    fi
    case "$code" in
        0) ok @@M_OK_CLOSED@@; exit 0 ;;
        3) stop_launch APP-E15 @@M_E15_TITLE@@ @@M_E15_FIX_LINUX@@ "$note_new_code" "$code" ;;
        4) stop_launch APP-E16 @@M_E16_TITLE@@ @@M_E16_FIX_LINUX@@ "$note_new_code" "$code" ;;
        5|6) stop_launch APP-E17 @@M_E17_TITLE@@ @@M_E17_FIX_LINUX@@ "$note_new_code" "$code" ;;
        125)
            if [ "$inuse" = 1 ]; then
                stop_launch APP-E14 @@M_E14_TITLE@@ @@M_E14_FIX_LINUX@@ "$note_code_not_used" "$code"
            fi
            stop_launch APP-E18 @@M_E18_TITLE@@ @@M_E18_FIX@@ "$note_new_code" "$code" ;;
        *) stop_launch APP-E18 @@M_E18_TITLE@@ @@M_E18_FIX@@ "$note_new_code" "$code" ;;
    esac
}
main "$@"
