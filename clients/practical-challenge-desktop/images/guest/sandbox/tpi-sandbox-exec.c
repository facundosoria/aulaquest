#define _GNU_SOURCE
#include <errno.h>
#include <fcntl.h>
#include <grp.h>
#include <linux/landlock.h>
#include <linux/prctl.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/prctl.h>
#include <sys/stat.h>
#include <sys/syscall.h>
#include <unistd.h>

#ifndef __NR_landlock_create_ruleset
#if defined(__x86_64__)
#define __NR_landlock_create_ruleset 444
#define __NR_landlock_add_rule 445
#define __NR_landlock_restrict_self 446
#elif defined(__aarch64__)
#define __NR_landlock_create_ruleset 444
#define __NR_landlock_add_rule 445
#define __NR_landlock_restrict_self 446
#endif
#endif

#ifndef LANDLOCK_CREATE_RULESET_VERSION
#define LANDLOCK_CREATE_RULESET_VERSION (1U << 0)
#endif

/* Debian bookworm ships Landlock headers older than ABI 3; the kernel decides what is supported. */
#ifndef LANDLOCK_ACCESS_FS_TRUNCATE
#define LANDLOCK_ACCESS_FS_TRUNCATE (1ULL << 14)
#endif

/* Landlock ABI 4 network rules: the server profile may bind only the declared ports. */
#ifndef LANDLOCK_ACCESS_NET_BIND_TCP
#define LANDLOCK_ACCESS_NET_BIND_TCP (1ULL << 0)
#endif
#ifndef LANDLOCK_RULE_NET_PORT
#define LANDLOCK_RULE_NET_PORT 2
#endif

#define MAX_BIND_TCP_PORTS 8
#define LANDLOCK_NET_ABI 4

/* Ruleset attribute with the network field of ABI 4; the kernel reads only the size it was given. */
struct tpi_ruleset_attr {
    __u64 handled_access_fs;
    __u64 handled_access_net;
};

struct tpi_net_port_attr {
    __u64 allowed_access;
    __u64 port;
};

#define RO_FLAGS (LANDLOCK_ACCESS_FS_EXECUTE | LANDLOCK_ACCESS_FS_READ_FILE | LANDLOCK_ACCESS_FS_READ_DIR)
/* Rights valid on regular files and device nodes; directory-only rights make add_rule fail with EINVAL. */
#define FILE_ONLY_FLAGS (LANDLOCK_ACCESS_FS_EXECUTE | LANDLOCK_ACCESS_FS_READ_FILE | \
                         LANDLOCK_ACCESS_FS_WRITE_FILE | LANDLOCK_ACCESS_FS_TRUNCATE)
#define RW_FLAGS (RO_FLAGS | LANDLOCK_ACCESS_FS_WRITE_FILE | LANDLOCK_ACCESS_FS_REMOVE_DIR | \
                  LANDLOCK_ACCESS_FS_REMOVE_FILE | LANDLOCK_ACCESS_FS_MAKE_DIR | \
                  LANDLOCK_ACCESS_FS_MAKE_REG | LANDLOCK_ACCESS_FS_MAKE_SYM | LANDLOCK_ACCESS_FS_TRUNCATE)

static int landlock_create_ruleset(const struct landlock_ruleset_attr *attr, size_t size, __u32 flags) {
    return syscall(__NR_landlock_create_ruleset, attr, size, flags);
}

static int landlock_add_rule(int ruleset_fd, enum landlock_rule_type type, const void *attr, __u32 flags) {
    return syscall(__NR_landlock_add_rule, ruleset_fd, type, attr, flags);
}

static int landlock_restrict_self(int ruleset_fd, __u32 flags) {
    return syscall(__NR_landlock_restrict_self, ruleset_fd, flags);
}

