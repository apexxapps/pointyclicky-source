/* ScummVM - Graphic Adventure Engine
 *
 * ScummVM is the legal property of its developers, whose names
 * are too numerous to list here. Please refer to the COPYRIGHT
 * file distributed with this source distribution.
 *
 * This program is free software; you can redistribute it and/or
 * modify it under the terms of the GNU General Public License
 * as published by the Free Software Foundation; either version 2
 * of the License, or (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program; if not, write to the Free Software
 * Foundation, Inc., 51 Franklin Street, Fifth Floor, Boston, MA 02110-1301, USA.
 *
 */

/*
 * Grim Mouse: point-and-click controls for Grim Fandango.
 * Originally by Tobias Pfaff for ResidualVM (2014, GPL-2.0-or-later,
 * https://github.com/tobiaspfaff/grim_mouse). Ported to ScummVM 2026.4.0 for
 * PointyClicky (2026): the in-engine hotspot editor and the Android gestures
 * are left out, and the screen projection no longer depends on the renderer.
 * Active only with the config key grim_mouse=true (see GrimEngine::isGrimMouse).
 */

#ifndef GRIM_HOTSPOTMAN_H
#define GRIM_HOTSPOTMAN_H

#include "common/rect.h"
#include "common/array.h"
#include "common/list.h"
#include "common/hashmap.h"
#include "common/hash-str.h"
#include "common/events.h"
#include "math/vector3d.h"

#include "engines/grim/color.h"

namespace Grim {

class Actor;
class Bitmap;
class SaveGame;

struct HotPolygon {
	Common::Array<Common::Point> _pnts;

	void draw(const Color &col);
	bool contains(const Common::Point &pos) const;
	void move(const Common::Point &center);
	Common::Point center() const;
	void fixBorders();
};

struct HotObject {
	Common::String _id, _desc;
	Math::Vector3d _pos;
	Common::Rect _rect;
	bool _active;
	// PointyClicky Edition: Manny's head has turned to it (the game's own
	// hot_object), so the cursor confirms it. For good in a playthrough.
	bool _noticed = false;
	// PointyClicky Edition: the character it stands for (an Actor id, 0 if
	// none): found where that character is drawn (LinkHotspotActor).
	int _actor = 0;
	// PointyClicky Edition: live wherever that actor is drawn, whatever the
	// game's touchable flag says (the forklift: de.forklift_actor.monitor_objects
	// flips it and the lever's by which is nearer Manny, for the keyboard's
	// hot object, without telling the pointer). Set by LinkHotspotActor's third argument.
	bool _alwaysLive = false;
};

struct MouseHotspot {
	Common::String _id, _desc;
	HotPolygon _region;
	int _setup;
	int _type;
	int _objId;
	Common::Array<Math::Vector3d> _path;
};

struct InventoryItem {
	Common::String _id;
	Bitmap *_bmp;
};

class HotspotMan {
public:
	HotspotMan();
	~HotspotMan();

	enum ControlMode { Normal = 0, Dialog = 1, Special = 2, Linear = 3, Inventory = 4, NoWalk = 5, Options = 6, Passive = 10 };

	int addHotspot(const Common::String &name, const Math::Vector3d &pos, const Common::String &scene);
	void disableAll();
	HotObject *getObject(int idx) { return idx >= 0 && idx < (int)_hotobject.size() ? &_hotobject[idx] : nullptr; }

	// how far in front of the camera p is (negative: behind it)
	static float cameraDepth(const Math::Vector3d &p);

