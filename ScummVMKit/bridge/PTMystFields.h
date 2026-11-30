// PTMystFields.h — Myst's state, numbered: the one table of it (ScummVM's mohawk engine).
//
// What a walkthrough step names as Myst's evidence, and what reads it: `v<n>` is a field of
// MystGameState (arrays one number per element), `b<n>` a page put into a book (b1-b6 the blue
// pages, bit n-1 of bluePagesInBook; b7-b12 the red, bit n-7 of redPagesInBook; b13 / b14 bit 6,
// the blue / red book's last page), an item is the page in hand (HeldPage 1-13), named here.
// Three readers share it: the app's (PTMystProbe.cpp), the walkthrough rig's
// (walkthroughs/rig/src/pt_rig_myst.cpp; rig/build.sh copies this file beside it) and the
// walkthrough engine's (walkthroughs/engine/myst.py reads the PT_MYST_FIELD and PT_MYST_PAGE
// lines: keep one per line). Include after mohawk/myst_state.h. Engine thread only.

#pragma once

struct PTMystField { int n; const char *name; int size; void *(*at)(Mohawk::MystGameState *); };

#define PT_MYST_FIELD(n, path) { n, #path, (int)sizeof(((Mohawk::MystGameState *)nullptr)->path), \
	[](Mohawk::MystGameState *s) -> void * { return (void *)&s->path; } }
