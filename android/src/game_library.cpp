#include <dlfcn.h>

#include "android_port.h"
#include "ssne/recomp_hooks.h"

const SSNEFuncEntry* g_ssne_funcs = nullptr;
size_t g_ssne_func_count = 0;
uint32_t g_ssne_entry = 0;
bool g_ssne_has_game_code = false;

namespace android_port {

bool load_game_library(const std::string& path, std::string& error) {
    void* library = dlopen(path.c_str(), RTLD_NOW | RTLD_LOCAL);
    if (!library) { const char* why = dlerror(); error = std::string("game file not loaded: ") + (why ? why : "?"); return false; }
    auto abi = static_cast<const char*>(dlsym(library, "ssne_game_abi"));
    auto funcs = static_cast<const SSNEFuncEntry*>(dlsym(library, "g_ssne_funcs"));
    auto count = static_cast<const size_t*>(dlsym(library, "g_ssne_func_count"));
    auto entry = static_cast<const uint32_t*>(dlsym(library, "g_ssne_entry"));
    if (!abi || !funcs || !count || !entry) { error = "this is not a game file"; return false; }
    if (std::string(abi) != SSNE_GAME_ABI) {
        error = std::string("game file ") + abi + " does not match this app (" SSNE_GAME_ABI ")";
        return false;
    }
    g_ssne_funcs = funcs;
    g_ssne_func_count = *count;
    g_ssne_entry = *entry;
    g_ssne_has_game_code = true;
    return true;
}

}  // namespace android_port
