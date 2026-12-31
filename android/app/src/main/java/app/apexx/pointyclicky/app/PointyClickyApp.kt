// Twin: PointyClickyApp.swift
package app.apexx.pointyclicky.app

import app.apexx.pointyclicky.services.AppLog
import android.app.Application
import app.apexx.pointyclicky.design.PixelFonts
import app.apexx.pointyclicky.models.Installs
import app.apexx.pointyclicky.models.Library
import app.apexx.pointyclicky.models.Paths
import app.apexx.pointyclicky.services.Assets
import app.apexx.pointyclicky.services.DownloadKeeper
import app.apexx.pointyclicky.services.Downloader
import app.apexx.pointyclicky.services.GOGAccount
import app.apexx.pointyclicky.services.MT32
import app.apexx.pointyclicky.services.MT32Harvest
import app.apexx.pointyclicky.services.Saf
import app.apexx.pointyclicky.services.Extras
import app.apexx.pointyclicky.services.Installer
import app.apexx.pointyclicky.services.Prefs
import app.apexx.pointyclicky.services.Sfx
import app.apexx.pointyclicky.services.Plus
import app.apexx.pointyclicky.services.Noticeboard
import app.apexx.pointyclicky.services.Usage
import app.apexx.pointyclicky.play.GameAudio
import app.apexx.pointyclicky.play.ScummVMEngine

/** The process: one library, from the first moment (iOS's App init). The interface is portrait,
 *  the games are landscape (the play Activity, R2 in Twin's mapping): that's the manifest's.
 *
 *  Android makes this class in the store's process too (android/store: Google's libraries,
 *  DECISIONS.md 30 Nov 2026). Nothing of the app starts there: no engine, no library, no files. */
class PointyClickyApp : Application() {
    override fun onCreate() {
        super.onCreate()
        if (getProcessName() != packageName) return
        AppLog.start(this)              // the bridge's lines kept from the first moment (a problem report reads them)
        Assets.start(this)
        Paths.start(this)
        Prefs.start(this)
        app.apexx.pointyclicky.services.Diagnostics.start(this)   // how the last run ended (its marker, Android's exit reasons), and memory, heat and power watched from here
        PixelFonts.load(assets)
        Paths.prepare()                 // first, before anything reads the player's data
        app.apexx.pointyclicky.models.HoldAction.noteLaunch()    // had this phone run 1.9.1 or later: judged before Controls is written, the line below
        app.apexx.pointyclicky.models.ControlsSetting.settle()   // 1.9.0's first launch: Direct Touch for a new player, the Trackpad for one who knew it (before anything else leaves its mark)
        Saf.start(this)
        GOGAccount.start(this)
        Installer.sweepStaging()        // half-finished imports from last time, a set-aside copy put back
        ScummVMEngine.install(this)     // the engine's filesystem is Paths' root; detection and saves ask it
        GameAudio.start(this)
        app.apexx.pointyclicky.hints.Ledger.start(this)   // this phone's name for its free count (FreePuzzles)
        Plus.start(this)                // listen for Play purchases from the first moment
        app.apexx.pointyclicky.play.TVCast.setUp(this)   // PointyClicky Television: the pairings, no network
        Noticeboard.start(this)         // what this phone has answered (docs/NOTICES.md)
        Usage.entitled = { Plus.entitled }
        DownloadKeeper.start(this)
        Paths.emptyOldTrash()           // resets more than a week old
        Sfx.preload(this)
        app.apexx.pointyclicky.models.SoundSetting.moveToFiveSteps()   // 1.6.5's six-level mixer to the five levels of every stepped control
        Extras.start()
        Installs.start(this)
        Library.start()
        MT32.reload()
        MT32Harvest.attach(Library.shared)
        Downloader.start(Library.shared)
    }
}