static const PTMystField PT_MYST_FIELDS[] = {
	PT_MYST_FIELD(0, _globals.u0),
	PT_MYST_FIELD(1, _globals.currentAge),
	PT_MYST_FIELD(2, _globals.heldPage),
	PT_MYST_FIELD(3, _globals.u1),
	PT_MYST_FIELD(4, _globals.transitions),
	PT_MYST_FIELD(5, _globals.zipMode),
	PT_MYST_FIELD(6, _globals.redPagesInBook),
	PT_MYST_FIELD(7, _globals.bluePagesInBook),
	PT_MYST_FIELD(8, _globals.ending),
	PT_MYST_FIELD(100, _myst.cabinMarkerSwitch),
	PT_MYST_FIELD(101, _myst.clockTowerMarkerSwitch),
	PT_MYST_FIELD(102, _myst.dockMarkerSwitch),
	PT_MYST_FIELD(103, _myst.poolMarkerSwitch),
	PT_MYST_FIELD(104, _myst.gearsMarkerSwitch),
	PT_MYST_FIELD(105, _myst.generatorMarkerSwitch),
	PT_MYST_FIELD(106, _myst.observatoryMarkerSwitch),
	PT_MYST_FIELD(107, _myst.rocketshipMarkerSwitch),
	PT_MYST_FIELD(108, _myst.greenBookOpenedBefore),
	PT_MYST_FIELD(109, _myst.shipFloating),
	PT_MYST_FIELD(110, _myst.cabinValvePosition),
	PT_MYST_FIELD(111, _myst.clockTowerHourPosition),
	PT_MYST_FIELD(112, _myst.clockTowerMinutePosition),
	PT_MYST_FIELD(113, _myst.gearsOpen),
	PT_MYST_FIELD(114, _myst.clockTowerBridgeOpen),
	PT_MYST_FIELD(115, _myst.generatorBreakers),
	PT_MYST_FIELD(116, _myst.generatorButtons),
	PT_MYST_FIELD(117, _myst.generatorVoltage),
	PT_MYST_FIELD(118, _myst.libraryBookcaseDoor),
	PT_MYST_FIELD(119, _myst.imagerSelection),
	PT_MYST_FIELD(120, _myst.imagerActive),
	PT_MYST_FIELD(121, _myst.imagerWaterErased),
	PT_MYST_FIELD(122, _myst.imagerMountainErased),
	PT_MYST_FIELD(123, _myst.imagerAtrusErased),
	PT_MYST_FIELD(124, _myst.imagerMarkerErased),
	PT_MYST_FIELD(125, _myst.towerRotationAngle),
	PT_MYST_FIELD(126, _myst.courtyardImageBoxes),
	PT_MYST_FIELD(127, _myst.cabinPilotLightLit),
	PT_MYST_FIELD(128, _myst.observatoryDaySetting),
	PT_MYST_FIELD(129, _myst.observatoryLights),
	PT_MYST_FIELD(130, _myst.observatoryMonthSetting),
	PT_MYST_FIELD(131, _myst.observatoryTimeSetting),
	PT_MYST_FIELD(132, _myst.observatoryYearSetting),
	PT_MYST_FIELD(133, _myst.observatoryDayTarget),
	PT_MYST_FIELD(134, _myst.observatoryMonthTarget),
	PT_MYST_FIELD(135, _myst.observatoryTimeTarget),
	PT_MYST_FIELD(136, _myst.observatoryYearTarget),
	PT_MYST_FIELD(137, _myst.cabinSafeCombination),
	PT_MYST_FIELD(138, _myst.treePosition),
	PT_MYST_FIELD(139, _myst.treeLastMoveTime),
	PT_MYST_FIELD(140, _myst.rocketSliderPosition[0]),
	PT_MYST_FIELD(141, _myst.rocketSliderPosition[1]),
	PT_MYST_FIELD(142, _myst.rocketSliderPosition[2]),
	PT_MYST_FIELD(143, _myst.rocketSliderPosition[3]),
	PT_MYST_FIELD(144, _myst.rocketSliderPosition[4]),
	PT_MYST_FIELD(145, _myst.observatoryDaySlider),
	PT_MYST_FIELD(146, _myst.observatoryMonthSlider),
	PT_MYST_FIELD(147, _myst.observatoryYearSlider),
	PT_MYST_FIELD(148, _myst.observatoryTimeSlider),
	PT_MYST_FIELD(200, _channelwood.waterPumpBridgeState),
	PT_MYST_FIELD(201, _channelwood.elevatorState),
	PT_MYST_FIELD(202, _channelwood.stairsLowerDoorState),
	PT_MYST_FIELD(203, _channelwood.pipeState),
	PT_MYST_FIELD(204, _channelwood.waterValveStates),
	PT_MYST_FIELD(205, _channelwood.holoprojectorSelection),
	PT_MYST_FIELD(206, _channelwood.stairsUpperDoorState),
	PT_MYST_FIELD(300, _mechanical.achenarCrateOpened),
	PT_MYST_FIELD(301, _mechanical.achenarPanelState),
	PT_MYST_FIELD(302, _mechanical.sirrusPanelState),
	PT_MYST_FIELD(303, _mechanical.staircaseState),
	PT_MYST_FIELD(304, _mechanical.elevatorRotation),
	PT_MYST_FIELD(305, _mechanical.codeShape[0]),
	PT_MYST_FIELD(306, _mechanical.codeShape[1]),
	PT_MYST_FIELD(307, _mechanical.codeShape[2]),
	PT_MYST_FIELD(308, _mechanical.codeShape[3]),
	PT_MYST_FIELD(400, _selenitic.emitterEnabledWater),
	PT_MYST_FIELD(401, _selenitic.emitterEnabledVolcano),
	PT_MYST_FIELD(402, _selenitic.emitterEnabledClock),
	PT_MYST_FIELD(403, _selenitic.emitterEnabledCrystal),
	PT_MYST_FIELD(404, _selenitic.emitterEnabledWind),
	PT_MYST_FIELD(405, _selenitic.soundReceiverOpened),
	PT_MYST_FIELD(406, _selenitic.tunnelLightsSwitchedOn),
	PT_MYST_FIELD(407, _selenitic.soundReceiverCurrentSource),
	PT_MYST_FIELD(408, _selenitic.soundReceiverPositions[0]),
	PT_MYST_FIELD(409, _selenitic.soundReceiverPositions[1]),
	PT_MYST_FIELD(410, _selenitic.soundReceiverPositions[2]),
	PT_MYST_FIELD(411, _selenitic.soundReceiverPositions[3]),
	PT_MYST_FIELD(412, _selenitic.soundReceiverPositions[4]),
	PT_MYST_FIELD(413, _selenitic.soundLockSliderPositions[0]),
	PT_MYST_FIELD(414, _selenitic.soundLockSliderPositions[1]),
	PT_MYST_FIELD(415, _selenitic.soundLockSliderPositions[2]),
	PT_MYST_FIELD(416, _selenitic.soundLockSliderPositions[3]),
	PT_MYST_FIELD(417, _selenitic.soundLockSliderPositions[4]),
	PT_MYST_FIELD(500, _stoneship.lightState),
	PT_MYST_FIELD(501, _stoneship.sideDoorOpened),
	PT_MYST_FIELD(502, _stoneship.pumpState),
	PT_MYST_FIELD(503, _stoneship.trapdoorState),
	PT_MYST_FIELD(504, _stoneship.chestWaterState),
	PT_MYST_FIELD(505, _stoneship.chestValveState),
	PT_MYST_FIELD(506, _stoneship.chestOpenState),
	PT_MYST_FIELD(507, _stoneship.trapdoorKeyState),
	PT_MYST_FIELD(508, _stoneship.generatorDuration),
	PT_MYST_FIELD(509, _stoneship.generatorPowerAvailable),
	PT_MYST_FIELD(510, _stoneship.generatorDepletionTime),
};
#undef PT_MYST_FIELD

