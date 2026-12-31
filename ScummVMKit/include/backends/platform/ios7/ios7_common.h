/* ScummVM - Graphic Adventure Engine
 *
 * ScummVM is the legal property of its developers, whose names
 * are too numerous to list here. Please refer to the COPYRIGHT
 * file distributed with this source distribution.
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 *
 */

#ifndef BACKENDS_PLATFORM_IOS7_IOS7_COMMON_H
#define BACKENDS_PLATFORM_IOS7_IOS7_COMMON_H

#include "graphics/surface.h"


enum InputEvent {
	kInputTouchBegan,
	kInputTouchMoved,
	kInputMouseLeftButtonDown,
	kInputMouseLeftButtonUp,
	kInputMouseRightButtonDown,
	kInputMouseRightButtonUp,
	kInputMouseDelta,
	kInputOrientationChanged,
	kInputKeyPressed,
	kInputApplicationSuspended,
	kInputApplicationResumed,
	kInputApplicationSaveState,
	kInputApplicationClearState,
	kInputApplicationRestoreState,
	kInputSwipe,
	kInputTap,
	kInputLongPress,
	kInputMainMenu,
	kInputJoystickAxisMotion,
	kInputJoystickButtonDown,
	kInputJoystickButtonUp,
	kInputScreenChanged,
	kInputTouchModeChanged,
	// Host embedding (Point & Tap): injected by the host app, never by UIKit.
	kInputHostQuit,        // -> Common::EVENT_QUIT, scummvm_main returns
	kInputHostScreenshot,  // -> iOS7_hostScreenshotHandler with the game screen as RGBA
	kInputHostKey,         // value1 = Common::KeyCode, value2 = ascii; key down, key up 50 ms later
	kInputHostRun,         // -> iOS7_hostRunHandler() on the engine thread (host-side job queue)
	kInputAudioRouteChanged // headphones came or went (or media services reset): the audio queue is rebuilt
};

enum ScreenOrientation {
	kScreenOrientationAuto,
	kScreenOrientationPortrait,
	kScreenOrientationFlippedPortrait,
	kScreenOrientationLandscape,
	kScreenOrientationFlippedLandscape
};

enum DirectionalInput {
	kDirectionalInputThumbstick,
	kDirectionalInputDpad,
};

enum TouchMode {
	kTouchModeDirect,
	kTouchModeTouchpad,
};

enum UIViewSwipeDirection {
	kUIViewSwipeUp = 1,
	kUIViewSwipeDown = 2,
	kUIViewSwipeLeft = 4,
	kUIViewSwipeRight = 8
};

enum UIViewTapDescription {
	kUIViewTapSingle = 1,
	kUIViewTapDouble = 2
};

enum UIViewLongPressDescription {
	UIViewLongPressStarted = 1,
	UIViewLongPressEnded = 2
};

struct InternalEvent {
	InternalEvent() : type(), value1(), value2() {}
	InternalEvent(InputEvent t, int v1, int v2) : type(t), value1(v1), value2(v2) {}

	InputEvent type;
	int value1, value2;
};

// On the ObjC side

extern int iOS7_argc;
extern char **iOS7_argv;

bool iOS7_fetchEvent(InternalEvent *event);
bool iOS7_isBigDevice();

void iOS7_buildSharedOSystemInstance();
void iOS7_main(int argc, char **argv);
Common::String iOS7_getDocumentsDir();
Common::String iOS7_getAppBundleDir();
TouchMode iOS7_getCurrentTouchMode();
void iOS7_setSafeAreaInsets(int l, int r, int t, int b);

// Host embedding (Point & Tap). When iOS7_hosted is true the backend does not
// own the UIApplication: the host supplies the iPhoneView (see
// +[iOS7AppDelegate setHostView:]), no on-screen buttons or gesture recognizers
// are installed, the launcher is never shown (kFeatureNoQuit is off), fatal
// errors are reported instead of abort()ed, and initBackend() may run once per
// game session.
extern bool iOS7_hosted;
typedef void (*iOS7HostErrorHandler)(const char *message);
typedef void (*iOS7HostScreenshotHandler)(const unsigned char *rgba, int width, int height);
typedef void (*iOS7HostRunHandler)();
extern iOS7HostErrorHandler iOS7_hostErrorHandler;
extern iOS7HostScreenshotHandler iOS7_hostScreenshotHandler;
extern iOS7HostRunHandler iOS7_hostRunHandler;
// Host: whether the game's picture is drawn (true, stock). False while the host shows no
// picture (PointyClicky casting to a TV: the phone is only the trackpad): the engine runs and
// its game surface takes every frame (lockScreen reads it), but nothing is drawn or presented.
// Set on the engine thread; the first frame after it is true again redraws the whole screen.
extern bool iOS7_hostDraws;
// Makes g_system->getSavefileManager() usable before the first game session
// (initBackend() has not run yet), so the host can list saves from its library.
void iOS7_hostEnsureSavefileManager();
// Host: make g_system the shared OSystem before any session, so the host can
// use the filesystem (game detection) before the first game has run.
void iOS7_hostEnsureSystem();

#endif
