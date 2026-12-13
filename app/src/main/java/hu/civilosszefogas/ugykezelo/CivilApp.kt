package hu.civilosszefogas.ugykezelo

import android.app.Application
import hu.civilosszefogas.ugykezelo.data.LocalRepository
import hu.civilosszefogas.ugykezelo.data.Repository

open class CivilApp : Application() {
    open val repository: Repository by lazy { LocalRepository(this) }
    override fun onCreate() {
        super.onCreate()
        // Never retain plaintext transfer files from interrupted backup/restore/import operations.
        cacheDir.listFiles()?.filter { it.name.startsWith("backup-") || it.name.startsWith("restore-") || it.name.startsWith("photo-") || it.name.startsWith("local-sync-") }?.forEach { it.delete() }
        java.io.File(cacheDir, "shared").listFiles()?.filter { System.currentTimeMillis() - it.lastModified() > 24 * 60 * 60 * 1000 }?.forEach { if (it.isDirectory) it.deleteRecursively() else it.delete() }
        java.io.File(cacheDir, "shared").listFiles()?.filter { it.name.startsWith("camera-") }?.forEach { it.delete() }
    }
}