int main(int argc, char **argv) {
    char *cgroup_path = NULL;
    uid_t target_uid = 1000;
    gid_t target_gid = 1000;
    int cmd_idx = -1;
    __u64 bind_ports[MAX_BIND_TCP_PORTS];
    int bind_count = 0;

    for (int i = 1; i < argc; i++) {
        if (strcmp(argv[i], "--") == 0) {
            cmd_idx = i + 1;
            break;
        }
        if (strcmp(argv[i], "--cgroup") == 0 && i + 1 < argc) {
            cgroup_path = argv[++i];
        } else if (strcmp(argv[i], "--uid") == 0 && i + 1 < argc) {
            target_uid = (uid_t)strtoul(argv[++i], NULL, 10);
        } else if (strcmp(argv[i], "--gid") == 0 && i + 1 < argc) {
            target_gid = (gid_t)strtoul(argv[++i], NULL, 10);
        } else if (strcmp(argv[i], "--bind-tcp") == 0 && i + 1 < argc) {
            /* Validated by the host-side policy (1024..65535, at most 8); range-checked again here. */
            unsigned long port = strtoul(argv[++i], NULL, 10);
            if (port < 1024 || port > 65535 || bind_count >= MAX_BIND_TCP_PORTS) {
                fprintf(stderr, "tpi-sandbox-exec: invalid --bind-tcp port\n");
                return 1;
            }
            bind_ports[bind_count++] = (__u64)port;
        } else if (strcmp(argv[i], "--rw") == 0 || strcmp(argv[i], "--ro") == 0) {
            i++;
        }
    }

    if (cmd_idx < 0 || cmd_idx >= argc) {
        fprintf(stderr, "tpi-sandbox-exec: missing command after --\n");
        return 1;
    }

    if (cgroup_path) {
        char procs_path[4096];
        snprintf(procs_path, sizeof(procs_path), "%s/cgroup.procs", cgroup_path);
        int fd = open(procs_path, O_WRONLY);
        if (fd < 0) {
            perror("tpi-sandbox-exec: open cgroup.procs");
            return 1;
        }
        char pid_buf[32];
        int len = snprintf(pid_buf, sizeof(pid_buf), "%d\n", getpid());
        if (write(fd, pid_buf, len) < 0) {
            perror("tpi-sandbox-exec: write cgroup.procs");
            close(fd);
            return 1;
        }
        close(fd);
    }

    int abi = landlock_create_ruleset(NULL, 0, LANDLOCK_CREATE_RULESET_VERSION);
    if (abi < 1) {
        fprintf(stderr, "tpi-sandbox-exec: Landlock not supported or ABI < 1 (abi=%d, errno=%d)\n", abi, errno);
        return 126;
    }

    /* TRUNCATE exists from ABI 3; older kernels reject a ruleset that handles it. */
    if (bind_count > 0 && abi < LANDLOCK_NET_ABI) {
        fprintf(stderr, "tpi-sandbox-exec: --bind-tcp needs Landlock ABI >= %d (abi=%d)\n", LANDLOCK_NET_ABI, abi);
        return 126;
    }

    const __u64 supported = (abi >= 3) ? ~0ULL : ~(__u64)LANDLOCK_ACCESS_FS_TRUNCATE;
    struct tpi_ruleset_attr attr = {
        .handled_access_fs = RW_FLAGS & supported,
        .handled_access_net = 0,
    };
    size_t attr_size = sizeof(struct landlock_ruleset_attr);
    if (bind_count > 0) {
        /* Once TCP bind is handled, every bind is denied unless a port rule allows it. */
        attr.handled_access_net = LANDLOCK_ACCESS_NET_BIND_TCP;
        attr_size = sizeof(attr);
    }
    int ruleset_fd = landlock_create_ruleset((const struct landlock_ruleset_attr *)&attr, attr_size, 0);
    if (ruleset_fd < 0) {
        perror("tpi-sandbox-exec: landlock_create_ruleset");
        return 126;
    }

    for (int i = 1; i < cmd_idx - 1; i++) {
        if ((strcmp(argv[i], "--rw") == 0 || strcmp(argv[i], "--ro") == 0) && i + 1 < cmd_idx) {
            const char *path = argv[i + 1];
            __u64 access = (strcmp(argv[i], "--rw") == 0) ? RW_FLAGS : RO_FLAGS;
            int fd = open(path, O_PATH | O_CLOEXEC);
            if (fd >= 0) {
                struct stat st;
                if (fstat(fd, &st) == 0 && !S_ISDIR(st.st_mode)) access &= FILE_ONLY_FLAGS;
                access &= supported;
                struct landlock_path_beneath_attr path_attr = {
                    .allowed_access = access,
                    .parent_fd = fd,
                };
                if (landlock_add_rule(ruleset_fd, LANDLOCK_RULE_PATH_BENEATH, &path_attr, 0) < 0) {
                    fprintf(stderr, "tpi-sandbox-exec: landlock_add_rule %s: %s\n", path, strerror(errno));
                    close(fd);
                    close(ruleset_fd);
                    return 126;
                }
                close(fd);
            }
            i++;
        }
    }

    for (int i = 0; i < bind_count; i++) {
        struct tpi_net_port_attr port_attr = {
            .allowed_access = LANDLOCK_ACCESS_NET_BIND_TCP,
            .port = bind_ports[i],
        };
        if (landlock_add_rule(ruleset_fd, LANDLOCK_RULE_NET_PORT, &port_attr, 0) < 0) {
            fprintf(stderr, "tpi-sandbox-exec: landlock_add_rule bind-tcp %llu: %s\n",
                    (unsigned long long)bind_ports[i], strerror(errno));
            close(ruleset_fd);
            return 126;
        }
    }

    if (prctl(PR_SET_NO_NEW_PRIVS, 1, 0, 0, 0) < 0) {
        perror("tpi-sandbox-exec: prctl(PR_SET_NO_NEW_PRIVS)");
        close(ruleset_fd);
        return 1;
    }

    if (landlock_restrict_self(ruleset_fd, 0) < 0) {
        perror("tpi-sandbox-exec: landlock_restrict_self");
        close(ruleset_fd);
        return 126;
    }
    close(ruleset_fd);

    if (setgroups(0, NULL) < 0) {
        perror("tpi-sandbox-exec: setgroups");
        return 1;
    }
    if (setgid(target_gid) < 0) {
        perror("tpi-sandbox-exec: setgid");
        return 1;
    }
    if (setuid(target_uid) < 0) {
        perror("tpi-sandbox-exec: setuid");
        return 1;
    }

    execvp(argv[cmd_idx], &argv[cmd_idx]);
    perror("tpi-sandbox-exec: execvp");
    return 127;
}
