cmake_minimum_required(VERSION 3.22)
project(OhanaSam LANGUAGES C CXX)
get_filename_component(ROOT ${CMAKE_CURRENT_SOURCE_DIR}/.. ABSOLUTE)
set(CMAKE_CXX_STANDARD 20)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(OHANA_BUILD "0" CACHE STRING "Build number, written in the journal")

# Game files only work with the engine headers they were compiled against.
execute_process(COMMAND cat ${ROOT}/runtime/include/ssne/ppc_context.h ${ROOT}/runtime/include/ssne/recomp_hooks.h
                COMMAND sha256sum OUTPUT_VARIABLE ABI_HASH)
string(SUBSTRING "${ABI_HASH}" 0 16 ABI_HASH)
set_property(DIRECTORY APPEND PROPERTY CMAKE_CONFIGURE_DEPENDS
  ${ROOT}/runtime/include/ssne/ppc_context.h ${ROOT}/runtime/include/ssne/recomp_hooks.h)

include(FetchContent)
set(SDL_SHARED OFF CACHE BOOL "" FORCE)
set(SDL_STATIC ON CACHE BOOL "" FORCE)
set(SDL_TEST OFF CACHE BOOL "" FORCE)
FetchContent_Declare(SDL2 GIT_REPOSITORY https://github.com/libsdl-org/SDL.git GIT_TAG release-2.32.10 GIT_SHALLOW TRUE)
FetchContent_Declare(imgui GIT_REPOSITORY https://github.com/ocornut/imgui.git GIT_TAG v1.91.5 GIT_SHALLOW TRUE)
FetchContent_MakeAvailable(SDL2 imgui)

file(GLOB GC_SOURCES ${ROOT}/libgc/src/*.cpp)
file(GLOB RUNTIME_SOURCES ${ROOT}/runtime/src/*.cpp ${ROOT}/runtime/src/gx/*.cpp)
add_library(main SHARED
  src/android_port.cpp src/game_library.cpp
  ${GC_SOURCES} ${RUNTIME_SOURCES}
  ${ROOT}/port/src/main.cpp ${ROOT}/port/src/settings.cpp ${ROOT}/port/src/settings_menu.cpp ${ROOT}/port/src/png_write.cpp
  ${imgui_SOURCE_DIR}/imgui.cpp ${imgui_SOURCE_DIR}/imgui_draw.cpp ${imgui_SOURCE_DIR}/imgui_tables.cpp
  ${imgui_SOURCE_DIR}/imgui_widgets.cpp ${imgui_SOURCE_DIR}/backends/imgui_impl_sdl2.cpp
  ${imgui_SOURCE_DIR}/backends/imgui_impl_opengl3.cpp ${SDL2_SOURCE_DIR}/src/main/android/SDL_android_main.c)
target_include_directories(main PRIVATE src ${ROOT}/libgc/include ${ROOT}/runtime/include ${ROOT}/runtime/src
  ${ROOT}/port/src ${imgui_SOURCE_DIR} ${imgui_SOURCE_DIR}/backends)
target_compile_definitions(main PRIVATE SSNE_GAME_LIBRARY SSNE_GAME_ABI="G3BP9G-${ABI_HASH}" OHANA_BUILD="${OHANA_BUILD}"
  IMGUI_IMPL_OPENGL_ES3)
# The arithmetic has to match the PC build's: no fused multiply-adds, signed plain chars.
target_compile_options(main PRIVATE -O2 -mcpu=cortex-a76 -fsigned-char -ffp-contract=off -fno-omit-frame-pointer
  -Wall -Wno-unused-label -Wno-unused-variable -Wno-unused-function)
target_link_options(main PRIVATE -Wl,-z,max-page-size=16384 -Wl,--no-undefined)
target_link_libraries(main PRIVATE SDL2::SDL2-static GLESv3 EGL android log)
