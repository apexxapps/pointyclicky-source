// Twin: the phone's backup carrying Application Support on iOS (no Swift file: iOS does it alone)
package app.apexx.pointyclicky.app

import android.app.backup.BackupAgent
import android.app.backup.BackupDataInput
import android.app.backup.BackupDataOutput
import android.app.backup.FullBackupDataOutput
import android.os.ParcelFileDescriptor
import java.io.File

/** What the OS backs up and carries to a new phone (DECISIONS.md, Q2 and Q11): the player's saves
 *  and their pictures, journals, the play record (library.json), THE END's record (completions.json), save history, the reset bin,
 *  Setup's MT-32 files and the settings that move (prefs.xml). Never a game's own files (they're
 *  gigabytes, and come back from GOG or the player's copy), nor what the server gives every phone
 *  (the feed, books, maps), nor scratch, nor this phone's own settings (device.xml).
 *
 *  Chosen here in code because Auto Backup's rules can't say "every game's Saves/ but not its
 *  Game/" (no wildcards inside a path). Auto Backup keeps 25 MB for an app: saves with pictures
 *  across many games can pass that, and then nothing is backed up (PLAN.md risk 2; held). */
class Backup : BackupAgent() {
    override fun onFullBackup(data: FullBackupDataOutput) {
        val root = filesDir
        fun take(f: File) { if (f.isFile) fullBackupFile(f, data) }
        root.resolve("Games").listFiles()?.forEach { game ->
            listOf("Saves", "Journal").forEach { sub -> game.resolve(sub).walkTopDown().forEach(::take) }
        }
        listOf("History", "Trash", "MT-32").forEach { root.resolve(it).walkTopDown().forEach(::take) }
        take(root.resolve("library.json"))
        take(root.resolve("completions.json"))   // THE END's collection: the player's for good (Completion)
        take(File(dataDir, "shared_prefs/prefs.xml"))
    }

    // Key-value backup isn't used: everything goes as files above.
    override fun onBackup(oldState: ParcelFileDescriptor?, data: BackupDataOutput?, newState: ParcelFileDescriptor?) {}
    override fun onRestore(data: BackupDataInput?, appVersionCode: Int, newState: ParcelFileDescriptor?) {}
}
