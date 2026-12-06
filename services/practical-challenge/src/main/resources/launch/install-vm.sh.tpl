#!/bin/sh
# AulaQuest practical IDE installer for macOS, on an Apple chip or an Intel processor (the app that needs no
# Docker). The web page serves one installer per chip; the one without a chip picks the archive for this Mac.
# It downloads the app, checks it against the checksum announced by the platform and installs it for
# this user only. It prints the same banner, steps and error blocks as the Docker installer, in plain POSIX sh.
# Everything is inside a function, so a truncated download runs nothing.
main() {
    if [ -t 1 ] && [ -z "${NO_COLOR:-}" ]; then
        green=$(printf '\033[32m')
        red=$(printf '\033[31m')
        cyan=$(printf '\033[36m')
        bold=$(printf '\033[1m')
        reset=$(printf '\033[0m')
    else
        green= red= cyan= bold= reset=
    fi
    step_no=0
    step_total=4

    say() { printf '%s\n' "$1"; }
    ok() { printf '%s[OK]%s %s\n' "$green" "$reset" "$1"; }
    info() { printf '%s%s%s\n' "$cyan" "$1" "$reset"; }
    step() {
        step_no=$((step_no + 1))
        [ "$step_no" -eq 1 ] || say ""
        printf '%s[%s/%s] %s%s\n' "$bold" "$step_no" "$step_total" "$1" "$reset"
    }
    # Stops on the first error: its code and title, what to fix, where to find more help and the summary.
    fail() {
        say ""
        printf '%s[X] %s%s  %s\n' "$red" "$1" "$reset" "$2"
        say ""
        printf '    %s\n' @@M_LABEL_HOWTO@@
        printf '%s\n' "$3" | while IFS= read -r line; do say "      $line"; done
        say ""
        printf '%s%s%s\n' "$red" @@M_VM_SUMMARY_FAILED@@ "$reset"
        exit 1
    }

    cat <<'BANNER'
@@BANNER@@
BANNER
    say ""
    say @@M_VM_SUBTITLE@@
    say ""

    step @@M_STEP_SYSTEM@@
    [ "$(uname -s 2>/dev/null)" = Darwin ] || fail APP-E01 @@M_E01_TITLE@@ @@M_E01_FIX_MAC@@
    # An Apple chip says so even to a shell Rosetta translates, where uname -m answers x86_64.
    if [ "$(sysctl -n hw.optional.arm64 2>/dev/null)" = 1 ]; then
        chip=apple chip_label=@@M_VM_LABEL_APPLE@@
    elif [ "$(uname -m 2>/dev/null)" = x86_64 ]; then
        chip=intel chip_label=@@M_VM_LABEL_INTEL@@
    else
        fail APP-E01 @@M_E01_TITLE@@ @@M_E01_FIX_MAC@@
    fi
    # The web page gives one command per kind of Mac: on the other kind it stops and says which to use.
    case @@CHIP@@:$chip in
        apple:intel) fail APP-E21 @@M_E21_TITLE@@ @@M_E21_FIX_APPLE@@ ;;
        intel:apple) fail APP-E21 @@M_E21_TITLE@@ @@M_E21_FIX_INTEL@@ ;;
    esac
    if [ "$chip" = apple ]; then
        url=@@URL@@ sha=@@SHA256@@
        [ -n "$url" ] || fail APP-E13 @@M_E13_TITLE@@ @@M_E13_FIX_MAC@@
    else
        url=@@INTEL_URL@@ sha=@@INTEL_SHA256@@
        [ -n "$url" ] || fail APP-E13 @@M_E13_TITLE@@ @@M_E13_FIX_INTEL@@
    fi
    ok "$(printf '%s macOS %s (%s)' @@M_LABEL_DETECTED@@ "$(sw_vers -productVersion 2>/dev/null)" "$chip_label")"

    step @@M_VM_STEP_TOOLS@@
    for tool in curl tar shasum codesign mktemp; do
        command -v "$tool" >/dev/null 2>&1 || fail APP-E22 @@M_E22_TITLE@@ @@M_E22_FIX_MAC@@
    done
    ok "$(printf '%s curl, tar, shasum, codesign, mktemp' @@M_LABEL_DETECTED@@)"

    step @@M_VM_STEP_DOWNLOAD@@
    dest="$HOME/Applications"
    app="$dest/TPI Assessment.app"
    work=$(mktemp -d "${TMPDIR:-/tmp}/tpi-assessment.XXXXXX") || fail APP-E24 @@M_E24_TITLE@@ @@M_E24_FIX_MAC@@
    trap 'rm -rf "$work"' EXIT HUP INT TERM
    curl -fL --progress-bar --proto '=https' --tlsv1.2 --retry 3 -o "$work/app.tar.gz" "$url" \
        || fail APP-E12 @@M_E12_TITLE@@ @@M_E12_FIX_MAC@@
    sum=$(shasum -a 256 "$work/app.tar.gz" | cut -d ' ' -f 1)
    [ "$sum" = "$sha" ] || fail APP-E23 @@M_E23_TITLE@@ @@M_E23_FIX_MAC@@
    ok @@M_VM_OK_CHECKSUM@@

    step @@M_VM_STEP_INSTALL@@
    tar -xzf "$work/app.tar.gz" -C "$work" || fail APP-E24 @@M_E24_TITLE@@ @@M_E24_FIX_MAC@@
    [ -d "$work/TPI Assessment.app" ] || fail APP-E24 @@M_E24_TITLE@@ @@M_E24_FIX_MAC@@
    mkdir -p "$dest" || fail APP-E24 @@M_E24_TITLE@@ @@M_E24_FIX_MAC@@
    rm -rf "$app"
    mv "$work/TPI Assessment.app" "$app" || fail APP-E24 @@M_E24_TITLE@@ @@M_E24_FIX_MAC@@
    xattr -cr "$app" >/dev/null 2>&1 || true
    codesign --verify --deep "$app" >/dev/null 2>&1 || fail APP-E25 @@M_E25_TITLE@@ @@M_E25_FIX_MAC@@
    lsregister=/System/Library/Frameworks/CoreServices.framework/Frameworks/LaunchServices.framework/Support/lsregister
    [ -x "$lsregister" ] && "$lsregister" -f "$app" >/dev/null 2>&1
    ok @@M_VM_OK_INSTALLED@@
    say ""
    info @@M_VM_DONE@@
    exit 0
}
main
