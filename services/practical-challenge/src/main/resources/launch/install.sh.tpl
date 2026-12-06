#!/usr/bin/env bash
# AulaQuest practical IDE installer for Linux.
# It checks this computer and downloads the IDE image. It does not install Docker, does not ask for
# sudo and does not write anything outside what "docker pull" does.
# Everything is inside a function, so a truncated download runs nothing.
main() {
@@INSTALL_CORE@@

    print_banner @@M_BANNER_SUBTITLE@@
    install_ide || exit 1
    exit 0
}
main "$@"