	void initialize();
	void event(const Common::Point &cursor, const Common::Event &ev, bool doubleClick);
	void hover(const Common::Point &cursor);
	void updatePerspective();
	void drawActive();
	bool restoreState(SaveGame *savedState);
	void saveState(SaveGame *savedState);
	void switchMode(int ctrlMode) { _ctrlMode = ctrlMode; }
	void setupDialog(int x0, int y0, int w, int h, int rows, int cols) { _x0 = x0; _y0 = y0; _w = w; _h = h; _cols = cols; _rows = rows; }
	void notifyWalk(int id) {}
	void update();
	void resetInventory();
	void addInventory(const Common::String &id, const Common::String &pic);
	void updateHotspot(const Common::String &id, const Math::Vector3d &pos, int vis);
	int getCtrlMode() const { return _ctrlMode; }
	bool isDialog() const { return _cutScene > 0 || _ctrlMode == Dialog || _ctrlMode == Passive; }
	void setAxis(const Math::Vector3d &a, float offset) { _axis = a; _offset = offset; }
	void cutSceneMode(int mode);
	void flashHotspots();
	void renameHotspot(int id, const Common::String &name);
	void setOptionMode(const Common::String &name) { _curOption = name; }
	const Common::String &getOptionMode() const { return _curOption; }
	Common::Point mannyPos2D(float zOffset);
	/**
	 * PointyClicky Edition: is a tap at p on Manny (the coat)? Manny as drawn
	 * this frame (his costume's box on screen) when the engine has it, else his
	 * feet to the top of his head, a quarter of that either side. An object
	 * outlined under the pointer nearer the camera than Manny wins (he stands
	 * behind a desk), and so does one outside Manny as drawn.
	 */
	bool tapOnManny(const Common::Point &p);
	Common::String mannyDrawn();

	/**
	 * PointyClicky Edition, the vehicles (docs/moments.md, lines 1-5): while
	 * the game's own handler for the Bone Wagon, the forklift, the tunnel ride
	 * or the crane is installed, a tap is where to go. The engine holds the
	 * original's own arrow keys until the vehicle gets there, gives up when
	 * it's blocked, and lets go; a new tap re-targets. The ship's engine keeps
	 * its levers (a tap, a key). Nothing moves a vehicle but the game's own
	 * key handler.
	 */
	bool driveEvent(const Common::Event &ev, const Common::Point &cursor);
	void driveUpdate();

	/**
	 * PointyClicky Edition, the other moments the game takes the controls
	 * (docs/moments.md, lines 6-24): while one of the game's own handlers is
	 * installed (the wheelbarrow, the crawls, the climbs, the machines, the
	 * one-key scenes, the hand-over, the elevator's floors), a tap is turned
	 * into the 1998 keys for it: pressed, held until Manny gets where the tap
	 * was, or held for as long as the finger is (the extinguisher). Button-up
	 * events come here too.
	 */
	bool momentEvent(const Common::Event &ev, const Common::Point &cursor);
	void momentUpdate();

	/** The name of the hotspot under the cursor ("" if none): for the host's label. */
	const Common::String &getHoverName() const { return _hoverName; }

	/**
	 * Grim's camera, independent of the renderer (OpenGL, OpenGL ES, TinyGL):
	 * the current set's setup projected exactly as GfxOpenGLS does it, in
	 * 640x480 game pixels.
	 */
	static bool worldToScreen(const Math::Vector3d &pos, int &x, int &y);
	static bool raycast(int x, int y, Math::Vector3d &r0, Math::Vector3d &r1);

protected:
	int inBox(const Common::Point &p);
	void freeClick(const Common::Point &cursor, int button, bool doubleClick, bool climbing);
	void loadFlashBitmaps();
	void refreshOutlines();
	Actor *liveActor(int oid);
	bool actorAway(int oid, const HotPolygon &region);
	bool outlineYields(int oid, const Common::Point &p, int setup);
	int actorAt(const Common::Point &p, float &depth);
	int outlineObjectAt(const Common::Point &p, int setup);
	void restoreCursor();
	Common::String activeSet();
	Common::Array<MouseHotspot> &hotspotsOf(const Common::String &set);

