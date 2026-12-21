#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <unistd.h>
#include <fcntl.h>
#include <signal.h>
#include <pthread.h>
#include <sys/socket.h>
#include <sys/ioctl.h>
#include <netinet/in.h>
#include <arpa/inet.h>
#include <linux/uinput.h>
#include <linux/input.h>

static int ufd = -1, tfd = -1, srv = -1;
static volatile int running = 1;
static int down_codes[32];
static int down_count = 0;

static pthread_mutex_t lock = PTHREAD_MUTEX_INITIALIZER;

static volatile int rapid_kbd_on = 0;
static int rapid_kbd_code = 0;
static int rapid_kbd_ms = 20;

static volatile int rapid_touch_on = 0;
static volatile int rapid_x = 0, rapid_y = 0, rapid_ms = 20;
static volatile int touch_pressed = 0;
static volatile long long touch_press_time = 0;

static void emit_fd(int fd, int type, int code, int val) {
    if (fd < 0) return;
    struct input_event ev;
    memset(&ev, 0, sizeof(ev));
    ev.type = type;
    ev.code = code;
    ev.value = val;
    write(fd, &ev, sizeof(ev));
}

static long long now_ms(void) {
    struct timespec ts;
    clock_gettime(CLOCK_MONOTONIC, &ts);
    return (long long)ts.tv_sec * 1000 + ts.tv_nsec / 1000000;
}

static void syn_fd(int fd) { emit_fd(fd, EV_SYN, SYN_REPORT, 0); }

static void kbd_down(int code) {
    pthread_mutex_lock(&lock);
    emit_fd(ufd, EV_KEY, code, 1);
    syn_fd(ufd);
    if (down_count < 32) down_codes[down_count++] = code;
    pthread_mutex_unlock(&lock);
}

static void kbd_up(int code) {
    pthread_mutex_lock(&lock);
    emit_fd(ufd, EV_KEY, code, 0);
    syn_fd(ufd);
    for (int i = 0; i < down_count; i++) {
        if (down_codes[i] == code) {
            down_codes[i] = down_codes[--down_count];
            break;
        }
    }
    pthread_mutex_unlock(&lock);
}

static void release_all_kbd(void) {
    pthread_mutex_lock(&lock);
    while (down_count > 0) {
        int c = down_codes[--down_count];
        emit_fd(ufd, EV_KEY, c, 0);
        syn_fd(ufd);
    }
    pthread_mutex_unlock(&lock);
}

static void touch_up_locked(void) {
    if (tfd >= 0 && touch_pressed) {
        emit_fd(tfd, EV_ABS, ABS_MT_SLOT, 0);
        emit_fd(tfd, EV_ABS, ABS_MT_TRACKING_ID, -1);
        emit_fd(tfd, EV_KEY, BTN_TOUCH, 0);
        syn_fd(tfd);
        touch_pressed = 0;
    }
}

static void touch_down_up_once(int x, int y) {
    pthread_mutex_lock(&lock);
    if (tfd >= 0) {
        emit_fd(tfd, EV_ABS, ABS_MT_SLOT, 0);
        emit_fd(tfd, EV_ABS, ABS_MT_TRACKING_ID, 1);
        emit_fd(tfd, EV_ABS, ABS_MT_POSITION_X, x);
        emit_fd(tfd, EV_ABS, ABS_MT_POSITION_Y, y);
        emit_fd(tfd, EV_KEY, BTN_TOUCH, 1);
        syn_fd(tfd);
        touch_pressed = 1;
        touch_press_time = now_ms();
        pthread_mutex_unlock(&lock);

        usleep(2000);

        pthread_mutex_lock(&lock);
        touch_up_locked();
        pthread_mutex_unlock(&lock);
    } else {
        pthread_mutex_unlock(&lock);
    }
}

static void force_touch_up(void) {
    pthread_mutex_lock(&lock);
    touch_up_locked();
    pthread_mutex_unlock(&lock);
}

static void on_sig(int sig) {
    (void)sig;
    running = 0;
    rapid_touch_on = 0;
    rapid_kbd_on = 0;
}

