#include "android_port.h"

#include <android/log.h>
#include <dlfcn.h>
#include <fcntl.h>
#include <jni.h>
#include <pthread.h>
#include <signal.h>
#include <sys/prctl.h>
#include <sys/stat.h>
#include <sys/system_properties.h>
#include <ucontext.h>
#include <unistd.h>

#include <atomic>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <mutex>

#include "gc/disc.h"
#include "ssne/input.h"
#include "ssne/runtime.h"

namespace android_port {
namespace {

std::mutex g_touch_mutex;
Touch g_touch;
std::atomic<int> g_command{CMD_NONE};
std::atomic<bool> g_paused{false};
std::atomic<int> g_pad[kPadButtons] = {PAD_DO_L, PAD_DO_B, PAD_DO_A, PAD_DO_Z, PAD_DO_Y, PAD_DO_X, PAD_NOTHING, PAD_DO_R, PAD_NOTHING, PAD_NOTHING,
                                       PAD_MENU, PAD_DO_START, PAD_DO_UP, PAD_DO_DOWN, PAD_DO_LEFT, PAD_DO_RIGHT};
std::atomic<bool> g_pad_changed{false};
std::atomic<int> g_photo{PHOTO_OFF};
std::atomic<float> g_rise{0}, g_zoom{0};

// ---------------------------------------------------------------- crash report

int g_journal = -1;
struct sigaction g_previous[NSIG];
alignas(16) char g_signal_stack[65536];

void put(const char* text) { if (g_journal >= 0) (void)!write(g_journal, text, strlen(text)); }

void describe(const char* label, uintptr_t address) {
    char line[512];
    Dl_info info{};
    if (address && dladdr(reinterpret_cast<void*>(address), &info) && info.dli_fname) {
        const char* file = strrchr(info.dli_fname, '/');
        const uintptr_t base = reinterpret_cast<uintptr_t>(info.dli_fbase);
        snprintf(line, sizeof(line), "%s %016lx  %s+0x%lx  %s\n", label, (unsigned long)address, file ? file + 1 : info.dli_fname,
                 (unsigned long)(address - base), info.dli_sname ? info.dli_sname : "");
    } else {
        snprintf(line, sizeof(line), "%s %016lx\n", label, (unsigned long)address);
    }
    put(line);
}

bool readable(uintptr_t address) {
    static int pipes[2] = {-1, -1};
    if (pipes[0] < 0 && pipe2(pipes, O_CLOEXEC | O_NONBLOCK) != 0) return false;
    char sink[16];
    if (write(pipes[1], reinterpret_cast<void*>(address), 16) != 16) return false;
    return read(pipes[0], sink, 16) == 16;
}

void on_crash(int number, siginfo_t* info, void* context) {
    static std::atomic<bool> once{false};
    if (!once.exchange(true)) {
        char line[256], name[32] = {};
        prctl(PR_GET_NAME, name);
        snprintf(line, sizeof(line), "\n==== CRASH: signal %d code %d address %016lx thread %s\n", number, info->si_code,
                 (unsigned long)info->si_addr, name);
        put(line);
#if defined(__aarch64__)
        const mcontext_t& machine = static_cast<ucontext_t*>(context)->uc_mcontext;
        describe("pc", machine.pc);
        describe("lr", machine.regs[30]);
        uintptr_t frame = machine.regs[29];
        for (int i = 0; i < 40 && frame && !(frame & 7) && readable(frame); i++) {
            const uintptr_t* link = reinterpret_cast<uintptr_t*>(frame);
            describe("  ", link[1]);
            if (link[0] <= frame) break;
            frame = link[0];
        }
#endif
        put("==== END\n");
        fsync(g_journal);
    }
    sigaction(number, &g_previous[number], nullptr);
    if (info->si_code <= 0) raise(number);
}

void watch_crashes() {
    stack_t stack{};
    stack.ss_sp = g_signal_stack;
    stack.ss_size = sizeof(g_signal_stack);
    sigaltstack(&stack, nullptr);
    struct sigaction action{};
    action.sa_sigaction = on_crash;
    action.sa_flags = SA_SIGINFO | SA_ONSTACK;
    sigemptyset(&action.sa_mask);
    for (int number : {SIGSEGV, SIGBUS, SIGILL, SIGFPE, SIGABRT, SIGTRAP}) sigaction(number, &action, &g_previous[number]);
}

std::string property(const char* name) {
    char value[PROP_VALUE_MAX] = {};
    __system_property_get(name, value);
    return value;
}

std::string text_of(JNIEnv* env, jstring value) {
    const char* chars = value ? env->GetStringUTFChars(value, nullptr) : nullptr;
    std::string text = chars ? chars : "";
    if (chars) env->ReleaseStringUTFChars(value, chars);
    return text;
}

}  // namespace

void start_journal(const std::string& path) {
    std::rename(path.c_str(), (path + ".old").c_str());
    g_journal = open(path.c_str(), O_WRONLY | O_CREAT | O_TRUNC | O_APPEND | O_CLOEXEC, 0644);
    if (g_journal < 0) return;
    fflush(stdout);
    fflush(stderr);
    dup2(g_journal, STDOUT_FILENO);
    dup2(g_journal, STDERR_FILENO);
    setvbuf(stdout, nullptr, _IOLBF, 4096);
    printf("[app] %s, Android %s (SDK %s), %s, build %s\n", property("ro.product.model").c_str(),
           property("ro.build.version.release").c_str(), property("ro.build.version.sdk").c_str(),
           property("ro.soc.model").c_str(), OHANA_BUILD);
    watch_crashes();
}

Touch take_touch() {
    std::lock_guard<std::mutex> lock(g_touch_mutex);
    Touch now = g_touch;
    g_touch.dx = g_touch.dy = 0;
    return now;
}

Command take_command() { return Command(g_command.exchange(CMD_NONE)); }
bool app_paused() { return g_paused.load(); }
int pad_map(int button) { return g_pad[button].load(); }
bool take_pad_change() { return g_pad_changed.exchange(false); }
PhotoState photo_state() { return PhotoState(g_photo.load()); }
void set_photo_state(PhotoState state) { g_photo = state; }
void photo_hold(float& rise, float& zoom) { rise = g_rise.load(); zoom = g_zoom.load(); }

}  // namespace android_port

