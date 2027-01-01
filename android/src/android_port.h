// The Android side of the port: the game library, the touch controls and the app's requests.
#pragma once
#include <cstdint>
#include <string>

namespace android_port {

struct Touch {
    uint32_t buttons = 0;  // ssne::PadButton bits
    float lx = 0, ly = 0;  // movement stick, -1..1
    float dx = 0, dy = 0;  // view drag since the last call, in units of the screen height
    bool present = false;
};

enum Command { CMD_NONE, CMD_SAVE, CMD_LOAD, CMD_QUIT, CMD_PHOTO, CMD_PHOTO_END, CMD_COUNTER_ON, CMD_COUNTER_OFF };
enum PhotoState { PHOTO_OFF, PHOTO_SAVING, PHOTO_ON, PHOTO_LOADING, PHOTO_REFUSED };
// What a controller button does: PadMap.java's numbers.
enum PadAction { PAD_NOTHING, PAD_DO_A, PAD_DO_B, PAD_DO_X, PAD_DO_Y, PAD_DO_Z, PAD_DO_START, PAD_DO_L, PAD_DO_R,
                 PAD_DO_UP, PAD_DO_DOWN, PAD_DO_LEFT, PAD_DO_RIGHT, PAD_MENU, PAD_WEAPON1 };
constexpr int kPadButtons = 16;  // A B X Y L1 R1 L2 R2 L3 R3 Select Start, then the D-pad: up down left right

// Loads the game code (a library built by android/tools/make-game-library.py) and fills g_ssne_funcs.
bool load_game_library(const std::string& path, std::string& error);
// Everything the engine prints goes to this file; a crash is described at its end.
void start_journal(const std::string& path);
Touch take_touch();
Command take_command();
bool app_paused();
int pad_map(int button);
bool take_pad_change();
PhotoState photo_state();
void set_photo_state(PhotoState state);
void photo_hold(float& rise, float& zoom);  // the touch buttons held in photo mode, -1..1

}  // namespace android_port