/// A field's value, read as its own type (uint8, uint16 or uint32; the enums are ints, their values small).
static inline long ptMystReadField(Mohawk::MystGameState *s, const PTMystField &f) {
	void *p = f.at(s);
	switch (f.size) {
	case 1: return *(uint8 *)p;
	case 2: return *(uint16 *)p;
	default: return (long)*(uint32 *)p;
	}
}

/// The word and bit of page-in-a-book b<n> (1-14), or false for any other n.
static inline bool ptMystBookBit(Mohawk::MystGameState *s, int n, uint16 *&word, int &bit) {
	if (n >= 1 && n <= 6) { word = &s->_globals.bluePagesInBook; bit = n - 1; return true; }
	if (n >= 7 && n <= 12) { word = &s->_globals.redPagesInBook; bit = n - 7; return true; }
	if (n == 13 || n == 14) { word = n == 13 ? &s->_globals.bluePagesInBook : &s->_globals.redPagesInBook; bit = 6; return true; }
	return false;
}

/// The highest b<n>.
static const int PT_MYST_BOOK_BITS = 14;

/// The pages a player can hold (HeldPage), by the names the walkthrough gives them: the game shows none.
#define PT_MYST_PAGE(n, name) { n, name }
static const struct { int n; const char *name; } PT_MYST_PAGES[] = {
	PT_MYST_PAGE(1, "Blue Page (Myst library)"),
	PT_MYST_PAGE(2, "Blue Page (Selenitic)"),
	PT_MYST_PAGE(3, "Blue Page (Mechanical)"),
	PT_MYST_PAGE(4, "Blue Page (Stoneship)"),
	PT_MYST_PAGE(5, "Blue Page (Channelwood)"),
	PT_MYST_PAGE(6, "Blue Page (fireplace)"),
	PT_MYST_PAGE(7, "Red Page (Myst library)"),
	PT_MYST_PAGE(8, "Red Page (Selenitic)"),
	PT_MYST_PAGE(9, "Red Page (Mechanical)"),
	PT_MYST_PAGE(10, "Red Page (Stoneship)"),
	PT_MYST_PAGE(11, "Red Page (Channelwood)"),
	PT_MYST_PAGE(12, "Red Page (fireplace)"),
	PT_MYST_PAGE(13, "White Page"),
};
#undef PT_MYST_PAGE
