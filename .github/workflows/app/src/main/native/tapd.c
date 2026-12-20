#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <unistd.h>
#include <fcntl.h>
#include <signal.h>
#include <sys/socket.h>
#include <sys/ioctl.h>
#include <netinet/in.h>
#include <arpa/inet.h>
#include <linux/uinput.h>
#include <linux/input.h>

static int ufd = -1, srv = -1;
static volatile int running = 1;
static int down_codes[32];
static int down_count = 0;

static void emit(int type, int code, int val) {
    if (ufd < 0) return;
    struct input_event ev;
    memset(&ev, 0, sizeof(ev));
    ev.type = type;
    ev.code = code;
    ev.value = val;
    write(ufd, &ev, sizeof(ev));
}

static void syn(void) {
    emit(EV_SYN, SYN_REPORT, 0);
}

static void key_down(int code) {
    emit(EV_KEY, code, 1);
    syn();
    if (down_count < 32) down_codes[down_count++] = code;
}

static void key_up(int code) {
    emit(EV_KEY, code, 0);
    syn();
    for (int i = 0; i < down_count; i++) {
        if (down_codes[i] == code) {
            down_codes[i] = down_codes[--down_count];
            break;
        }
    }
}

static void release_all(void) {
    while (down_count > 0) key_up(down_codes[down_count - 1]);
}

static void on_sig(int sig) {
    (void)sig;
    running = 0;
}

static int setup_uinput(void) {
    ufd = open("/dev/uinput", O_WRONLY | O_NONBLOCK);
    if (ufd < 0) {
        perror("open /dev/uinput");
        return -1;
    }

    ioctl(ufd, UI_SET_EVBIT, EV_KEY);
    ioctl(ufd, UI_SET_EVBIT, EV_SYN);
    for (int i = 1; i < 249; i++) ioctl(ufd, UI_SET_KEYBIT, i);

    struct uinput_user_dev u;
    memset(&u, 0, sizeof(u));
    snprintf(u.name, UINPUT_MAX_NAME_SIZE, "fastkeys_safe_vkbd");
    u.id.bustype = BUS_USB;
    u.id.vendor = 0x1234;
    u.id.product = 0x5678;
    u.id.version = 1;

    if (write(ufd, &u, sizeof(u)) < 0) {
        perror("write uinput");
        close(ufd);
        ufd = -1;
        return -1;
    }

    if (ioctl(ufd, UI_DEV_CREATE) < 0) {
        perror("UI_DEV_CREATE");
        close(ufd);
        ufd = -1;
        return -1;
    }

    usleep(100000);
    return 0;
}

static void handle_line(char *line) {
    char *tok = strtok(line, " \r\n");
    if (!tok) return;

    if (!strcmp(tok, "EXIT")) {
        running = 0;
        return;
    }

    int mode = 0;
    if (!strcmp(tok, "TAP")) mode = 1;
    else if (!strcmp(tok, "DOWN")) mode = 2;
    else if (!strcmp(tok, "UP")) mode = 3;
    else if (!strcmp(tok, "COMBO")) mode = 4;
    else if (!strcmp(tok, "SEQ")) mode = 5;
    else return;

    int codes[16], n = 0;
    while ((tok = strtok(NULL, " \r\n")) && n < 16) {
        codes[n++] = atoi(tok);
    }
    if (n == 0) return;

    if (mode == 1) {
        key_down(codes[0]);
        usleep(10000);
        key_up(codes[0]);
    } else if (mode == 2) {
        key_down(codes[0]);
    } else if (mode == 3) {
        key_up(codes[0]);
    } else if (mode == 4) {
        for (int i = 0; i < n; i++) key_down(codes[i]);
        usleep(15000);
        for (int i = n - 1; i >= 0; i--) key_up(codes[i]);
    } else if (mode == 5) {
        for (int i = 0; i < n; i++) {
            key_down(codes[i]);
            usleep(15000);
            key_up(codes[i]);
            usleep(15000);
        }
    }
}

int main(void) {
    signal(SIGTERM, on_sig);
    signal(SIGINT, on_sig);
    signal(SIGPIPE, SIG_IGN);

    if (setup_uinput() < 0) return 1;

    srv = socket(AF_INET, SOCK_STREAM, 0);
    if (srv < 0) return 1;

    int opt = 1;
    setsockopt(srv, SOL_SOCKET, SO_REUSEADDR, &opt, sizeof(opt));

    struct sockaddr_in addr;
    memset(&addr, 0, sizeof(addr));
    addr.sin_family = AF_INET;
    addr.sin_port = htons(45678);
    addr.sin_addr.s_addr = inet_addr("127.0.0.1");

    if (bind(srv, (struct sockaddr*)&addr, sizeof(addr)) < 0) return 1;
    listen(srv, 4);

    while (running) {
        int cfd = accept(srv, NULL, NULL);
        if (cfd < 0) continue;

        FILE *f = fdopen(cfd, "r");
        if (!f) {
            close(cfd);
            continue;
        }

        char line[512];
        while (running && fgets(line, sizeof(line), f)) {
            handle_line(line);
        }
        fclose(f);
    }

    release_all();
    if (ufd >= 0) {
        ioctl(ufd, UI_DEV_DESTROY);
        close(ufd);
    }
    close(srv);
    return 0;
}
