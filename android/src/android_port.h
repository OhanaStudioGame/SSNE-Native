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

enum Command { CMD_NONE, CMD_SAVE, CMD_LOAD, CMD_QUIT };

// Loads the game code (a library built by android/tools/make-game-library.py) and fills g_ssne_funcs.
bool load_game_library(const std::string& path, std::string& error);
// Everything the engine prints goes to this file; a crash is described at its end.
void start_journal(const std::string& path);
Touch take_touch();
Command take_command();
bool app_paused();

}  // namespace android_port