static int setup_kbd(void) {
    ufd = open("/dev/uinput", O_WRONLY | O_NONBLOCK);
    if (ufd < 0) return -1;

    ioctl(ufd, UI_SET_EVBIT, EV_KEY);
    ioctl(ufd, UI_SET_EVBIT, EV_SYN);
    for (int i = 1; i < 249; i++) ioctl(ufd, UI_SET_KEYBIT, i);

    struct uinput_user_dev u;
    memset(&u, 0, sizeof(u));
    snprintf(u.name, UINPUT_MAX_NAME_SIZE, "fastkeys_safe_vkbd");
    u.id.bustype = BUS_USB;
    u.id.vendor = 0x1234;
    u.id.product = 0x5678;
    write(ufd, &u, sizeof(u));
    ioctl(ufd, UI_DEV_CREATE);
    usleep(80000);
    return 0;
}

static int setup_touch(int maxX, int maxY) {
    tfd = open("/dev/uinput", O_WRONLY | O_NONBLOCK);
    if (tfd < 0) return -1;

    ioctl(tfd, UI_SET_EVBIT, EV_KEY);
    ioctl(tfd, UI_SET_EVBIT, EV_ABS);
    ioctl(tfd, UI_SET_EVBIT, EV_SYN);
    ioctl(tfd, UI_SET_KEYBIT, BTN_TOUCH);
    ioctl(tfd, UI_SET_ABSBIT, ABS_MT_SLOT);
    ioctl(tfd, UI_SET_ABSBIT, ABS_MT_TRACKING_ID);
    ioctl(tfd, UI_SET_ABSBIT, ABS_MT_POSITION_X);
    ioctl(tfd, UI_SET_ABSBIT, ABS_MT_POSITION_Y);

    struct uinput_user_dev u;
    memset(&u, 0, sizeof(u));
    snprintf(u.name, UINPUT_MAX_NAME_SIZE, "fastkeys_safe_touch");
    u.id.bustype = BUS_USB;
    u.id.vendor = 0x1234;
    u.id.product = 0x5679;

    u.absmin[ABS_MT_SLOT] = 0;
    u.absmax[ABS_MT_SLOT] = 9;
    u.absmin[ABS_MT_TRACKING_ID] = 0;
    u.absmax[ABS_MT_TRACKING_ID] = 65535;
    u.absmin[ABS_MT_POSITION_X] = 0;
    u.absmax[ABS_MT_POSITION_X] = maxX > 0 ? maxX - 1 : 1079;
    u.absmin[ABS_MT_POSITION_Y] = 0;
    u.absmax[ABS_MT_POSITION_Y] = maxY > 0 ? maxY - 1 : 2399;

    write(tfd, &u, sizeof(u));
    ioctl(tfd, UI_DEV_CREATE);
    usleep(80000);

    pthread_mutex_lock(&lock);
    emit_fd(tfd, EV_ABS, ABS_MT_SLOT, 0);
    emit_fd(tfd, EV_ABS, ABS_MT_TRACKING_ID, -1);
    emit_fd(tfd, EV_KEY, BTN_TOUCH, 0);
    syn_fd(tfd);
    touch_pressed = 0;
    pthread_mutex_unlock(&lock);
    return 0;
}