using namespace android_port;

extern "C" {

JNIEXPORT void JNICALL Java_fr_ohana_sam_GameActivity_nativeTouch(JNIEnv*, jclass, jboolean present, jint buttons, jfloat x, jfloat y) {
    std::lock_guard<std::mutex> lock(g_touch_mutex);
    g_touch.present = present;
    g_touch.buttons = uint32_t(buttons);
    g_touch.lx = x;
    g_touch.ly = y;
}

JNIEXPORT void JNICALL Java_fr_ohana_sam_GameActivity_nativeLook(JNIEnv*, jclass, jfloat dx, jfloat dy) {
    std::lock_guard<std::mutex> lock(g_touch_mutex);
    g_touch.dx += dx;
    g_touch.dy += dy;
}

JNIEXPORT void JNICALL Java_fr_ohana_sam_GameActivity_nativeAim(JNIEnv*, jclass, jfloat yaw, jfloat pitch) {
    if (ssne::mouse_aim_active()) ssne::mouse_aim_add(yaw, pitch);
}

JNIEXPORT jboolean JNICALL Java_fr_ohana_sam_GameActivity_nativeMotor(JNIEnv*, jclass) {
    return !ssne::paused() && ssne::pad_motor(0) == 1;
}

JNIEXPORT void JNICALL Java_fr_ohana_sam_GameActivity_nativeCommand(JNIEnv*, jclass, jint command) {
    if (command == CMD_PHOTO) g_photo = PHOTO_OFF;
    g_command = command;
}

JNIEXPORT void JNICALL Java_fr_ohana_sam_GameActivity_nativePad(JNIEnv* env, jclass, jintArray actions) {
    jint values[kPadButtons] = {};
    if (env->GetArrayLength(actions) != kPadButtons) return;
    env->GetIntArrayRegion(actions, 0, kPadButtons, values);
    for (int i = 0; i < kPadButtons; i++) g_pad[i] = values[i];
    g_pad_changed = true;
}

JNIEXPORT jint JNICALL Java_fr_ohana_sam_PhotoMode_nativeState(JNIEnv*, jclass) { return g_photo.load(); }

JNIEXPORT void JNICALL Java_fr_ohana_sam_PhotoMode_nativeHold(JNIEnv*, jclass, jfloat rise, jfloat zoom) {
    g_rise = rise;
    g_zoom = zoom;
}

JNIEXPORT void JNICALL Java_fr_ohana_sam_Cheats_nativeSet(JNIEnv*, jclass, jint flags, jfloat jump, jfloat damage, jfloat speed) {
    ssne::Cheats cheats;
    cheats.invulnerable = flags & 1;
    cheats.infinite_ammo = flags & 2;
    cheats.all_weapons = flags & 4;
    cheats.unlock_all = flags & 8;
    cheats.any_level = flags & 16;
    cheats.fly = flags & 32;
    cheats.speed = speed;
    cheats.jump = jump;
    cheats.damage = damage;
    ssne::set_cheats(cheats);
    printf("[app] cheats %d, jump %.1f, damage %.1f, speed %.2f\n", flags, jump, damage, speed);
}

JNIEXPORT void JNICALL Java_fr_ohana_sam_GameActivity_nativePaused(JNIEnv*, jclass, jboolean paused) {
    g_paused = paused;
    if (paused) ssne::set_paused(true);
}

JNIEXPORT jstring JNICALL Java_fr_ohana_sam_Disc_nativeInstall(JNIEnv* env, jclass type, jint descriptor, jstring folder) {
    std::string error;
    auto disc = gc::Disc::open("fd:" + std::to_string(descriptor), error);
    if (!disc) return env->NewStringUTF(("disc " + error).c_str());
    if (disc->header().game_id != "G3BP9G") return env->NewStringUTF(("id " + disc->header().game_id).c_str());
    jmethodID report = env->GetStaticMethodID(type, "progress", "(JJ)Z");
    int last = -1;
    const bool done = disc->extract(text_of(env, folder), error, [&](uint64_t now, uint64_t total) {
        const int share = total ? int(now * 200 / total) : 0;
        if (share == last) return true;
        last = share;
        return env->CallStaticBooleanMethod(type, report, jlong(now), jlong(total)) == JNI_TRUE;
    });
    return env->NewStringUTF(done ? "" : ("copy " + error).c_str());
}

JNIEXPORT jstring JNICALL Java_fr_ohana_sam_Disc_nativeAbi(JNIEnv* env, jclass) { return env->NewStringUTF(SSNE_GAME_ABI); }

}