	// the vehicles (driveEvent)
	enum { kDriveUp, kDriveDown, kDriveLeft, kDriveRight, kDriveKeys, kNoKey = -1 };
	enum { kNoVehicle, kWagon, kForklift, kTunnel, kCrane, kEngine };
	int vehicleKind();
	Actor *vehicle(int kind);
	bool groundPoint(const Common::Point &cursor, float z, float nearExit, Math::Vector3d &out, bool &exit);
	void driveKey(int key, bool down);
	void driveStop(const char *why, bool release = true);
	bool tunnelTap(Actor *v, const Common::Point &cursor);
	bool craneTap(Actor *v, const Common::Point &cursor);
	bool engineTap(const Common::Point &cursor);
	int craneMoving();
	void tunnelUpdate(Actor *v);
	void craneUpdate();
	bool _driving;
	int _driveKind;
	bool _driveReverse;
	bool _driveExit;      // the tap was on a way out: drive on until the game takes the scene away
	bool _driveTurnOnly;  // already as near the tap as it can get: only turn to face it
	Math::Vector3d _driveTarget;
	Common::List<Math::Vector3d> _drivePath;   // the game's own route, next waypoint last
	Common::String _driveSet;
	uint32 _driveStart, _driveCheckTime, _drivePressTime;
	Math::Vector3d _driveCheckPos;
	float _driveCheckYaw;
	bool _driveHeld[kDriveKeys];
	int _cranePoint, _craneLast;   // the crane: the track point it's going to, the last it passed

	// the moments (momentEvent)
	enum { kMNone, kMWheelbarrow, kMCrawl, kMChain, kMComputer, kMRoulette, kMPrinter, kMVault, kMAxe,
	       kMExtinguisher, kMSpraying, kMRope, kMMeadow, kMAnyKey, kMHandOver, kMElevator, kMLadder };
	int momentKind();
	void momentHold(Common::KeyCode code, bool down);
	void momentStop(const char *why);
	bool momentLine(int kind, const Common::Point &cursor, int *offLine = nullptr, const float *fixedS = nullptr);
	bool hoseAt(const Common::Point &cursor, float &s);
	void lineUpdate();
	void axeUpdate();
	void queueUpdate();
	int _momKind;                 // the moment a held key or a queue belongs to (kMNone: nothing going on)
	Common::KeyCode _momHeld[4];  // keys the moment holds down now
	int _momNumHeld;
	uint32 _momStart, _momCheckTime, _momLastPress;
	// along a line (the wheelbarrow, the crawls, the climbs): Manny's place along
	// _momAxis (from _momOrigin) is taken to _momTarget by holding _momFwd or _momBack
	Math::Vector3d _momAxis, _momOrigin;
	float _momTarget, _momCheckS, _momArrive;
	float _momYaw;      // the wheelbarrow: Manny's heading when the move began (the rails' way)
	bool _letGo;        // ... a let-go asked for, waiting for the push or pull to end
	uint32 _letGoTime;
	Common::KeyCode _momFwd, _momBack;
	// the broadaxe: back to this point
	Math::Vector3d _momPoint;
	int _momSetup;    // the broadaxe: the camera when the tap was made (-1: no edge tap)
	// a queue (the computer, the printer, the elevator): the goal, then what to do there
	int _momGoal, _momThen;
	// a key held for as long as the finger is (the extinguisher, the vault's wheel)
	Common::KeyCode _fingerKey;
	bool _fingerDown, _fingerRelease;
	uint32 _fingerTime;
	Common::Event _fingerEvent;   // a press held back to see whether it's a tap (the extinguisher)
	bool _fingerPending, _replaying;

	int _cutScene;

	// dialog support
	int _ctrlMode, _rows, _cols;
	int _x0, _y0, _w, _h;

	// inventory
	Common::HashMap<Common::String, Bitmap *> _icons;
	Common::Array<InventoryItem> _inventory;

	// linear mode
	Math::Vector3d _axis;
	float _offset;

	bool _initialized;
	typedef Common::HashMap<Common::String, Common::Array<MouseHotspot> > HotDict;
	HotDict _hotspots;
	Common::String _curScene, _curOption;
	Common::Array<HotObject> _hotobject;
	Common::Point _lastCursor;
	Common::String _hoverName;

	// hotspot display
	bool _flashHS;
	uint32 _flashStart;
	Bitmap *_flashBitmaps[8];

	// active hotspot
	MouseHotspot *_activeHS;

	// grim_mouse_debug: outline the hotspots; grim_mouse_names: label the one under the pointer
	bool _showDebug, _showNames;
};

} // end of namespace Grim

#endif