static void handle_line(char *line) {
    char *tok = strtok(line, " \r\n");
    if (!tok) return;

    if (!strcmp(tok, "EXIT")) {
        running = 0;
        rapid_touch_on = 0;
        rapid_kbd_on = 0;
        return;
    }

    if (!strcmp(tok, "STOP_TOUCH")) {
        rapid_touch_on = 0;
        force_touch_up();
        return;
    }

    if (!strcmp(tok, "START_TOUCH")) {
        char *ax = strtok(NULL, " \r\n");
        char *ay = strtok(NULL, " \r\n");
        char *am = strtok(NULL, " \r\n");
        if (!ax || !ay) return;
        rapid_x = atoi(ax);
        rapid_y = atoi(ay);
        rapid_ms = am ? atoi(am) : 20;
        if (rapid_ms < 5) rapid_ms = 5;
        rapid_touch_on = 1;
        return;
    }

    if (!strcmp(tok, "TAP_TOUCH")) {
        char *ax = strtok(NULL, " \r\n");
        char *ay = strtok(NULL, " \r\n");
        if (!ax || !ay) return;
        touch_down_up_once(atoi(ax), atoi(ay));
        return;
    }

    if (!strcmp(tok, "RAPID_STOP")) {
        rapid_kbd_on = 0;
        release_all_kbd();
        return;
    }

    if (!strcmp(tok, "RAPID_START")) {
        char *a = strtok(NULL, " \r\n");
        char *b = strtok(NULL, " \r\n");
        if (!a) return;
        rapid_kbd_code = atoi(a);
        rapid_kbd_ms = b ? atoi(b) : 20;
        if (rapid_kbd_ms < 5) rapid_kbd_ms = 5;
        rapid_kbd_on = 1;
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
    while ((tok = strtok(NULL, " \r\n")) && n < 16) codes[n++] = atoi(tok);
    if (n == 0) return;

    if (mode == 1) {
        kbd_down(codes[0]);
        usleep(8000);
        kbd_up(codes[0]);
    } else if (mode == 2) {
        kbd_down(codes[0]);
    } else if (mode == 3) {
        kbd_up(codes[0]);
    } else if (mode == 4) {
        for (int i = 0; i < n; i++) kbd_down(codes[i]);
        usleep(12000);
        for (int i = n - 1; i >= 0; i--) kbd_up(codes[i]);
    } else if (mode == 5) {
        for (int i = 0; i < n; i++) {
            kbd_down(codes[i]);
            usleep(12000);
            kbd_up(codes[i]);
            usleep(12000);
        }
    }
}

static void *touch_thread(void *arg) {
    (void)arg;
    while (running) {
        if (rapid_touch_on) {
            int x = rapid_x, y = rapid_y, ms = rapid_ms;
            touch_down_up_once(x, y);
            int rest = ms - 4;
            if (rest > 0) usleep(rest * 1000);
        } else {
            usleep(5000);
        }
    }
    return NULL;
}

static void *rapid_kbd_thread(void *arg) {
    (void)arg;
    while (running) {
        if (rapid_kbd_on && rapid_kbd_code > 0) {
            int c = rapid_kbd_code;
            int ms = rapid_kbd_ms;
            kbd_down(c);
            usleep(8000);
            kbd_up(c);
            int rest = ms - 8;
            if (rest > 1) usleep(rest * 1000);
        } else {
            usleep(5000);
        }
    }
    return NULL;
}

static void *watchdog_thread(void *arg) {
    (void)arg;
    while (running) {
        if (touch_pressed && (now_ms() - touch_press_time > 300)) {
            force_touch_up();
        }
        usleep(50000);
    }
    return NULL;
}

int main(int argc, char **argv) {
    int maxX = argc > 1 ? atoi(argv[1]) : 1080;
    int maxY = argc > 2 ? atoi(argv[2]) : 2400;

    signal(SIGTERM, on_sig);
    signal(SIGINT, on_sig);
    signal(SIGPIPE, SIG_IGN);

    if (setup_kbd() < 0) return 1;
    setup_touch(maxX, maxY);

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

    pthread_t th1, th2, th3;
    pthread_create(&th1, NULL, touch_thread, NULL);
    pthread_create(&th2, NULL, rapid_kbd_thread, NULL);
    pthread_create(&th3, NULL, watchdog_thread, NULL);

    while (running) {
        int cfd = accept(srv, NULL, NULL);
        if (cfd < 0) continue;
        FILE *f = fdopen(cfd, "r");
        if (!f) { close(cfd); continue; }
        char line[512];
        while (running && fgets(line, sizeof(line), f)) handle_line(line);
        fclose(f);
    }

    rapid_touch_on = 0;
    rapid_kbd_on = 0;
    pthread_join(th1, NULL);
    pthread_join(th2, NULL);
    pthread_join(th3, NULL);
    force_touch_up();
    release_all_kbd();

    if (tfd >= 0) { ioctl(tfd, UI_DEV_DESTROY); close(tfd); }
    if (ufd >= 0) { ioctl(ufd, UI_DEV_DESTROY); close(ufd); }
    close(srv);
    return 0;
}
